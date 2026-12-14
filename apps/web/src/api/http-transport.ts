import { getActiveLocale } from "../i18n/active-locale";
import { translate } from "../i18n/messages";
import { ApiRequestError, createApiRequestError } from "./errors";

const AUTH_TIMEOUT_MS = 15_000;

export const pause = (duration = 180) => (
  import.meta.env.MODE === "test"
    ? Promise.resolve()
    : new Promise((resolve) => window.setTimeout(resolve, duration))
);

const connectionError = () => translate(getActiveLocale(), "errors.connectionError");

async function responseError(response: Response): Promise<ApiRequestError> {
  const payload = await response.json().catch(() => ({}));
  return createApiRequestError(response.status, payload, {
    requestId: response.headers.get("X-Request-ID"),
    locale: getActiveLocale(),
  });
}

let csrfToken: string | undefined;

function readCookie(name: string): string | undefined {
  if (typeof document === "undefined") return undefined;
  const prefix = `${name}=`;
  const value = document.cookie.split("; ").find((entry) => entry.startsWith(prefix))?.slice(prefix.length);
  return value ? decodeURIComponent(value) : undefined;
}

export function clearCsrfToken(): void {
  csrfToken = undefined;
}

export async function ensureCsrfToken(signal?: AbortSignal): Promise<string> {
  if (csrfToken) return csrfToken;
  const response = await fetch("/api/v1/auth/csrf", {
    credentials: "include",
    signal,
    headers: { "X-Humite-Locale": getActiveLocale() },
  });
  if (!response.ok) throw await responseError(response);
  const body = await response.json() as { token: string };
  csrfToken = readCookie("XSRF-TOKEN") ?? body.token;
  return csrfToken;
}

// 功能接口失败不能证明会话过期；缺失路由或上游错误处理也可能意外返回 401。
// A failed feature endpoint is not proof that the session itself expired.
// Missing routes and upstream error handlers can also return an unexpected 401.
let sessionExpiryCheck: Promise<boolean> | undefined;

// 功能接口 401 需由会话接口再次确认；共享进行中的检查避免并发探测。
// A feature-endpoint 401 requires session-endpoint confirmation; share the in-flight probe across callers.
function confirmSessionExpired(): Promise<boolean> {
  if (!sessionExpiryCheck) {
    sessionExpiryCheck = fetch("/api/v1/auth/session", {
      credentials: "include",
      signal: AbortSignal.timeout(AUTH_TIMEOUT_MS),
      headers: { "X-Humite-Locale": getActiveLocale() },
    }).then((response) => response.status === 401).catch(() => false)
      .finally(() => { sessionExpiryCheck = undefined; });
  }
  return sessionExpiryCheck;
}

function resolveRequestTimeout(path: string, explicitTimeoutMs?: number): number | undefined {
  if (explicitTimeoutMs !== undefined) return explicitTimeoutMs;
  if (path.startsWith("/mail/") || path.startsWith("/auth/recovery")) return 30_000;
  if (path.startsWith("/auth/")) return AUTH_TIMEOUT_MS;
  return undefined;
}

function shouldProbeSessionExpiry(path: string): boolean {
  return path !== "/auth/login"
    && path !== "/auth/session"
    && !path.startsWith("/auth/login/two-factor/")
    && !path.startsWith("/auth/recovery/two-factor/");
}

export async function sendApiRequest(path: string, init: RequestInit = {}, options: { timeoutMs?: number } = {}): Promise<Response> {
  const method = (init.method ?? "GET").toUpperCase();
  const needsCsrf = !["GET", "HEAD", "OPTIONS"].includes(method);
  const timeoutMs = resolveRequestTimeout(path, options.timeoutMs);
  const timeoutSignal = timeoutMs ? AbortSignal.timeout(timeoutMs) : undefined;
  const signal = init.signal && timeoutSignal
    ? AbortSignal.any([init.signal, timeoutSignal])
    : init.signal ?? timeoutSignal;

  const send = (token?: string) => fetch(`/api/v1${path}`, {
    credentials: "include",
    ...init,
    signal,
    headers: {
      "X-Humite-Locale": getActiveLocale(),
      ...(!(init.body instanceof Blob) && !(init.body instanceof ArrayBuffer) ? { "Content-Type": "application/json" } : {}),
      ...(token ? { "X-XSRF-TOKEN": token } : {}),
      ...init.headers,
    },
  });

  try {
    let requestCsrfToken = needsCsrf ? await ensureCsrfToken(signal) : undefined;
    let response = await send(requestCsrfToken);
    let preflightError: ApiRequestError | undefined;
    // 仅当服务端明确返回 CSRF_INVALID 时刷新令牌重试一次，避免业务 403 被重复提交。
    // Refresh CSRF and retry once strictly on CSRF_INVALID so business 403s are never replayed.
    if (response.status === 403 && needsCsrf) {
      const initialError = await responseError(response);
      if (initialError.code === "CSRF_INVALID") {
        csrfToken = undefined;
        requestCsrfToken = await ensureCsrfToken(signal);
        response = await send(requestCsrfToken);
      } else {
        preflightError = initialError;
      }
    }
    if (!response.ok) {
      if (response.status === 401 && shouldProbeSessionExpiry(path) && await confirmSessionExpired()) {
        window.dispatchEvent(new Event("humite:session-expired"));
      }
      throw preflightError ?? await responseError(response);
    }
    return response;
  } catch (reason) {
    if (timeoutSignal?.aborted && !init.signal?.aborted) {
      const locale = getActiveLocale();
      throw new Error(path.startsWith("/auth/") || path.startsWith("/mail/")
        ? translate(locale, "errors.authTimeout")
        : translate(locale, "errors.requestTimeout"), { cause: reason });
    }
    if (reason instanceof TypeError) throw new Error(connectionError(), { cause: reason });
    throw reason;
  }
}

export async function transportRequest<T>(path: string, init: RequestInit = {}, options: { timeoutMs?: number } = {}): Promise<T> {
  const response = await sendApiRequest(path, init, options);
  if (response.status === 204) return undefined as T;
  const text = await response.text();
  if (!text) return undefined as T;
  return JSON.parse(text) as T;
}

export async function streamNdjson<T>(
  path: string,
  init: RequestInit,
  onEvent: (event: T) => void,
  options: { timeoutMs?: number } = {},
): Promise<void> {
  const response = await sendApiRequest(path, init, options);
  if (!response.body) {
    const text = await response.text();
    for (const line of text.split(/\r?\n/)) {
      const trimmed = line.trim();
      if (trimmed) onEvent(JSON.parse(trimmed) as T);
    }
    return;
  }
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (value) {
        buffer += decoder.decode(value, { stream: true });
        let newlineIndex = buffer.indexOf("\n");
        while (newlineIndex >= 0) {
          const line = buffer.slice(0, newlineIndex).trim();
          buffer = buffer.slice(newlineIndex + 1);
          if (line) onEvent(JSON.parse(line) as T);
          newlineIndex = buffer.indexOf("\n");
        }
      }
      if (done) break;
    }
    buffer += decoder.decode();
    const tail = buffer.trim();
    if (tail) onEvent(JSON.parse(tail) as T);
  } catch (reason) {
    if (reason instanceof TypeError) throw new Error(connectionError(), { cause: reason });
    throw reason;
  } finally {
    reader.releaseLock();
  }
}
