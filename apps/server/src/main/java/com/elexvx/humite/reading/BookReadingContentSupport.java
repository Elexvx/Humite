package com.elexvx.humite.reading;

import com.elexvx.humite.catalog.BookFile;
import com.elexvx.humite.catalog.BookFormat;
import com.elexvx.humite.catalog.BookRepository;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.filemanagement.FileLeaseRepository;
import com.elexvx.humite.filemanagement.PathPolicy;
import com.elexvx.humite.ingestion.LibraryRootRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

/**
 * Shared read-lease lifecycle, managed-path resolution, byte-range streaming, and multi-format
 * readable extraction for authenticated and public display book reading endpoints.
 */
final class BookReadingContentSupport {
    private static final Duration READ_LEASE_DURATION = Duration.ofMinutes(15);

    private final BookRepository books;
    private final LibraryRootRepository roots;
    private final FileLeaseRepository leases;
    private final PathPolicy pathPolicy;

    BookReadingContentSupport(BookRepository books, LibraryRootRepository roots,
                              FileLeaseRepository leases, PathPolicy pathPolicy) {
        this.books = books;
        this.roots = roots;
        this.leases = leases;
        this.pathPolicy = pathPolicy;
    }

    BookFile requireBookFile(UUID bookId) {
        return books.findPreferredFile(bookId)
                .orElseThrow(() -> ApiException.localizedNotFound("BOOK_FILE_NOT_FOUND", "error.reading.book_file_not_found"));
    }

    ReadableContentSupport.ReadableBook readText(BookFile file, String bookTitle, String holderPrefix) throws Exception {
        var lease = acquireReadLease(file, holderPrefix);
        try {
            return ReadableContentSupport.read(resolvePath(file), file, bookTitle);
        } finally {
            leases.release(lease);
        }
    }

    ResponseEntity<byte[]> readComicPage(BookFile file, int index, String holderPrefix) throws Exception {
        if (file.format() != BookFormat.CBZ) {
            throw ApiException.localizedNotFound("BOOK_FILE_NOT_FOUND", "error.reading.book_file_not_found");
        }
        var lease = acquireReadLease(file, holderPrefix);
        try {
            byte[] bytes = ReadableContentSupport.readComicPage(resolvePath(file), index);
            if (bytes == null) {
                throw ApiException.localizedNotFound("BOOK_FILE_NOT_FOUND", "error.reading.book_file_not_found");
            }
            return ResponseEntity.ok()
                    .contentType(ReadableContentSupport.comicPageMediaType(bytes))
                    .cacheControl(CacheControl.noStore())
                    .body(bytes);
        } finally {
            leases.release(lease);
        }
    }

    void streamContent(BookFile file, String holderPrefix, String range,
                       HttpServletRequest request, HttpServletResponse response,
                       String attachmentFilename) throws Exception {
        var lease = acquireReadLease(file, holderPrefix);
        Path path;
        long size;
        BookContentResponse.ByteRange selected;
        try {
            path = resolvePath(file);
            size = Files.size(path);
            selected = BookContentResponse.select(response, range, size);
        } catch (Exception exception) {
            leases.release(lease);
            throw exception;
        }
        try {
            if (attachmentFilename != null) {
                response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(attachmentFilename, StandardCharsets.UTF_8).build().toString());
            }
            BookContentResponse.write(response, path, file.format(), selected, size,
                    HttpMethod.HEAD.matches(request.getMethod()));
        } finally {
            leases.release(lease);
        }
    }

    private FileLeaseRepository.Lease acquireReadLease(BookFile file, String holderPrefix) {
        return leases.acquireRead(file.id(), holderPrefix + ":" + UUID.randomUUID(), READ_LEASE_DURATION);
    }

    private Path resolvePath(BookFile file) throws IOException {
        var root = roots.findById(file.libraryRootId()).orElseThrow();
        Path rootPath = Path.of(root.canonicalPath() == null ? root.configuredPath() : root.canonicalPath());
        return pathPolicy.resolveExisting(rootPath, file.relativePath());
    }
}
