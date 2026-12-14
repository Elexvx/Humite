package com.elexvx.humite.catalog;

import com.elexvx.humite.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;

/**
 * Pure portable filename and relative-path policy for derived book title filenames so catalog
 * services and file management share identical naming rules without cross-layer cycles.
 */
public final class CatalogTitlePathPolicy {
    private static final int MAX_STEM_BYTES = 180;
    private static final Set<String> WINDOWS_RESERVED = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

    private CatalogTitlePathPolicy() {}

    public static String inDirectory(String currentRelativePath, String title, BookFormat format) {
        String current = validateRelativePath(currentRelativePath);
        int slash = current.lastIndexOf('/');
        String filename = filename(title, format);
        return validateRelativePath(slash < 0 ? filename : current.substring(0, slash + 1) + filename);
    }

    public static String filename(String title, BookFormat format) {
        if (format == null) {
            throw ApiException.localizedBadRequest("UNSUPPORTED_BOOK_FORMAT", "error.book_title_filename.unsupported_format");
        }
        return stem(title) + "." + format.name().toLowerCase(Locale.ROOT);
    }

    public static String stem(String title) {
        String normalized = Normalizer.normalize(title == null ? "" : title, Normalizer.Form.NFC);
        StringBuilder clean = new StringBuilder();
        boolean previousSpace = false;
        for (int index = 0; index < normalized.length(); ) {
            int cp = normalized.codePointAt(index);
            index += Character.charCount(cp);
            if (Character.isISOControl(cp)) continue;
            if (cp == '/' || cp == '\\' || cp == ':' || cp == '*' || cp == '?' || cp == '"'
                    || cp == '<' || cp == '>' || cp == '|') {
                if (!previousSpace && !clean.isEmpty()) {
                    clean.append(' ');
                    previousSpace = true;
                }
            } else if (Character.isWhitespace(cp)) {
                if (!previousSpace && !clean.isEmpty()) {
                    clean.append(' ');
                    previousSpace = true;
                }
            } else {
                clean.appendCodePoint(cp);
                previousSpace = false;
            }
        }
        String value = trimTrailingDotsAndSpaces(clean.toString().strip());
        value = truncateUtf8(value, MAX_STEM_BYTES);
        value = trimTrailingDotsAndSpaces(value);
        if (value.isEmpty() || value.equals(".") || value.equals("..")) value = "未命名图书";
        if (WINDOWS_RESERVED.contains(value.toUpperCase(Locale.ROOT))) value = value + "_";
        return value;
    }

    public static String validateRelativePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw ApiException.localizedBadRequest("INVALID_PATH", "error.path.empty");
        }
        if (rawPath.indexOf('\0') >= 0) {
            throw ApiException.localizedBadRequest("INVALID_PATH", "error.path.nul");
        }
        String normalized = Normalizer.normalize(rawPath.strip(), Normalizer.Form.NFC).replace('\\', '/');
        if (normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*")) {
            throw ApiException.localizedBadRequest("INVALID_PATH", "error.path.absolute_forbidden");
        }
        String[] parts = normalized.split("/");
        StringBuilder clean = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                throw ApiException.localizedBadRequest("INVALID_PATH", "error.path.invalid_segment");
            }
            if (part.startsWith(".humite-") || part.startsWith(".silvae-")) {
                throw ApiException.localizedBadRequest("RESERVED_INTERNAL_PATH", "error.path.reserved_internal");
            }
            if (!clean.isEmpty()) clean.append('/');
            clean.append(part);
        }
        return clean.toString();
    }

    private static String trimTrailingDotsAndSpaces(String value) {
        int end = value.length();
        while (end > 0 && (value.charAt(end - 1) == '.' || Character.isWhitespace(value.charAt(end - 1)))) {
            end--;
        }
        return value.substring(0, end);
    }

    private static String truncateUtf8(String value, int maxBytes) {
        if (value.getBytes(StandardCharsets.UTF_8).length <= maxBytes) return value;
        StringBuilder result = new StringBuilder();
        int used = 0;
        for (int index = 0; index < value.length(); ) {
            int cp = value.codePointAt(index);
            String chunk = new String(Character.toChars(cp));
            int bytes = chunk.getBytes(StandardCharsets.UTF_8).length;
            if (used + bytes > maxBytes) break;
            result.append(chunk);
            used += bytes;
            index += Character.charCount(cp);
        }
        return result.toString().strip();
    }
}
