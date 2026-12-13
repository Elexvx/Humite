import { getActiveLocale } from "../../i18n/active-locale";
import type { I18nContextValue } from "../../i18n/I18nContext";
import { translate, type MessageKey } from "../../i18n/messages";
import type { TranslationParams } from "../../i18n/types";
import type { CaptureProgress, Draft } from "./api";

export const MAX_BATCH_CAPTURE_URLS = 20;

export const articleTags = (tags: string): string[] =>
  tags.split(/[,，、;；\n]/).map((tag) => tag.trim()).filter(Boolean);

export function parseCaptureUrls(raw: string): string[] {
  const seen = new Set<string>();
  const result: string[] = [];
  for (const token of raw.split(/\s+/)) {
    const value = token.trim();
    if (!value || seen.has(value)) continue;
    seen.add(value);
    result.push(value);
  }
  return result;
}

export function isValidHttpsUrl(value: string): boolean {
  try {
    const parsed = new URL(value);
    return parsed.protocol === "https:" && Boolean(parsed.hostname);
  } catch {
    return false;
  }
}

export const createBlankArticleDraft = (): Draft => ({
  title: "",
  author: "",
  sourceUrl: "",
  publishedAt: "",
  visibility: "PRIVATE",
  tags: "",
  html: "",
  coverUrl: "",
});

export type ArticleErrorState =
  | { kind: "key"; key: MessageKey; params?: TranslationParams }
  | { kind: "raw"; message: string }
  | null;

export class ArticleKeyError extends Error {
  readonly key: MessageKey;

  constructor(key: MessageKey) {
    super(translate(getActiveLocale(), key));
    this.key = key;
  }
}

export function toArticleError(reason: unknown, fallbackKey: MessageKey): ArticleErrorState {
  if (reason instanceof ArticleKeyError) return { kind: "key", key: reason.key };
  return reason instanceof Error && reason.message.trim()
    ? { kind: "raw", message: reason.message }
    : { kind: "key", key: fallbackKey };
}

export function resolveArticleError(error: ArticleErrorState, t: I18nContextValue["t"]): string {
  if (!error) return "";
  return error.kind === "raw" ? error.message : t(error.key, error.params);
}

export type ImportItemStatus = "QUEUED" | "FETCHING" | "READY" | "SAVING" | "SAVED" | "ERROR";

export interface ImportQueueItem {
  id: string;
  url: string;
  origin: "paste" | "submit" | "manual";
  status: ImportItemStatus;
  progress: CaptureProgress | null;
  draft: Draft | null;
  markdown: string;
  bodyDirty: boolean;
  error: ArticleErrorState;
}
