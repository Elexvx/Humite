package com.elexvx.humite.reading;

import com.elexvx.humite.catalog.BookFile;
import com.elexvx.humite.filemanagement.formats.ComicArchiveDocument;
import com.elexvx.humite.filemanagement.formats.FictionBookDocument;
import com.elexvx.humite.filemanagement.formats.PalmMobiDocument;
import com.elexvx.humite.filemanagement.formats.TextEncodingSupport;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.MediaType;

/**
 * Extracts bounded readable sections or comic page metadata for non-EPUB/PDF formats so users
 * can read MOBI, AZW, AZW3, FB2, TXT, and CBZ online directly in Humite.
 */
final class ReadableContentSupport {
    private static final int SECTION_TARGET_CHARS = 8_000;

    public record ReadableChapter(String title, String text) {}

    public record ReadableBook(
            String title,
            String format,
            boolean readable,
            boolean drmProtected,
            int pageCount,
            List<ReadableChapter> chapters) {}

    private ReadableContentSupport() {}

    static ReadableBook read(Path path, BookFile file, String bookTitle) throws IOException {
        String title = bookTitle == null || bookTitle.isBlank() ? path.getFileName().toString() : bookTitle;
        return switch (file.format()) {
            case TXT -> {
                String text = TextEncodingSupport.readString(path);
                yield new ReadableBook(title, file.format().name(), true, false, 0, paginateText(text));
            }
            case FB2 -> {
                var parsed = FictionBookDocument.parse(path, true);
                yield new ReadableBook(title, file.format().name(), parsed.plainText() != null, false, 0,
                        paginateText(parsed.plainText()));
            }
            case MOBI, AZW, AZW3 -> {
                var parsed = PalmMobiDocument.parse(path, true);
                if (parsed.drmProtected()) {
                    yield new ReadableBook(title, file.format().name(), false, true, 0, List.of());
                }
                yield new ReadableBook(title, file.format().name(),
                        parsed.plainText() != null && !parsed.plainText().isBlank(), false, 0, paginateText(parsed.plainText()));
            }
            case CBZ -> {
                var parsed = ComicArchiveDocument.inspectAndExtract(path, false);
                yield new ReadableBook(title, file.format().name(), !parsed.imageEntries().isEmpty(), false,
                        parsed.imageEntries().size(), List.of());
            }
            case KFX, DJVU -> new ReadableBook(title, file.format().name(), false, file.drmProtected(), 0, List.of());
            case EPUB, PDF -> new ReadableBook(title, file.format().name(), true, false, 0, List.of());
        };
    }

    static byte[] readComicPage(Path path, int index) throws IOException {
        return ComicArchiveDocument.readPage(path, index);
    }

    static MediaType comicPageMediaType(byte[] bytes) {
        if (bytes.length >= 4 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P') return MediaType.IMAGE_PNG;
        if (bytes.length >= 12 && bytes[0] == 'R' && bytes[8] == 'W') return MediaType.parseMediaType("image/webp");
        if (bytes.length >= 3 && bytes[0] == 'G' && bytes[1] == 'I') return MediaType.IMAGE_GIF;
        return MediaType.IMAGE_JPEG;
    }

    private static List<ReadableChapter> paginateText(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        String normalized = raw.replace("\r\n", "\n").strip();
        if (normalized.length() <= SECTION_TARGET_CHARS) {
            return List.of(new ReadableChapter("1", normalized));
        }
        List<ReadableChapter> sections = new ArrayList<>();
        int start = 0;
        int index = 1;
        while (start < normalized.length()) {
            int end = Math.min(normalized.length(), start + SECTION_TARGET_CHARS);
            if (end < normalized.length()) {
                int breakPos = normalized.lastIndexOf('\n', end);
                if (breakPos > start + SECTION_TARGET_CHARS / 2) {
                    end = breakPos;
                }
            }
            String chunk = normalized.substring(start, end).strip();
            if (!chunk.isEmpty()) {
                sections.add(new ReadableChapter(String.valueOf(index++), chunk));
            }
            start = end;
            while (start < normalized.length() && normalized.charAt(start) == '\n') start++;
        }
        return sections;
    }
}
