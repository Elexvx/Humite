package com.elexvx.humite.ai;

import com.elexvx.humite.auth.RolePermissionService;
import com.elexvx.humite.catalog.BookFile;
import com.elexvx.humite.catalog.BookFileStatus;
import com.elexvx.humite.catalog.BookRepository;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.filemanagement.infrastructure.BookTextSampler;
import com.elexvx.humite.filemanagement.infrastructure.KnowledgeTextGateway;
import com.elexvx.humite.ingestion.upload.BookUploadModels.BookUpload;
import com.elexvx.humite.ingestion.upload.BookUploadModels.BookUploadStatus;
import com.elexvx.humite.ingestion.upload.BookUploadService;
import com.elexvx.humite.users.HumiteUser;
import java.security.Principal;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;

/**
 * Shared authorization, per-user concurrency guard, and optimistic source-fingerprint verification
 * for AI book classification, term suggestion, and knowledge extraction previews.
 */
final class AiBookSourceSupport {
    private static final long ATTEMPT_TTL_MS = 60_000L;
    private static final long ATTEMPT_COOLDOWN_MS = 3_000L;

    record SourceRequest(AiBookClassificationService.Source source, UUID id, boolean consent) {}

    record LoadedSource(BookTextSampler.Sample sample, String fingerprint, String version) {}

    record Attempt(long started, boolean running) {}

    private final RolePermissionService permissions;
    private final BookRepository books;
    private final KnowledgeTextGateway texts;
    private final BookUploadService uploads;
    private final ConcurrentHashMap<UUID, Attempt> attempts = new ConcurrentHashMap<>();

    AiBookSourceSupport(RolePermissionService permissions, BookRepository books,
                        KnowledgeTextGateway texts, BookUploadService uploads) {
        this.permissions = permissions;
        this.books = books;
        this.texts = texts;
        this.uploads = uploads;
    }

    HumiteUser authorize(AiBookClassificationService.Source source, Principal principal) {
        HumiteUser actor = permissions.actor(principal);
        if (source == AiBookClassificationService.Source.BOOK) {
            permissions.require(principal, "reader.read");
            permissions.require(principal, "library.edit");
        } else {
            permissions.require(principal, "library.upload");
        }
        return actor;
    }

    Attempt acquire(UUID actorId) {
        long now = System.currentTimeMillis();
        attempts.entrySet().removeIf(entry -> !entry.getValue().running() && now - entry.getValue().started() > ATTEMPT_TTL_MS);
        Attempt attempt = new Attempt(now, true);
        Attempt accepted = attempts.compute(actorId, (id, previous) -> previous != null
                && (previous.running() || now - previous.started() < ATTEMPT_COOLDOWN_MS) ? previous : attempt);
        if (accepted != attempt) {
            throw ApiException.localized(HttpStatus.TOO_MANY_REQUESTS, "AI_BUSY", "error.ai.busy");
        }
        return attempt;
    }

    void release(UUID actorId, Attempt attempt) {
        attempts.replace(actorId, attempt, new Attempt(attempt.started(), false));
    }

    LoadedSource load(AiBookClassificationService.Source source, UUID id, Principal principal,
                      boolean verifyBookAfterSample, String uploadChangedKey, String bookChangedKey) throws Exception {
        try {
            if (source == AiBookClassificationService.Source.BOOK) {
                if (!books.exists(id)) {
                    throw ApiException.localizedNotFound("BOOK_NOT_FOUND", "error.catalog.book_not_found_short");
                }
                BookFile before = currentBookFile(id);
                BookTextSampler.Sample sample = texts.sample(before);
                if (verifyBookAfterSample) {
                    BookFile after = currentBookFile(id);
                    if (!sameBookFile(before, after)) {
                        throw ApiException.localizedConflict("AI_SOURCE_CHANGED", bookChangedKey);
                    }
                }
                return new LoadedSource(sample, before.fingerprint(),
                        "BOOK:" + before.id() + ":" + before.fingerprint() + ":" + before.status());
            }

            BookUpload before = readyUpload(id, principal);
            BookTextSampler.Sample sample = uploads.sampleText(id, principal);
            BookUpload after = readyUpload(id, principal);
            if (!sameUploadVersion(before, after)) {
                throw ApiException.localizedConflict("AI_SOURCE_CHANGED", uploadChangedKey);
            }
            return new LoadedSource(sample, after.fingerprint(), uploadVersion(after));
        } catch (ApiException exception) {
            throw exception;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw exception;
        } catch (Exception exception) {
            throw ApiException.localized(HttpStatus.UNPROCESSABLE_CONTENT, "AI_SOURCE_UNREADABLE", "error.ai.source_unreadable");
        }
    }

    boolean sameUploadAfterExternalCheck(UUID id, Principal principal, String previousVersion) throws Exception {
        uploads.verifyTextSource(id, principal);
        BookUpload current = readyUpload(id, principal);
        return previousVersion.equals(uploadVersion(current));
    }

    private BookFile currentBookFile(UUID id) {
        return books.findPreferredFile(id)
                .filter(candidate -> candidate.bookId().equals(id) && candidate.status() == BookFileStatus.AVAILABLE)
                .orElseThrow(() -> ApiException.localizedNotFound("BOOK_FILE_NOT_FOUND", "error.catalog.book_file_readable_not_found"));
    }

    private static boolean sameBookFile(BookFile left, BookFile right) {
        return left.id().equals(right.id()) && left.status() == right.status()
                && left.fingerprint().equals(right.fingerprint());
    }

    private BookUpload readyUpload(UUID id, Principal principal) {
        BookUpload upload = uploads.get(id, principal);
        if (upload.status() != BookUploadStatus.READY_FOR_REVIEW) {
            throw ApiException.localizedConflict("UPLOAD_STATE", "error.ai.upload_state_invalid");
        }
        return upload;
    }

    private static boolean sameUploadVersion(BookUpload left, BookUpload right) {
        return left.status() == right.status() && left.status() == BookUploadStatus.READY_FOR_REVIEW
                && Objects.equals(left.fingerprint(), right.fingerprint())
                && Objects.equals(left.expiresAt(), right.expiresAt());
    }

    private static String uploadVersion(BookUpload upload) {
        return "UPLOAD:" + upload.fingerprint() + ":" + upload.status() + ":" + upload.expiresAt();
    }
}
