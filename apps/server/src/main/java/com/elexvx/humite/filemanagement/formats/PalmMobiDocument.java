package com.elexvx.humite.filemanagement.formats;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Pure-Java reader for PalmDB / PalmDOC / MOBI / AZW / AZW3 (KF8) e-books.
 * Extracts header validity, DRM/encryption flags, EXTH metadata, cover image bytes, and readable text.
 */
public final class PalmMobiDocument {
    private static final int MAX_FILE_BYTES = 256 * 1024 * 1024;
    private static final int MAX_TEXT_BYTES = 16 * 1024 * 1024;
    private static final Pattern TAG_PATTERN = Pattern.compile("<[^>]+>");

    public record ParsedMobi(
            boolean valid,
            boolean encrypted,
            boolean drmProtected,
            String title,
            List<String> authors,
            String publisher,
            String description,
            String isbn,
            String publishedDate,
            String language,
            List<String> subjects,
            byte[] coverBytes,
            String coverExtension,
            String plainText) {}

    private PalmMobiDocument() {}

    public static ParsedMobi parse(Path path, boolean includeText) throws IOException {
        byte[] data;
        try (InputStream input = Files.newInputStream(path)) {
            data = input.readNBytes(MAX_FILE_BYTES + 1);
        }
        if (data.length < 78 || data.length > MAX_FILE_BYTES) {
            return invalid();
        }
        String typeCreator = new String(data, 60, 8, StandardCharsets.US_ASCII);
        boolean mobiType = "BOOKMOBI".equals(typeCreator) || "TEXtREAd".equals(typeCreator);
        if (!mobiType) {
            return invalid();
        }
        int numRecords = u16(data, 76);
        if (numRecords <= 0 || 78 + numRecords * 8 > data.length) {
            return invalid();
        }
        int[] offsets = new int[numRecords];
        for (int i = 0; i < numRecords; i++) {
            offsets[i] = u32(data, 78 + i * 8);
            if (offsets[i] < 0 || offsets[i] > data.length) {
                return invalid();
            }
        }
        byte[] record0 = slice(data, offsets[0], recordEnd(offsets, 0, data.length));
        if (record0.length < 16) {
            return invalid();
        }
        int compression = u16(record0, 0);
        int textRecordCount = Math.min(u16(record0, 8), Math.max(0, numRecords - 1));
        int encryptionType = u16(record0, 12);
        boolean encrypted = encryptionType != 0;
        boolean drmProtected = encryptionType != 0;

        String pdbTitle = readCString(data, 0, 32, StandardCharsets.UTF_8);
        String mobiTitle = pdbTitle;
        Charset encoding = StandardCharsets.UTF_8;
        int firstImageIndex = -1;
        List<String> authors = new ArrayList<>();
        String publisher = null;
        String description = null;
        String isbn = null;
        String publishedDate = null;
        String language = null;
        List<String> subjects = new ArrayList<>();
        Integer coverOffset = null;

        if (record0.length >= 132 && "MOBI".equals(new String(record0, 16, 4, StandardCharsets.US_ASCII))) {
            int mobiHeaderLen = u32(record0, 20);
            int codepage = u32(record0, 28);
            encoding = codepage == 65001 ? StandardCharsets.UTF_8 : Charset.forName("windows-1252");
            int fullNameOffset = u32(record0, 84);
            int fullNameLen = u32(record0, 88);
            if (fullNameOffset > 0 && fullNameLen > 0 && fullNameOffset + fullNameLen <= record0.length) {
                String decodedTitle = new String(record0, fullNameOffset, fullNameLen, encoding).strip();
                if (!decodedTitle.isBlank()) {
                    mobiTitle = decodedTitle;
                }
            }
            if (mobiHeaderLen >= 96 && record0.length >= 112) {
                firstImageIndex = u32(record0, 108);
            }
            int exthFlags = mobiHeaderLen >= 116 && record0.length >= 132 ? u32(record0, 128) : 0;
            int exthStart = 16 + mobiHeaderLen;
            if ((exthFlags & 0x40) != 0 && exthStart + 12 <= record0.length
                    && "EXTH".equals(new String(record0, exthStart, 4, StandardCharsets.US_ASCII))) {
                int recordCount = u32(record0, exthStart + 8);
                int cursor = exthStart + 12;
                for (int i = 0; i < recordCount && cursor + 8 <= record0.length; i++) {
                    int type = u32(record0, cursor);
                    int len = u32(record0, cursor + 4);
                    if (len < 8 || cursor + len > record0.length) {
                        break;
                    }
                    int valLen = len - 8;
                    int valStart = cursor + 8;
                    switch (type) {
                        case 100 -> addSplit(authors, new String(record0, valStart, valLen, encoding).strip());
                        case 101 -> publisher = firstNonBlank(publisher, new String(record0, valStart, valLen, encoding).strip());
                        case 103 -> description = firstNonBlank(description, stripHtml(new String(record0, valStart, valLen, encoding)));
                        case 104, 504 -> isbn = firstNonBlank(isbn, cleanIsbn(new String(record0, valStart, valLen, encoding)));
                        case 105 -> addSplit(subjects, new String(record0, valStart, valLen, encoding).strip());
                        case 106 -> publishedDate = firstNonBlank(publishedDate, new String(record0, valStart, valLen, encoding).strip());
                        case 503 -> {
                            String updated = new String(record0, valStart, valLen, encoding).strip();
                            if (!updated.isBlank()) mobiTitle = updated;
                        }
                        case 524 -> language = firstNonBlank(language, new String(record0, valStart, valLen, encoding).strip());
                        case 201 -> {
                            if (valLen == 4) coverOffset = u32(record0, valStart);
                        }
                        default -> {}
                    }
                    cursor += len;
                }
            }
        }

        byte[] coverBytes = null;
        String coverExt = null;
        if (firstImageIndex >= 0 && coverOffset != null && coverOffset >= 0) {
            int imageRec = firstImageIndex + coverOffset;
            if (imageRec > 0 && imageRec < numRecords) {
                byte[] candidate = slice(data, offsets[imageRec], recordEnd(offsets, imageRec, data.length));
                coverExt = detectImageExtension(candidate);
                if (coverExt != null) {
                    coverBytes = candidate;
                }
            }
        }
        if (coverBytes == null && firstImageIndex > 0) {
            for (int idx = firstImageIndex; idx < Math.min(numRecords, firstImageIndex + 6); idx++) {
                byte[] candidate = slice(data, offsets[idx], recordEnd(offsets, idx, data.length));
                String detected = detectImageExtension(candidate);
                if (detected != null && candidate.length > 512) {
                    coverBytes = candidate;
                    coverExt = detected;
                    break;
                }
            }
        }

        String plainText = null;
        if (includeText && !encrypted && (compression == 1 || compression == 2) && textRecordCount > 0) {
            ByteArrayOutputStream rawText = new ByteArrayOutputStream();
            for (int idx = 1; idx <= textRecordCount && rawText.size() < MAX_TEXT_BYTES; idx++) {
                byte[] rec = slice(data, offsets[idx], recordEnd(offsets, idx, data.length));
                if (compression == 1) {
                    rawText.writeBytes(rec);
                } else {
                    decompressPalmDoc(rec, rawText, MAX_TEXT_BYTES - rawText.size());
                }
            }
            String html = new String(rawText.toByteArray(), encoding);
            plainText = stripHtmlPreservingBreaks(html);
        }

        return new ParsedMobi(true, encrypted, drmProtected,
                blankToNull(mobiTitle), List.copyOf(authors), blankToNull(publisher),
                blankToNull(description), blankToNull(isbn), blankToNull(publishedDate),
                blankToNull(language), List.copyOf(subjects), coverBytes, coverExt, plainText);
    }

