package com.elexvx.humite.common;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DigestsTest {
    @TempDir
    Path tempDir;

    @Test
    void computesExpectedSha256HexAndPrefixedValues() throws IOException {
        String expectedEmpty = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
        assertEquals(expectedEmpty, Digests.sha256Hex(""));
        assertEquals("sha256:" + expectedEmpty, Digests.sha256Prefixed(""));
        assertEquals(expectedEmpty, Digests.sha256Hex(new ByteArrayInputStream(new byte[0])));

        byte[] hello = "hello".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(Digests.sha256Bytes("hello"), Digests.sha256Bytes(hello));
        assertEquals(Digests.sha256Hex(hello), Digests.sha256Hex("hello"));

        Path file = tempDir.resolve("sample.txt");
        Files.writeString(file, "hello", StandardCharsets.UTF_8);
        assertEquals("sha256:" + Digests.sha256Hex("hello"), Digests.sha256Prefixed(file));
        assertTrue(Digests.sha256Prefixed(file).startsWith("sha256:"));
    }
}
