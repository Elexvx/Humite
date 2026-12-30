package com.elexvx.humite.filemanagement.formats;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Charset-aware reader for plain-text books (UTF-8, UTF-16 BOM, GB18030).
 */
public final class TextEncodingSupport {
    private static final Charset GB18030 = Charset.isSupported("GB18030") ? Charset.forName("GB18030") : StandardCharsets.UTF_8;
    private static final long MAX_TXT_BYTES = 128L * 1024 * 1024;

    private TextEncodingSupport() {}

    public static boolean isReadableText(Path path) throws IOException {
        long size = Files.size(path);
        if (size <= 0 || size > MAX_TXT_BYTES) {
            return false;
        }
        byte[] sample;
        try (var input = Files.newInputStream(path)) {
            sample = input.readNBytes(4096);
        }
        if (sample.length == 0) {
            return false;
        }
        if (hasUtf16Bom(sample)) {
            return true;
        }
        int controlBytes = 0;
        for (byte b : sample) {
            int unsigned = b & 0xFF;
            if (unsigned == 0) {
                return false;
            }
            if (unsigned < 0x09 || (unsigned > 0x0D && unsigned < 0x20 && unsigned != 0x1B)) {
                controlBytes++;
            }
        }
        return controlBytes * 20 <= sample.length;
    }

    public static String readString(Path path) throws IOException {
        byte[] bytes;
        try (InputStream input = Files.newInputStream(path)) {
            bytes = input.readNBytes((int) MAX_TXT_BYTES + 1);
        }
        if (bytes.length > MAX_TXT_BYTES) {
            throw new IOException("TXT file exceeds safety size limit");
        }
        if (bytes.length >= 2) {
            if ((bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
                return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
            }
            if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
                return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
            }
        }
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        try {
            CharBuffer decoded = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes));
            return decoded.toString();
        } catch (CharacterCodingException ignored) {
            return new String(bytes, GB18030);
        }
    }

    private static boolean hasUtf16Bom(byte[] bytes) {
        if (bytes.length < 2) return false;
        int b0 = bytes[0] & 0xFF;
        int b1 = bytes[1] & 0xFF;
        return (b0 == 0xFE && b1 == 0xFF) || (b0 == 0xFF && b1 == 0xFE);
    }
}
