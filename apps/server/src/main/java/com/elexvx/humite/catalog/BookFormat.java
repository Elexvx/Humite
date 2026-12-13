// 受支持电子书格式枚举，扩展名匹配必须结合内容头与结构解析校验。
// Supported e-book formats; filename extensions must still pass header/structure inspection.
package com.elexvx.humite.catalog;

import java.util.Locale;
import java.util.Optional;

public enum BookFormat {
    EPUB("epub", "application/epub+zip"),
    PDF("pdf", "application/pdf"),
    MOBI("mobi", "application/x-mobipocket-ebook"),
    AZW("azw", "application/vnd.amazon.ebook"),
    AZW3("azw3", "application/vnd.amazon.mobi8-ebook"),
    KFX("kfx", "application/vnd.amazon.kfx"),
    FB2("fb2", "application/x-fictionbook+xml"),
    TXT("txt", "text/plain; charset=utf-8"),
    CBZ("cbz", "application/vnd.comicbook+zip"),
    DJVU("djvu", "image/vnd.djvu");

    private final String extension;
    private final String mediaType;

    BookFormat(String extension, String mediaType) {
        this.extension = extension;
        this.mediaType = mediaType;
    }

    public String extension() {
        return extension;
    }

    public String mediaType() {
        return mediaType;
    }

    public boolean supportsMetadataWriteback() {
        return this == EPUB || this == PDF;
    }

    public boolean supportsReadableText() {
        return this == EPUB || this == MOBI || this == AZW || this == AZW3 || this == FB2 || this == TXT;
    }

    public boolean supportsComicPages() {
        return this == CBZ;
    }

    public static Optional<BookFormat> fromFilename(String filename) {
        if (filename == null || filename.isBlank()) {
            return Optional.empty();
        }
        String normalized = filename.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String base = (slash >= 0 ? normalized.substring(slash + 1) : normalized).toLowerCase(Locale.ROOT).strip();
        int dot = base.lastIndexOf('.');
        if (dot <= 0 || dot == base.length() - 1) {
            return Optional.empty();
        }
        String ext = base.substring(dot + 1);
        for (BookFormat format : values()) {
            if (format.extension.equals(ext)) {
                return Optional.of(format);
            }
        }
        return Optional.empty();
    }
}
