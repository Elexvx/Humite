package com.elexvx.humite.catalog;


import jakarta.validation.Valid;
import com.elexvx.humite.catalog.BookStatusService.BookStatusRequest;
import com.elexvx.humite.catalog.BookStatusService.BookStatusResponse;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.users.UserRepository;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.Principal;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("api")
@RequestMapping("/api/v1/books")
// 私有目录读取、封面缓存与阅读状态变更统一入口。
// Unified private catalog controller handling reads, covers, and personal reading status updates.
public class BookController {
    private final BookRepository books;
    private final UserRepository users;
    private final BookStatusService statusService;

    public BookController(BookRepository books, UserRepository users) {
        this(books, users, (BookStatusService) null);
    }

    @Autowired
    public BookController(BookRepository books, UserRepository users,
                          ObjectProvider<BookStatusService> statusServiceProvider) {
        this(books, users, statusServiceProvider == null ? null : statusServiceProvider.getIfAvailable());
    }

    private BookController(BookRepository books, UserRepository users, BookStatusService statusService) {
        this.books = books;
        this.users = users;
        this.statusService = statusService;
    }

    @GetMapping
    BookRepository.BookPage list(@RequestParam(required = false) String q,
                                 @RequestParam(required = false) BookFormat format,
                                 @RequestParam(required = false) UUID categoryId,
                                 @RequestParam(required = false) String subjectCode,
                                 @RequestParam(defaultValue = "RECENT") BookSort sort,
                                 @RequestParam(required = false) String cursor,
                                 @RequestParam(defaultValue = "60") int limit,
                                 Principal principal) {
        return subjectCode == null ? books.list(userId(principal), q, format, categoryId, sort, cursor, limit)
                : books.list(userId(principal), q, format, categoryId, sort, cursor, limit, subjectCode);
    }

    @GetMapping("/revision")
    BookRepository.CatalogRevision revision(Principal principal) {
        return books.catalogRevision(userId(principal));
    }

    @GetMapping("/{id}")
    BookRepository.BookSummary get(@PathVariable UUID id, Principal principal) {
        return books.findSummary(userId(principal), id)
                .orElseThrow(() -> ApiException.localizedNotFound("BOOK_NOT_FOUND", "error.catalog.book_not_found"));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("isAuthenticated()")
    BookStatusResponse updateStatus(@PathVariable UUID id,
                                    @Valid @RequestBody(required = false) BookStatusRequest input,
                                    Principal principal) {
        return statusService.updateStatus(id, input, principal);
    }

    @GetMapping("/{id}/cover")
    ResponseEntity<FileSystemResource> cover(@PathVariable UUID id) {
        return buildCoverResponse(books, id, CacheControl.maxAge(Duration.ofDays(30)).cachePrivate());
    }

    static ResponseEntity<FileSystemResource> buildCoverResponse(BookRepository books, UUID id, CacheControl cacheControl) {
        var location = books.findCover(id)
                .orElseThrow(() -> ApiException.localizedNotFound("COVER_NOT_FOUND", "error.cover.not_generated"));
        Path root;
        Path cover;
        try {
            root = Path.of(location.canonicalRoot() == null ? location.configuredRoot() : location.canonicalRoot()).toRealPath();
            Path candidate = resolveCoverCandidate(root, location.relativePath());
            if (candidate == null) {
                throw ApiException.localizedNotFound("COVER_NOT_FOUND", "error.cover.cache_missing");
            }
            cover = candidate.toRealPath();
            if (!cover.startsWith(root)) throw ApiException.localizedNotFound("COVER_NOT_FOUND", "error.cover.cache_missing");
        } catch (java.io.IOException exception) {
            throw ApiException.localizedNotFound("COVER_NOT_FOUND", "error.cover.cache_missing");
        }
        String lower = cover.getFileName().toString().toLowerCase(Locale.ROOT);
        MediaType type = lower.endsWith(".png") ? MediaType.IMAGE_PNG
                : lower.endsWith(".webp") ? MediaType.parseMediaType("image/webp") : MediaType.IMAGE_JPEG;
        return ResponseEntity.ok().contentType(type).cacheControl(cacheControl)
                .body(new FileSystemResource(cover));
    }

    static Path resolveCoverCandidate(Path root, String relativePath) {
        if (relativePath == null || relativePath.isBlank()) return null;
        Path candidate = root.resolve(relativePath).normalize();
        if (!candidate.startsWith(root) || java.nio.file.Files.isSymbolicLink(candidate)
                || !java.nio.file.Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        return candidate;
    }

    private UUID userId(Principal principal) {
        return users.findByUsername(principal.getName()).orElseThrow().id();
    }
}
