import { getActiveLocale } from "../i18n/active-locale";
import { translate } from "../i18n/messages";
import type { AppLocale } from "../i18n/types";
import { ApiRequestError } from "./errors";

export interface PageFailure {
  status?: number;
  code: string;
  reason: string;
  traceId?: string;
}

export function pageFailure(error: unknown, locale: AppLocale = getActiveLocale()): PageFailure {
  if (error instanceof ApiRequestError) {
    return {
      status: error.status,
      code: error.code ?? `HTTP_${error.status}`,
      reason: error.message.trim() || translate(locale, "errors.httpFallback"),
      traceId: error.traceId,
    };
  }
  const fallbackReason = translate(locale, "errors.page.connectionFallbackReason");
  return {
    code: "CONNECTION_ERROR",
    reason: error instanceof Error && error.message.trim() ? error.message : fallbackReason,
  };
}
