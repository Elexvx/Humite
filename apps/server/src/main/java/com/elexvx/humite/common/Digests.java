package com.elexvx.humite.common;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Centralizes SHA-256 digest operations across storage, security, and ingestion modules. */
public final class Digests {
    private static final int STREAM_BUFFER_BYTES = 1024 * 1024;
    private static final HexFormat HEX = HexFormat.of();

    private Digests() {}

    public static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", unavailable);
        }
    }

    public static byte[] sha256Bytes(byte[] bytes) {
        return newSha256().digest(bytes);
    }

    public static byte[] sha256Bytes(String text) {
        return sha256Bytes(text.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Hex(byte[] bytes) {
        return HEX.formatHex(sha256Bytes(bytes));
    }

    public static String sha256Hex(String text) {
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Hex(MessageDigest digest) {
        return HEX.formatHex(digest.digest());
    }

    public static String sha256Hex(InputStream stream) throws IOException {
        MessageDigest digest = newSha256();
        try (DigestInputStream hashed = new DigestInputStream(stream, digest)) {
            hashed.transferTo(OutputStream.nullOutputStream());
        }
        return sha256Hex(digest);
    }

    public static String sha256Prefixed(String text) {
        return "sha256:" + sha256Hex(text);
    }

    public static String sha256Prefixed(Path path) throws IOException {
        MessageDigest digest = newSha256();
        byte[] buffer = new byte[STREAM_BUFFER_BYTES];
        try (InputStream input = Files.newInputStream(path)) {
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) {
                    digest.update(buffer, 0, read);
                }
            }
        }
        return "sha256:" + sha256Hex(digest);
    }
}
