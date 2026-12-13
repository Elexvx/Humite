package com.elexvx.humite.reading;

import com.elexvx.humite.catalog.BookFile;
import com.elexvx.humite.catalog.BookRepository;
import com.elexvx.humite.catalog.DisplayCatalogRepository;
import com.elexvx.humite.catalog.DisplayCatalogService;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.filemanagement.FileLeaseRepository;
import com.elexvx.humite.filemanagement.PathPolicy;
import com.elexvx.humite.ingestion.LibraryRootRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("api")
@RequestMapping("/api/v1/display-books/{bookId}")
// 仅公开展示书籍允许匿名读取正文，传输期间仍使用文件读租约。
// Allows anonymous content reads only for public display books while retaining read leases during transfer.
public class PublicReadingController {
    private final DisplayCatalogService display;
    private final BookReadingContentSupport transfer;

    public PublicReadingController(DisplayCatalogService display, BookRepository books, LibraryRootRepository roots,
                                   FileLeaseRepository leases, PathPolicy pathPolicy) {
        this.display = display;
        this.transfer = new BookReadingContentSupport(books, roots, leases, pathPolicy);
    }

    @GetMapping("/content")
    void content(@PathVariable UUID bookId,
                 @RequestHeader(value = HttpHeaders.RANGE, required = false) String range,
                 HttpServletRequest request,
                 HttpServletResponse response) throws Exception {
        streamContent(bookId, range, request, response, false);
    }

    @GetMapping("/download")
    void download(@PathVariable UUID bookId,
                  @RequestHeader(value = HttpHeaders.RANGE, required = false) String range,
                  HttpServletRequest request,
                  HttpServletResponse response) throws Exception {
        streamContent(bookId, range, request, response, true);
    }

    @GetMapping("/readable-text")
    ReadableContentSupport.ReadableBook readableText(@PathVariable UUID bookId) throws Exception {
        var publicBook = requireAvailablePublicBook(bookId);
        return transfer.readText(transfer.requireBookFile(bookId), publicBook.title(), "public-readable");
    }

    @GetMapping("/pages/{index}")
    org.springframework.http.ResponseEntity<byte[]> comicPage(@PathVariable UUID bookId, @PathVariable int index) throws Exception {
        requireAvailablePublicBook(bookId);
        return transfer.readComicPage(transfer.requireBookFile(bookId), index, "public-comic");
    }

    private void streamContent(UUID bookId, String range, HttpServletRequest request,
                               HttpServletResponse response, boolean attachment) throws Exception {
        var publicBook = requireAvailablePublicBook(bookId);
        BookFile file = transfer.requireBookFile(bookId);
        var session = request.getSession(false);
        String holderPrefix = "public-http:" + (session == null ? "anonymous" : session.getId());
        String filename = attachment
                ? com.elexvx.humite.filemanagement.BookPlacementPath.filename(
                        publicBook.title(), publicBook.author(), file.format(), null)
                : null;
        transfer.streamContent(file, holderPrefix, range, request, response, filename);
    }

    private DisplayCatalogRepository.DisplayBook requireAvailablePublicBook(UUID bookId) {
        var publicBook = display.findPublic(bookId);
        if (!publicBook.available()) {
            throw ApiException.localizedNotFound("BOOK_FILE_NOT_FOUND", "error.reading.book_file_unavailable");
        }
        return publicBook;
    }
}
