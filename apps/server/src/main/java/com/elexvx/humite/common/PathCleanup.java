package com.elexvx.humite.common;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import org.slf4j.Logger;

/** Best-effort filesystem cleanup helpers that log cleanup failures instead of silently swallowing them. */
public final class PathCleanup {
    private PathCleanup() {}

    public static void deleteQuietly(Path path, Logger log) {
        if (path == null) return;
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            if (log != null) {
                log.warn("Failed to delete path={}: {}", path, exception.getMessage());
            }
        }
    }

    public static void deleteRecursively(Path directory, Logger log) {
        if (directory == null || !Files.exists(directory)) return;
        try (var stream = Files.walk(directory)) {
            stream.sorted(Comparator.reverseOrder())
                    .forEach(path -> deleteQuietly(path, log));
        } catch (IOException exception) {
            if (log != null) {
                log.warn("Failed to clean directory={}: {}", directory, exception.getMessage());
            }
        }
    }
}
