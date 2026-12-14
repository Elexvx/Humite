import type { BookIdentifier } from "../domain/types";
import { getActiveLocale } from "../i18n/active-locale";
import { translate } from "../i18n/messages";
import { ApiRequestError } from "./errors";

const MAX_IDENTIFIERS = 30;

export function normalizeBookIdentifiers(identifiers?: BookIdentifier[]): BookIdentifier[] {
  if (!identifiers || identifiers.length === 0) return [];
  const normalized: BookIdentifier[] = [];
  const seen = new Set<string>();
  for (const entry of identifiers) {
    const type = entry.type.trim();
    const value = entry.value.trim();
    if (!type && !value) continue;
    if (Boolean(type) !== Boolean(value)) {
      throw new ApiRequestError(
        translate(getActiveLocale(), "errors.invalidBookIdentifier"),
        400,
        "INVALID_BOOK_IDENTIFIER",
      );
    }
    const key = `${type}\u0000${value}`;
    if (!seen.has(key)) {
      seen.add(key);
      normalized.push({ type, value });
    }
  }
  return normalized.slice(0, MAX_IDENTIFIERS);
}

export function syncIsbnInIdentifiers(current: readonly BookIdentifier[], isbn?: string): BookIdentifier[] {
  const cleanIsbn = isbn?.trim() || undefined;
  const result: BookIdentifier[] = [];
  let replaced = false;
  for (const entry of current) {
    if (entry.type.trim().toUpperCase() === "ISBN") {
      if (!replaced && cleanIsbn) {
        result.push({ type: "ISBN", value: cleanIsbn });
        replaced = true;
      }
    } else {
      result.push(entry);
    }
  }
  if (!replaced && cleanIsbn) {
    result.unshift({ type: "ISBN", value: cleanIsbn });
  }
  return result.slice(0, MAX_IDENTIFIERS);
}

export function normalizeBookRating(rating?: number | null): number | undefined {
  if (typeof rating !== "number" || !Number.isFinite(rating) || rating < 1 || rating > 5) return undefined;
  return Math.round(rating);
}
