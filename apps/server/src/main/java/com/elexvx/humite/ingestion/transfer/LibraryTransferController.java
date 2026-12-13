package com.elexvx.humite.ingestion.transfer;

import com.elexvx.humite.catalog.BookFormat;
import com.elexvx.humite.ingestion.LibraryScanCoordinator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@Profile("api")
@RequestMapping("/api/v1/library-transfer")
@PreAuthorize("isAuthenticated()")
public class LibraryTransferController {
    private final LibraryTransferService service;

    public LibraryTransferController(LibraryTransferService service) {
        this.service = service;
    }

    @GetMapping("/summary")
    LibraryTransferService.ExportSummary summary(
            @RequestParam(required = false) BookFormat format,
            @RequestParam(required = false) String subjectCode) {
        return service.summary(format, subjectCode);
    }

    @GetMapping("/jobs")
    JobList jobs() {
        return new JobList(service.listJobs());
    }

    @GetMapping("/export")
    void exportArchive(
            @RequestParam(defaultValue = "CATEGORY_TITLE") String layout,
            @RequestParam(defaultValue = "true") boolean includeManifest,
            @RequestParam(required = false) BookFormat format,
            @RequestParam(required = false) String subjectCode,
            HttpServletResponse response,
            Principal principal) throws IOException {
        response.setContentType("application/zip");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename("humite-library-books.zip", StandardCharsets.UTF_8).build().toString());
        service.exportArchive(layout, includeManifest, format, subjectCode, response.getOutputStream(), principal);
    }

    @PostMapping(path = "/import", consumes = {MediaType.APPLICATION_OCTET_STREAM_VALUE, "application/zip", "application/x-zip-compressed"})
    LibraryTransferService.TransferJob importStream(
            @RequestParam(required = false) UUID libraryRootId,
            @RequestParam(defaultValue = "true") boolean publishToDisplay,
            @RequestHeader(value = "X-Humite-Filename", required = false) String headerFilename,
            @RequestParam(required = false) String filename,
            HttpServletRequest request,
            Principal principal) throws IOException {
        String resolvedName = filename != null && !filename.isBlank()
                ? filename
                : decodeHeaderFilename(headerFilename);
        return service.importArchive(libraryRootId, resolvedName, request.getInputStream(), publishToDisplay, principal);
    }

    private static String decodeHeaderFilename(String headerFilename) {
        if (headerFilename == null || headerFilename.isBlank()) return null;
        try {
            return URLDecoder.decode(headerFilename, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {
            return headerFilename;
        }
    }

    @PostMapping(path = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    LibraryTransferService.TransferJob importMultipart(
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) UUID libraryRootId,
            @RequestParam(defaultValue = "true") boolean publishToDisplay,
            Principal principal) throws IOException {
        return service.importArchive(libraryRootId, file.getOriginalFilename(), file.getInputStream(), publishToDisplay, principal);
    }

    @PostMapping("/scan")
    LibraryScanCoordinator.ScanSummary triggerScan(Principal principal) {
        return service.triggerNasScan(principal);
    }

    public record JobList(List<LibraryTransferService.TransferJob> items) {}
}
