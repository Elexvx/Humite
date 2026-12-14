package com.elexvx.humite.catalog;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Read-only view of a configured library storage root exposed to lower layers. */
public interface LibraryRootView {
    UUID id();
    String name();
    String configuredPath();
    String canonicalPath();
    boolean isOnline();
    boolean canRead();
    boolean canWrite();
    boolean canAtomicMove();
    boolean canStage();
    Long freeBytes();
    OffsetDateTime lastCapabilityCheckAt();
    OffsetDateTime lastScanAt();
}
