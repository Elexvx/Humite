package com.elexvx.humite.common;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

class PathCleanupTest {
    @TempDir
    Path tempDir;

    @Test
    void deletesFilesAndNestedDirectoriesSafely() throws IOException {
        Path file = tempDir.resolve("single.txt");
        Files.writeString(file, "temp");
        PathCleanup.deleteQuietly(file, LoggerFactory.getLogger(PathCleanupTest.class));
        assertFalse(Files.exists(file));

        Path nestedDir = tempDir.resolve("nested/sub");
        Files.createDirectories(nestedDir);
        Files.writeString(nestedDir.resolve("item.txt"), "data");
        PathCleanup.deleteRecursively(tempDir.resolve("nested"), LoggerFactory.getLogger(PathCleanupTest.class));
        assertFalse(Files.exists(tempDir.resolve("nested")));

        assertDoesNotThrow(() -> PathCleanup.deleteQuietly(null, null));
        assertDoesNotThrow(() -> PathCleanup.deleteRecursively(tempDir.resolve("missing"), null));
    }
}
