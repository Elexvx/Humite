package com.elexvx.humite.filemanagement;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Read-only projection of an upload task history entry exposed to file management history views. */
public interface UploadHistoryEntryView {
    UUID id();
    String status();
    String title();
    String originalFilename();
    OffsetDateTime createdAt();
    OffsetDateTime updatedAt();
}
