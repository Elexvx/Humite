package com.elexvx.humite.catalog;

import java.security.Principal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Outbound port for previewing and executing metadata-triggered file operations from catalog. */
public interface MetadataFileOperationPort {
    interface ConflictView {
        String code();
        String message();
        String path();
    }

    record SimpleConflict(String code, String message, String path) implements ConflictView {}

    interface PreviewView {
        UUID previewToken();
        Enum<?> type();
        String sourcePath();
        String targetPath();
        long requiredBytes();
        String expectedFingerprint();
        OffsetDateTime expiresAt();
        List<? extends ConflictView> conflicts();
        List<String> warnings();
    }

    interface OperationView {
        UUID id();
        Enum<?> type();
        Enum<?> status();
        String sourcePath();
        String targetPath();
        OffsetDateTime createdAt();
        String stage();
        String errorCode();
        String errorDetail();
    }

    PreviewView previewTitleRename(BookFile file, String newTitle, Principal principal);
    PreviewView previewMetadataWriteback(UUID bookFileId, String expectedFingerprint, Principal principal);
    OperationView executeMetadataWritebackSync(
            UUID previewToken,
            String expectedFingerprint,
            String idempotencyKey,
            Principal principal);
}
