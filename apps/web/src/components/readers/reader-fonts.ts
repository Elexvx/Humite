// 统一阅读字体、偏好默认值与存储解析；不可用设置回退到可用预设。
// Centralizes reader fonts, preference defaults and storage parsing with fallbacks for unavailable settings.
import type { ReaderFont, ReaderFontKind, ReaderTheme } from "../../domain/types";
import { tokens } from "../../theme/tokens";

export { PRESET_READER_FONTS } from "../../domain/preset-reader-fonts";
export type { ReaderTheme } from "../../domain/types";

export interface ReaderSettings {
  fontId: string;
  fontSize: number;
  pageTurnEnabled: boolean;
  theme: ReaderTheme;
}

export const DEFAULT_READER_SETTINGS: ReaderSettings = {
  fontId: "source-han-sans-sc",
  fontSize: 19,
  pageTurnEnabled: true,
  theme: "PAPER",
};

const PRESET_FONT_NAME_KEYS = {
  "source-han-sans-sc": "settings.fonts.presetNames.sourceHanSansSc",
  "lxgw-wenkai-screen": "settings.fonts.presetNames.lxgwWenkaiScreen",
  "zhuque-fangsong": "settings.fonts.presetNames.zhuqueFangsong",
  "noto-serif-sc": "settings.fonts.presetNames.notoSerifSc",
  "noto-sans-sc": "settings.fonts.presetNames.notoSansSc",
  literata: "settings.fonts.presetNames.literata",
  "eb-garamond": "settings.fonts.presetNames.ebGaramond",
  inter: "settings.fonts.presetNames.inter",
} as const;

type PresetFontNameKey = (typeof PRESET_FONT_NAME_KEYS)[keyof typeof PRESET_FONT_NAME_KEYS];

const PRESET_FONT_NAME_KEY_MAP = new Map<string, PresetFontNameKey>(
  Object.entries(PRESET_FONT_NAME_KEYS) as Array<[string, PresetFontNameKey]>,
);

const LEGACY_BUILT_IN_FONT_IDS = new Set([
  "source-han-serif-sc",
  "alibaba-puhuiti",
]);

export const READER_FONT_FAMILY_BY_KIND: Record<ReaderFontKind, string> = {
  SERIF: tokens.typography.fontFamily.readerSans,
  SANS: tokens.typography.fontFamily.readerSans,
};

/** Resolve localized display name for built-in SIL OFL preset fonts while keeping custom font names verbatim. */
export function readerFontDisplayName(
  font: Pick<ReaderFont, "id" | "source" | "displayName">,
  t: (key: PresetFontNameKey) => string,
): string {
  const presetKey = font.source === "PRESET" ? PRESET_FONT_NAME_KEY_MAP.get(font.id) : undefined;
  return presetKey ? t(presetKey) : font.displayName;
}

export function readerFontFamily(font?: Pick<ReaderFont, "familyName" | "kind" | "source">): string {
  if (!font || font.familyName === "Source Han Sans SC") return tokens.typography.fontFamily.readerSans;
  const fallback = READER_FONT_FAMILY_BY_KIND[font.kind];
  return `"${font.familyName}", ${fallback}`;
}

export function readReaderSettings(storageKey: string, fonts?: ReaderFont[]): ReaderSettings {
  try {
    const parsed = JSON.parse(localStorage.getItem(storageKey) ?? "null") as Partial<ReaderSettings> | null;
    const storedFontId = typeof parsed?.fontId === "string" ? parsed.fontId : undefined;
    const migratedFontId = storedFontId && LEGACY_BUILT_IN_FONT_IDS.has(storedFontId)
      ? DEFAULT_READER_SETTINGS.fontId
      : storedFontId;
    const fontId = migratedFontId && (!fonts || fonts.some((font) => font.id === migratedFontId && font.status === "ENABLED"))
      ? migratedFontId
      : DEFAULT_READER_SETTINGS.fontId;
    const fontSize = typeof parsed?.fontSize === "number" && parsed.fontSize >= 16 && parsed.fontSize <= 28
      ? parsed.fontSize
      : DEFAULT_READER_SETTINGS.fontSize;
    const theme = parsed?.theme === "PAPER" || parsed?.theme === "WHITE" || parsed?.theme === "NIGHT"
      ? parsed.theme
      : DEFAULT_READER_SETTINGS.theme;
    const pageTurnEnabled = typeof parsed?.pageTurnEnabled === "boolean"
      ? parsed.pageTurnEnabled
      : DEFAULT_READER_SETTINGS.pageTurnEnabled;
    return { fontId, fontSize, pageTurnEnabled, theme };
  } catch {
    return DEFAULT_READER_SETTINGS;
  }
}

const UNSAFE_CSS_FONT_CHARS = new Set(['"', "'", "\\", "{", "}", ";", "(", ")", "<", ">"]);

function isControlChar(ch: string): boolean {
  const code = ch.codePointAt(0) ?? 0;
  return code <= 0x1f || code === 0x7f;
}

function stripUnsafeCssFontChars(value: string): string {
  return [...value].filter((ch) => !isControlChar(ch) && !UNSAFE_CSS_FONT_CHARS.has(ch)).join("").trim();
}

function sanitizeCssFontFamilyToken(rawToken: string): string | null {
  const trimmed = rawToken.trim();
  if (!trimmed) return null;
  const wasQuoted = (trimmed.startsWith('"') && trimmed.endsWith('"'))
    || (trimmed.startsWith("'") && trimmed.endsWith("'"));
  const unquoted = wasQuoted ? trimmed.slice(1, -1) : trimmed;
  const cleaned = stripUnsafeCssFontChars(unquoted);
  if (!cleaned) return null;
  return wasQuoted || /\s/u.test(cleaned) ? `"${cleaned}"` : cleaned;
}

export function sanitizeCssFontFamilyList(rawFontFamily: string): string {
  const sanitized = rawFontFamily
    .split(",")
    .map(sanitizeCssFontFamilyToken)
    .filter((token): token is string => Boolean(token));
  return sanitized.join(", ") || "sans-serif";
}

export function sanitizeCssPrimaryFontFamilyName(rawFontFamily: string): string | null {
  const firstToken = rawFontFamily.split(",")[0]?.trim() ?? "";
  const unquoted = firstToken.replace(/^["']|["']$/gu, "");
  const cleaned = stripUnsafeCssFontChars(unquoted);
  return cleaned || null;
}

export function sanitizeCssFontUrl(rawUrl?: string): string | null {
  if (!rawUrl) return null;
  const trimmed = rawUrl.trim();
  if (!trimmed || [...trimmed].some((ch) => isControlChar(ch) || /\s/u.test(ch) || UNSAFE_CSS_FONT_CHARS.has(ch))) {
    return null;
  }
  if (trimmed.startsWith("//")) return null;
  try {
    const base = typeof window !== "undefined" ? window.location.origin : "http://localhost";
    const parsed = new URL(trimmed, base);
    if (parsed.protocol !== "http:" && parsed.protocol !== "https:" && parsed.protocol !== "blob:") {
      return null;
    }
  } catch {
    return null;
  }
  return trimmed;
}