    private static ParsedMobi invalid() {
        return new ParsedMobi(false, false, false, null, List.of(), null, null, null, null, null, List.of(), null, null, null);
    }

    private static void decompressPalmDoc(byte[] src, ByteArrayOutputStream out, int maxAppend) {
        int i = 0;
        int written = 0;
        byte[] window = out.toByteArray();
        ByteArrayOutputStream current = new ByteArrayOutputStream(src.length * 2);
        while (i < src.length && written < maxAppend) {
            int b = src[i++] & 0xFF;
            if (b == 0 || (b >= 9 && b <= 0x7F)) {
                current.write(b);
                written++;
            } else if (b >= 1 && b <= 8) {
                for (int k = 0; k < b && i < src.length && written < maxAppend; k++) {
                    current.write(src[i++] & 0xFF);
                    written++;
                }
            } else if (b >= 0xC0) {
                current.write(' ');
                current.write(b ^ 0x80);
                written += 2;
            } else {
                if (i >= src.length) break;
                int b2 = src[i++] & 0xFF;
                int pair = (b << 8) | b2;
                int dist = (pair >> 3) & 0x7FF;
                int len = (pair & 0x07) + 3;
                if (dist <= 0) continue;
                byte[] combined = current.toByteArray();
                int totalLen = window.length + combined.length;
                int start = totalLen - dist;
                if (start < 0) continue;
                for (int k = 0; k < len && written < maxAppend; k++) {
                    int pos = start + k;
                    byte copied = pos < window.length ? window[pos] : combined[pos - window.length];
                    current.write(copied);
                    written++;
                    if (pos - window.length >= combined.length) {
                        combined = current.toByteArray();
                    }
                }
            }
        }
        out.writeBytes(current.toByteArray());
    }

