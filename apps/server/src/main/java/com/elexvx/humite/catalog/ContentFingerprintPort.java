package com.elexvx.humite.catalog;

import java.io.IOException;
import java.nio.file.Path;

/** Port for computing content SHA-256 and quick metadata fingerprints. */
public interface ContentFingerprintPort {
    String sha256(Path path) throws IOException;
    String quick(Path path) throws IOException;
}
