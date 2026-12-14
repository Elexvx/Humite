package com.elexvx.humite.filemanagement.formats;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reader for CBZ comic archives (ZIP containing ordered images).
 */
public final class ComicArchiveDocument {
    private static final int MAX_ENTRIES = 5_000;
    private static final int MAX_IMAGE_BYTES = 25 * 1024 * 1024;

    public record ParsedCbz(List<String> imageEntries, byte[] coverBytes, String coverExtension) {}

    private ComicArchiveDocument() {}

    public static ParsedCbz inspectAndExtract(Path path, boolean loadCover) throws IOException {
        try (ZipFile zip = new ZipFile(path.toFile(), StandardCharsets.UTF_8)) {
            List<String> images = new ArrayList<>();
            int count = 0;
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                count++;
                if (count > MAX_ENTRIES) {
                    throw new IOException("CBZ archive exceeds entry limit");
                }
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                if (name.startsWith("__MACOSX/") || name.contains("..")) continue;
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".gif")) {
                    images.add(name);
                }
            }
            images.sort(Comparator.comparing(s -> s.toLowerCase(Locale.ROOT)));
            byte[] coverBytes = null;
            String coverExt = null;
            if (loadCover && !images.isEmpty()) {
                ZipEntry first = zip.getEntry(images.getFirst());
                if (first != null && first.getSize() <= MAX_IMAGE_BYTES) {
                    try (InputStream in = zip.getInputStream(first)) {
                        coverBytes = in.readNBytes(MAX_IMAGE_BYTES + 1);
                        if (coverBytes.length > MAX_IMAGE_BYTES) {
                            coverBytes = null;
                        } else {
                            String lower = images.getFirst().toLowerCase(Locale.ROOT);
                            coverExt = lower.endsWith(".png") ? "png" : lower.endsWith(".webp") ? "webp" : "jpg";
                        }
                    }
                }
            }
            return new ParsedCbz(List.copyOf(images), coverBytes, coverExt);
        }
    }

    public static byte[] readPage(Path path, int index) throws IOException {
        try (ZipFile zip = new ZipFile(path.toFile(), StandardCharsets.UTF_8)) {
            List<String> images = new ArrayList<>();
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                if (name.startsWith("__MACOSX/") || name.contains("..")) continue;
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".gif")) {
                    images.add(name);
                }
            }
            images.sort(Comparator.comparing(s -> s.toLowerCase(Locale.ROOT)));
            if (index < 0 || index >= images.size()) {
                return null;
            }
            ZipEntry target = zip.getEntry(images.get(index));
            if (target == null || target.getSize() > MAX_IMAGE_BYTES) {
                return null;
            }
            try (InputStream in = zip.getInputStream(target)) {
                return in.readNBytes(MAX_IMAGE_BYTES);
            }
        }
    }
}