    private static int recordEnd(int[] offsets, int idx, int totalLength) {
        if (idx + 1 >= offsets.length) return totalLength;
        return Math.max(offsets[idx], Math.min(totalLength, offsets[idx + 1]));
    }

    private static byte[] slice(byte[] data, int from, int to) {
        if (from >= to || from < 0 || to > data.length) return new byte[0];
        return Arrays.copyOfRange(data, from, to);
    }

    private static int u16(byte[] data, int offset) {
        return ByteBuffer.wrap(data, offset, 2).order(ByteOrder.BIG_ENDIAN).getShort() & 0xFFFF;
    }

    private static int u32(byte[] data, int offset) {
        return ByteBuffer.wrap(data, offset, 4).order(ByteOrder.BIG_ENDIAN).getInt();
    }

    private static String readCString(byte[] data, int offset, int maxLen, Charset charset) {
        int end = offset;
        while (end < offset + maxLen && end < data.length && data[end] != 0) end++;
        return new String(data, offset, end - offset, charset).replace('_', ' ').strip();
    }

    private static void addSplit(List<String> target, String raw) {
        if (raw == null || raw.isBlank()) return;
        for (String part : raw.split("[;,]")) {
            String value = part.strip();
            if (!value.isBlank() && !target.contains(value)) target.add(value);
        }
    }

    private static String stripHtml(String html) {
        if (html == null) return null;
        return TAG_PATTERN.matcher(html).replaceAll(" ").replaceAll("\\s+", " ").strip();
    }

    private static String stripHtmlPreservingBreaks(String html) {
        if (html == null) return null;
        String withBreaks = html
                .replaceAll("(?i)<(br|p|div|h[1-6]|li|tr|blockquote|mbp:pagebreak)[^>]*>", "\n")
                .replaceAll("(?i)<script[^>]*>.*?</script>", " ")
                .replaceAll("(?i)<style[^>]*>.*?</style>", " ");
        String stripped = TAG_PATTERN.matcher(withBreaks).replaceAll("");
        return stripped
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replaceAll("[\\t\\x0B\\f\\r]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .strip();
    }

    private static String cleanIsbn(String raw) {
        if (raw == null) return null;
        String clean = raw.replaceAll("[^0-9Xx-]", "").strip();
        return clean.isBlank() ? null : clean;
    }

    private static String detectImageExtension(byte[] bytes) {
        if (bytes.length < 12) return null;
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8) return "jpg";
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') return "png";
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') return "webp";
        return null;
    }

    private static String firstNonBlank(String current, String candidate) {
        if (current != null && !current.isBlank()) return current;
        return candidate == null || candidate.isBlank() ? null : candidate.strip();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
