package com.elexvx.humite.ingestion.transfer;

import com.elexvx.humite.audit.AuditService;
import com.elexvx.humite.catalog.BookFormat;
import com.elexvx.humite.catalog.BookIdentifier;
import com.elexvx.humite.catalog.BookMetadataRepository;
import com.elexvx.humite.catalog.BookMetadataRepository.BookMetadata;
import com.elexvx.humite.catalog.BookRepository;
import com.elexvx.humite.catalog.DisplayCatalogService;
import com.elexvx.humite.catalog.ThemaSubjects;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.common.HumiteMessages;
import com.elexvx.humite.common.PathCleanup;
import com.elexvx.humite.config.HumiteProperties;
import com.elexvx.humite.filemanagement.BookPlacementPath;
import com.elexvx.humite.filemanagement.FileFingerprints;
import com.elexvx.humite.filemanagement.FileInspector;
import com.elexvx.humite.filemanagement.FileLeaseRepository;
import com.elexvx.humite.filemanagement.PathPolicy;
import com.elexvx.humite.ingestion.BookMetadataExtractor;
import com.elexvx.humite.ingestion.CatalogIngestionRepository;
import com.elexvx.humite.ingestion.ExtractedBook;
import com.elexvx.humite.ingestion.LibraryRoot;
import com.elexvx.humite.ingestion.LibraryRootRepository;
import com.elexvx.humite.ingestion.LibraryRootWatchService;
import com.elexvx.humite.ingestion.LibraryScanCoordinator;
import com.elexvx.humite.users.UserRepository;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.Principal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.jooq.DSLContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Streams categorized ZIP archives out of the library and automatically ingests uploaded ZIP bundles
 * (supporting both Humite export manifests and raw third-party book folders) directly into the catalog.
 */
@Service
public class LibraryTransferService {
    private static final Logger log = LoggerFactory.getLogger(LibraryTransferService.class);
    private static final String MANIFEST_ENTRY = "humite-manifest.json";
    private static final int MAX_IMPORT_ENTRIES = 5_000;
    private static final long MAX_IMPORT_ZIP_BYTES = 4L * 1024 * 1024 * 1024L;
    private static final long MAX_IMPORT_UNCOMPRESSED_BYTES = 16L * 1024 * 1024 * 1024L;

    public record ExportSummary(int totalBooks, Map<String, Integer> byFormat, Map<String, Integer> byCategory) {}

    public record Manifest(int version, OffsetDateTime exportedAt, String layout, List<ManifestEntry> books) {}

    public record ManifestEntry(
            UUID bookId,
            String archivePath,
            String coverArchivePath,
            BookFormat format,
            String fingerprint,
            String title,
            String subtitle,
            List<String> authors,
            List<String> translators,
            String language,
            String publisher,
            String publishedDate,
            String isbn,
            List<BookIdentifier> identifiers,
            Integer rating,
            String description,
            String series,
            BigDecimal seriesIndex,
            List<String> tags,
            List<String> subjectCodes,
            String authorBiography,
            String tableOfContents,
            boolean publiclyVisible) {}

    public record TransferItemResult(
            String entryName,
            String status,
            String title,
            String author,
            String format,
            String targetPath,
            UUID bookId,
            String detail) {}

    public record TransferJob(
            UUID id,
            String kind,
            String status,
            String sourceName,
            String layout,
            int totalItems,
            int importedCount,
            int duplicateCount,
            int failedCount,
            String errorMessage,
            List<TransferItemResult> items,
            OffsetDateTime createdAt,
            OffsetDateTime completedAt) {}

    private record ExportableBook(
            UUID bookId,
            UUID fileId,
            UUID rootId,
            String relativePath,
            BookFormat format,
            String fingerprint,
            BookMetadata metadata) {}

    private final DSLContext dsl;
    private final BookRepository books;
    private final BookMetadataRepository metadataRepo;
    private final LibraryRootRepository roots;
    private final CatalogIngestionRepository catalog;
    private final DisplayCatalogService display;
    private final UserRepository users;
    private final FileInspector inspector;
    private final FileFingerprints fingerprints;
    private final PathPolicy pathPolicy;
    private final BookMetadataExtractor extractor;
    private final FileLeaseRepository leases;
    private final LibraryScanCoordinator scanner;
    private final LibraryRootWatchService watcher;
    private final AuditService audit;
    private final HumiteProperties properties;
    private final HumiteMessages messages;
    private final ObjectMapper json;
    private final TransactionTemplate transactions;
    private com.elexvx.humite.users.AdvancedSettingsService advancedSettings;

    public LibraryTransferService(
            DSLContext dsl,
            BookRepository books,
            BookMetadataRepository metadataRepo,
            LibraryRootRepository roots,
            CatalogIngestionRepository catalog,
            DisplayCatalogService display,
            UserRepository users,
            FileInspector inspector,
            FileFingerprints fingerprints,
            PathPolicy pathPolicy,
            BookMetadataExtractor extractor,
            FileLeaseRepository leases,
            LibraryScanCoordinator scanner,
            ObjectProvider<LibraryRootWatchService> watcherProvider,
            AuditService audit,
            HumiteProperties properties,
            ObjectProvider<HumiteMessages> messagesProvider,
            ObjectProvider<ObjectMapper> jsonProvider,
            TransactionTemplate transactions) {
        this.dsl = dsl;
        this.books = books;
        this.metadataRepo = metadataRepo;
        this.roots = roots;
        this.catalog = catalog;
        this.display = display;
        this.users = users;
        this.inspector = inspector;
        this.fingerprints = fingerprints;
        this.pathPolicy = pathPolicy;
        this.extractor = extractor;
        this.leases = leases;
        this.scanner = scanner;
        this.watcher = watcherProvider == null ? null : watcherProvider.getIfAvailable();
        this.audit = audit;
        this.properties = properties;
        this.messages = messagesProvider != null && messagesProvider.getIfAvailable() != null
                ? messagesProvider.getIfAvailable() : HumiteMessages.defaultInstance();
        this.json = jsonProvider != null && jsonProvider.getIfAvailable() != null
                ? jsonProvider.getIfAvailable() : new ObjectMapper();
        this.transactions = transactions;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setAdvancedSettings(com.elexvx.humite.users.AdvancedSettingsService advancedSettings) {
        this.advancedSettings = advancedSettings;
    }

    public ExportSummary summary(BookFormat formatFilter, String subjectCode) {
        String resolvedSubject = ThemaSubjects.filter(subjectCode);
        StringBuilder sql = new StringBuilder("""
                select bf.format, b.subject_codes
                  from books b
                  join lateral (
                    select f.format from book_files f
                     where f.book_id = b.id and f.status = 'AVAILABLE'
                     order by f.id limit 1
                  ) bf on true
                 where 1 = 1
                """);
        List<Object> params = new ArrayList<>();
        if (formatFilter != null) {
            sql.append(" and bf.format = ?");
            params.add(formatFilter.name());
        }
        if ("UNCLASSIFIED".equals(resolvedSubject)) {
            sql.append(" and cardinality(b.subject_codes) = 0");
        } else if (resolvedSubject != null) {
            sql.append(" and exists (select 1 from unnest(b.subject_codes) sc where sc like ?)");
            params.add(resolvedSubject + "%");
        }
        var rows = dsl.fetch(sql.toString(), params.toArray());
        Map<String, Integer> byFormat = new LinkedHashMap<>();
        Map<String, Integer> byCategory = new LinkedHashMap<>();
        for (var row : rows) {
            String formatName = row.get("format", String.class);
            if (formatName != null) {
                byFormat.merge(formatName, 1, Integer::sum);
            }
            String[] codes = row.get("subject_codes", String[].class);
            String category = BookPlacementPath.categoryFolder(codes == null ? List.of() : Arrays.asList(codes));
            byCategory.merge(category, 1, Integer::sum);
        }
        return new ExportSummary(rows.size(), byFormat, byCategory);
    }

    public List<TransferJob> listJobs() {
        return dsl.fetch("""
                select id, kind, status, source_name, layout, total_items, imported_count,
                       duplicate_count, failed_count, error_message, items_json::text as items_text,
                       created_at, completed_at
                  from library_transfer_jobs
                 order by created_at desc
                 limit 20
                """).map(record -> new TransferJob(
                record.get("id", UUID.class),
                record.get("kind", String.class),
                record.get("status", String.class),
                record.get("source_name", String.class),
                record.get("layout", String.class),
                record.get("total_items", Integer.class),
                record.get("imported_count", Integer.class),
                record.get("duplicate_count", Integer.class),
                record.get("failed_count", Integer.class),
                record.get("error_message", String.class),
                parseItems(record.get("items_text", String.class)),
                record.get("created_at", OffsetDateTime.class),
                record.get("completed_at", OffsetDateTime.class)));
    }

    public LibraryScanCoordinator.ScanSummary triggerNasScan(Principal principal) {
        UUID actorId = actorId(principal);
        if (watcher != null) {
            watcher.refreshWatches();
        }
        var summary = scanner.scanAll();
        audit.record(actorId, "LIBRARY_SCAN_TRIGGERED", "LIBRARY_ROOT", "ALL", null, null, null, null,
                summary.failed() == 0 ? "SUCCEEDED" : "PARTIAL",
                json.writeValueAsString(Map.of("seen", summary.seen(), "changed", summary.changed(), "failed", summary.failed())));
        return summary;
    }

    public void exportArchive(String layout, boolean includeManifest, BookFormat formatFilter,
                              String subjectCode, OutputStream output, Principal principal) throws IOException {
        UUID actorId = actorId(principal);
        String resolvedLayout = normalizeLayout(layout);
        UUID jobId = UUID.randomUUID();
        List<ExportableBook> items = loadExportableBooks(formatFilter, subjectCode);
        Map<UUID, LibraryRoot> rootCache = new HashMap<>();
        for (LibraryRoot root : roots.findAll()) {
            rootCache.put(root.id(), root);
        }

        Set<String> usedZipPaths = new HashSet<>();
        List<ManifestEntry> manifestEntries = new ArrayList<>();
        List<TransferItemResult> results = new ArrayList<>();
        int exported = 0;
        int failed = 0;

        try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(output), StandardCharsets.UTF_8)) {
            for (ExportableBook item : items) {
                LibraryRoot root = rootCache.get(item.rootId());
                if (root == null || !root.canRead() || root.status() == LibraryRoot.RootStatus.OFFLINE) {
                    failed++;
                    results.add(new TransferItemResult(item.relativePath(), "FAILED", item.metadata().title(),
                            firstAuthor(item.metadata().authors()), item.format().name(), null, item.bookId(),
                            "Library root unavailable"));
                    continue;
                }
                Path rootPath = Path.of(root.canonicalPath() == null ? root.configuredPath() : root.canonicalPath());
                FileLeaseRepository.Lease lease = leases.acquireRead(item.fileId(), "transfer-export:" + jobId, Duration.ofMinutes(10));
                try {
                    Path source = pathPolicy.resolveExisting(rootPath, item.relativePath());
                    String desiredPath = BookPlacementPath.exportRelativePath(
                            resolvedLayout,
                            item.metadata().title(),
                            firstAuthor(item.metadata().authors()),
                            item.metadata().subjectCodes(),
                            item.format(),
                            messages);
                    String archivePath = BookPlacementPath.resolveUniqueZipPath(usedZipPaths, desiredPath);
                    zos.putNextEntry(new ZipEntry(archivePath));
                    Files.copy(source, zos);
                    zos.closeEntry();

                    String coverArchivePath = null;
                    if (includeManifest) {
                        coverArchivePath = writeCoverEntry(zos, usedZipPaths, item.bookId(), rootPath);
                        manifestEntries.add(new ManifestEntry(
                                item.bookId(), archivePath, coverArchivePath, item.format(), item.fingerprint(),
                                item.metadata().title(), item.metadata().subtitle(), item.metadata().authors(),
                                item.metadata().translators(), item.metadata().language(), item.metadata().publisher(),
                                item.metadata().publishedDate(), item.metadata().isbn(), item.metadata().identifiers(),
                                item.metadata().rating(), item.metadata().description(), item.metadata().series(),
                                item.metadata().seriesIndex(), item.metadata().tags(), item.metadata().subjectCodes(),
                                item.metadata().authorBiography(), item.metadata().tableOfContents(),
                                item.metadata().publiclyVisible()));
                    }
                    exported++;
                    if (results.size() < 200) {
                        results.add(new TransferItemResult(item.relativePath(), "EXPORTED", item.metadata().title(),
                                firstAuthor(item.metadata().authors()), item.format().name(), archivePath, item.bookId(), null));
                    }
                } catch (Exception exception) {
                    failed++;
                    if (results.size() < 200) {
                        results.add(new TransferItemResult(item.relativePath(), "FAILED", item.metadata().title(),
                                firstAuthor(item.metadata().authors()), item.format().name(), null, item.bookId(),
                                bounded(exception.getMessage())));
                    }
                } finally {
                    leases.release(lease);
                }
            }

            if (includeManifest) {
                Manifest manifest = new Manifest(1, OffsetDateTime.now(), resolvedLayout, manifestEntries);
                zos.putNextEntry(new ZipEntry(MANIFEST_ENTRY));
                zos.write(json.writerWithDefaultPrettyPrinter().writeValueAsBytes(manifest));
                zos.closeEntry();
            }
            zos.finish();
        }

        String status = failed == 0 ? "SUCCEEDED" : exported > 0 ? "PARTIAL" : "FAILED";
        saveJob(jobId, "EXPORT", status, "humite-library-export.zip", resolvedLayout,
                items.size(), exported, 0, failed, null, results, actorId);
        audit.record(actorId, "LIBRARY_BATCH_EXPORTED", "LIBRARY_TRANSFER", jobId.toString(),
                resolvedLayout, null, null, null, status,
                json.writeValueAsString(Map.of("exported", exported, "failed", failed)));
    }

    public TransferJob importArchive(UUID libraryRootId, String originalFilename, InputStream body,
                                     boolean publishToDisplay, Principal principal) {
        UUID actorId = actorId(principal);
        LibraryRoot root = resolveWritableRoot(libraryRootId);
        Path rootPath = rootPath(root);
        UUID jobId = UUID.randomUUID();
        String safeSourceName = (originalFilename == null || originalFilename.isBlank()) ? "import.zip" : originalFilename.strip();
        Path jobDir = rootPath.resolve(".humite-staging/transfers/" + jobId).normalize();
        Path archiveFile = jobDir.resolve("bundle.zip");

        int total = 0;
        int imported = 0;
        int duplicates = 0;
        int failed = 0;
        List<TransferItemResult> results = new ArrayList<>();

        try {
            if (!jobDir.startsWith(rootPath)) {
                throw ApiException.localizedBadRequest("INVALID_STAGING_DIR", "error.upload.staging_path_invalid");
            }
            Files.createDirectories(jobDir);
            copyBoundedStream(body, archiveFile, MAX_IMPORT_ZIP_BYTES);

            try (ZipFile zip = new ZipFile(archiveFile.toFile(), StandardCharsets.UTF_8)) {
                Map<String, ManifestEntry> manifestByPath = new HashMap<>();
                Map<String, ManifestEntry> manifestByFingerprint = new HashMap<>();
                loadManifest(zip, manifestByPath, manifestByFingerprint);

                List<ZipEntry> bookEntries = new ArrayList<>();
                long totalDeclaredUncompressed = 0L;
                int entryCount = 0;
                var enumeration = zip.entries();
                while (enumeration.hasMoreElements()) {
                    ZipEntry entry = enumeration.nextElement();
                    entryCount++;
                    if (entryCount > MAX_IMPORT_ENTRIES) {
                        throw ApiException.localizedBadRequest("ZIP_TOO_MANY_ENTRIES", "error.upload.inspection_failed");
                    }
                    if (entry.isDirectory()) continue;
                    String entryName = normalizeZipEntryName(entry.getName());
                    if (entryName == null || isIgnoredEntry(entryName)) continue;
                    if (entry.getSize() > 0) {
                        totalDeclaredUncompressed += entry.getSize();
                        if (totalDeclaredUncompressed > MAX_IMPORT_UNCOMPRESSED_BYTES) {
                            throw ApiException.localized(HttpStatus.CONTENT_TOO_LARGE, "UPLOAD_SIZE_LIMIT", "error.upload.file_too_large");
                        }
                    }
                    if (BookFormat.fromFilename(entryName).isPresent()) {
                        bookEntries.add(entry);
                    }
                }

                total = bookEntries.size();
                if (total == 0) {
                    throw ApiException.localizedBadRequest("EMPTY_ARCHIVE", "error.upload.unsupported_format");
                }

                long maxBookFileSize = advancedSettings != null
                        ? advancedSettings.uploadMaxFileSizeBytes()
                        : properties.upload().maxFileSize();
                long actualUncompressedTotal = 0L;
                for (ZipEntry entry : bookEntries) {
                    String entryName = normalizeZipEntryName(entry.getName());
                    BookFormat format = BookFormat.fromFilename(entryName).orElseThrow();
                    Path itemPart = jobDir.resolve("book-" + UUID.randomUUID() + "." + format.extension());
                    String titleHint = baseName(entryName);
                    try {
                        long remainingAllowance = Math.max(0L, MAX_IMPORT_UNCOMPRESSED_BYTES - actualUncompressedTotal);
                        if (remainingAllowance == 0L) {
                            throw ApiException.localized(HttpStatus.CONTENT_TOO_LARGE, "UPLOAD_SIZE_LIMIT", "error.upload.file_too_large");
                        }
                        try (InputStream zis = zip.getInputStream(entry)) {
                            actualUncompressedTotal += copyBoundedStream(
                                    zis, itemPart, Math.min(maxBookFileSize, remainingAllowance));
                        }
                        FileStore store = Files.getFileStore(rootPath);
                        if (store.getUsableSpace() < Files.size(itemPart) + 64L * 1024 * 1024) {
                            throw new IllegalStateException(messages.get("error.upload.insufficient_space"));
                        }
                        String fingerprint = fingerprints.sha256(itemPart);
                        UUID existingBookId = catalog.duplicateBookId(fingerprint);
                        if (existingBookId != null) {
                            duplicates++;
                            results.add(new TransferItemResult(entryName, "DUPLICATE", titleHint, null, format.name(),
                                    null, existingBookId, null));
                            continue;
                        }
                        var inspection = inspector.inspect(itemPart, format);
                        if (!inspection.parseable()) {
                            failed++;
                            results.add(new TransferItemResult(entryName, "FAILED", titleHint, null, format.name(),
                                    null, null, messages.get("error.upload.unparseable")));
                            continue;
                        }

                        ExtractedBook extracted = extractor.extract(itemPart, format, rootPath, fingerprint, titleHint);
                        ManifestEntry manifest = manifestByPath.getOrDefault(entryName, manifestByFingerprint.get(fingerprint));
                        String folderHint = parentFolder(entryName);
                        ExtractedBook merged = mergeMetadata(extracted, manifest, folderHint, format);

                        String desiredRelative = BookPlacementPath.relativePath(
                                merged.title(), merged.authors(), merged.subjectCodes(), format, messages);
                        String uniqueRelative = BookPlacementPath.resolveUniqueRelativePath(rootPath, desiredRelative, pathPolicy);
                        Path finalTarget = pathPolicy.resolveTarget(rootPath, uniqueRelative);
                        Files.createDirectories(finalTarget.getParent());
                        Files.move(itemPart, finalTarget);

                        UUID bookId = UUID.randomUUID();
                        CatalogIngestionRepository.CoverAssetInput coverAsset = persistImportedCover(
                                zip, manifest, merged, rootPath, bookId);
                        var attributes = Files.readAttributes(finalTarget, BasicFileAttributes.class);
                        boolean shouldPublish = publishToDisplay || (manifest != null && manifest.publiclyVisible());

                        try {
                            transactions.executeWithoutResult(status -> {
                                catalog.createUploaded(
                                        bookId, actorId, root.id(), uniqueRelative,
                                        uniqueRelative.toLowerCase(Locale.ROOT), format, attributes, fingerprint,
                                        inspection, merged, "{}", new String[0], coverAsset);
                                if (shouldPublish) {
                                    display.publish(bookId, actorId);
                                }
                            });
                            imported++;
                            results.add(new TransferItemResult(entryName, "IMPORTED", merged.title(),
                                    merged.author(), format.name(), uniqueRelative, bookId, null));
                        } catch (CatalogIngestionRepository.DuplicateFingerprintException dup) {
                            Files.deleteIfExists(finalTarget);
                            BookPlacementPath.pruneEmptyParents(finalTarget, rootPath);
                            duplicates++;
                            results.add(new TransferItemResult(entryName, "DUPLICATE", merged.title(),
                                    merged.author(), format.name(), null, dup.bookId(), null));
                        } catch (Exception dbEx) {
                            Files.deleteIfExists(finalTarget);
                            BookPlacementPath.pruneEmptyParents(finalTarget, rootPath);
                            throw dbEx;
                        }
                    } catch (ApiException limitEx) {
                        if ("UPLOAD_SIZE_LIMIT".equals(limitEx.code())
                                && actualUncompressedTotal >= MAX_IMPORT_UNCOMPRESSED_BYTES) {
                            throw limitEx;
                        }
                        failed++;
                        results.add(new TransferItemResult(entryName, "FAILED", titleHint, null, format.name(),
                                null, null, bounded(limitEx.getMessage())));
                    } catch (Exception itemEx) {
                        failed++;
                        results.add(new TransferItemResult(entryName, "FAILED", titleHint, null, format.name(),
                                null, null, bounded(itemEx.getMessage())));
                    } finally {
                        Files.deleteIfExists(itemPart);
                    }
                }
            }

            String jobStatus = failed == 0 ? "SUCCEEDED" : imported > 0 ? "PARTIAL" : "FAILED";
            TransferJob job = saveJob(jobId, "IMPORT", jobStatus, safeSourceName, BookPlacementPath.LAYOUT_CATEGORY_FORMAT_TITLE,
                    total, imported, duplicates, failed, null, results, actorId);
            audit.record(actorId, "LIBRARY_BATCH_IMPORTED", "LIBRARY_TRANSFER", jobId.toString(),
                    safeSourceName, root.name(), null, null, jobStatus,
                    json.writeValueAsString(Map.of("imported", imported, "duplicates", duplicates, "failed", failed)));
            return job;
        } catch (ApiException apiEx) {
            saveJob(jobId, "IMPORT", "FAILED", safeSourceName, BookPlacementPath.LAYOUT_CATEGORY_FORMAT_TITLE,
                    total, imported, duplicates, failed, bounded(apiEx.getMessage()), results, actorId);
            throw apiEx;
        } catch (Exception ex) {
            saveJob(jobId, "IMPORT", "FAILED", safeSourceName, BookPlacementPath.LAYOUT_CATEGORY_FORMAT_TITLE,
                    total, imported, duplicates, failed, bounded(ex.getMessage()), results, actorId);
            throw new ApiException(HttpStatus.BAD_REQUEST, "IMPORT_ARCHIVE_FAILED", bounded(ex.getMessage()));
        } finally {
            deleteRecursively(jobDir);
        }
    }

    private List<ExportableBook> loadExportableBooks(BookFormat formatFilter, String subjectCode) {
        String resolvedSubject = ThemaSubjects.filter(subjectCode);
        StringBuilder sql = new StringBuilder("""
                select b.id as book_id, bf.id as file_id, bf.library_root_id, bf.relative_path, bf.format, bf.fingerprint
                  from books b
                  join lateral (
                    select f.* from book_files f
                     where f.book_id = b.id and f.status = 'AVAILABLE'
                     order by f.id limit 1
                  ) bf on true
                 where 1 = 1
                """);
        List<Object> params = new ArrayList<>();
        if (formatFilter != null) {
            sql.append(" and bf.format = ?");
            params.add(formatFilter.name());
        }
        if ("UNCLASSIFIED".equals(resolvedSubject)) {
            sql.append(" and cardinality(b.subject_codes) = 0");
        } else if (resolvedSubject != null) {
            sql.append(" and exists (select 1 from unnest(b.subject_codes) sc where sc like ?)");
            params.add(resolvedSubject + "%");
        }
        var rows = dsl.fetch(sql.toString(), params.toArray());
        List<UUID> bookIds = rows.map(row -> row.get("book_id", UUID.class));
        Map<UUID, BookMetadata> metadataByBookId = metadataRepo.findAll(bookIds);
        List<ExportableBook> list = new ArrayList<>();
        for (var row : rows) {
            UUID bookId = row.get("book_id", UUID.class);
            BookMetadata meta = metadataByBookId.get(bookId);
            if (meta == null) {
                meta = metadataRepo.find(bookId).orElse(null);
            }
            if (meta == null) continue;
            list.add(new ExportableBook(
                    bookId,
                    row.get("file_id", UUID.class),
                    row.get("library_root_id", UUID.class),
                    row.get("relative_path", String.class),
                    BookFormat.valueOf(row.get("format", String.class)),
                    row.get("fingerprint", String.class),
                    meta));
        }
        list.sort(Comparator.comparing((ExportableBook item) -> BookPlacementPath.categoryFolder(item.metadata().subjectCodes()))
                .thenComparing(item -> Objects.toString(item.metadata().title(), ""))
                .thenComparing(item -> Objects.toString(firstAuthor(item.metadata().authors()), ""))
                .thenComparing(ExportableBook::bookId));
        return list;
    }

    private String writeCoverEntry(ZipOutputStream zos, Set<String> usedZipPaths, UUID bookId, Path rootPath) throws IOException {
        var cover = books.findCover(bookId).orElse(null);
        if (cover == null || cover.relativePath() == null) return null;
        Path coverPath = rootPath.resolve(cover.relativePath()).normalize();
        if (!coverPath.startsWith(rootPath) || Files.isSymbolicLink(coverPath)
                || !Files.isRegularFile(coverPath, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        String name = coverPath.getFileName().toString().toLowerCase(Locale.ROOT);
        String ext = name.endsWith(".png") ? "png" : name.endsWith(".webp") ? "webp" : "jpg";
        String zipPath = BookPlacementPath.resolveUniqueZipPath(usedZipPaths, ".humite-export/covers/" + bookId + "." + ext);
        zos.putNextEntry(new ZipEntry(zipPath));
        Files.copy(coverPath, zos);
        zos.closeEntry();
        return zipPath;
    }

    private void loadManifest(ZipFile zip, Map<String, ManifestEntry> byPath, Map<String, ManifestEntry> byFingerprint) {
        ZipEntry manifestEntry = zip.getEntry(MANIFEST_ENTRY);
        if (manifestEntry == null) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry candidate = entries.nextElement();
                String normalized = normalizeZipEntryName(candidate.getName());
                if (normalized != null && normalized.endsWith("/" + MANIFEST_ENTRY)) {
                    manifestEntry = candidate;
                    break;
                }
            }
        }
        if (manifestEntry == null || manifestEntry.isDirectory() || manifestEntry.getSize() > 32L * 1024 * 1024) {
            return;
        }
        try (InputStream in = zip.getInputStream(manifestEntry)) {
            Manifest manifest = json.readValue(in, Manifest.class);
            if (manifest != null && manifest.books() != null) {
                for (ManifestEntry item : manifest.books()) {
                    if (item.archivePath() != null) byPath.put(item.archivePath(), item);
                    if (item.fingerprint() != null) byFingerprint.put(item.fingerprint(), item);
                }
            }
        } catch (Exception ignored) {
            // Invalid optional manifest falls back cleanly to per-file metadata extraction.
        }
    }

    private ExtractedBook mergeMetadata(ExtractedBook extracted, ManifestEntry manifest, String folderHint, BookFormat format) {
        if (manifest == null) {
            List<String> subjects = extracted.subjectCodes();
            if (subjects == null || subjects.isEmpty()) {
                subjects = BookPlacementPath.classifyFallback(
                        extracted.title(), extracted.tags(), extracted.description(), folderHint, format);
            }
            return new ExtractedBook(extracted.title(), extracted.subtitle(), extracted.authors(), extracted.translators(),
                    extracted.description(), extracted.language(), extracted.publisher(), extracted.publishedDate(),
                    extracted.isbn(), extracted.identifiers(), extracted.rating(), extracted.series(),
                    extracted.seriesIndex(), extracted.tags(), extracted.coverCacheKey(),
                    extracted.pageCount(), extracted.wordCount(), subjects,
                    extracted.authorBiography(), extracted.tableOfContents());
        }
        List<String> authors = manifest.authors() != null && !manifest.authors().isEmpty() ? manifest.authors() : extracted.authors();
        List<String> translators = manifest.translators() != null && !manifest.translators().isEmpty()
                ? manifest.translators() : extracted.translators();
        List<String> subjects = manifest.subjectCodes() != null && !manifest.subjectCodes().isEmpty()
                ? ThemaSubjects.extract(manifest.subjectCodes()) : extracted.subjectCodes();
        if (subjects.isEmpty()) {
            subjects = BookPlacementPath.classifyFallback(
                    firstNonBlank(manifest.title(), extracted.title()),
                    manifest.tags() != null ? manifest.tags() : extracted.tags(),
                    firstNonBlank(manifest.description(), extracted.description()),
                    folderHint, format);
        }
        return new ExtractedBook(
                firstNonBlank(manifest.title(), extracted.title()),
                firstNonBlank(manifest.subtitle(), extracted.subtitle()),
                authors, translators,
                firstNonBlank(manifest.description(), extracted.description()),
                firstNonBlank(manifest.language(), extracted.language()),
                firstNonBlank(manifest.publisher(), extracted.publisher()),
                firstNonBlank(manifest.publishedDate(), extracted.publishedDate()),
                firstNonBlank(manifest.isbn(), extracted.isbn()),
                manifest.identifiers() != null && !manifest.identifiers().isEmpty() ? manifest.identifiers() : extracted.identifiers(),
                manifest.rating() != null ? manifest.rating() : extracted.rating(),
                firstNonBlank(manifest.series(), extracted.series()),
                manifest.seriesIndex() != null ? manifest.seriesIndex() : extracted.seriesIndex(),
                manifest.tags() != null && !manifest.tags().isEmpty() ? manifest.tags() : extracted.tags(),
                extracted.coverCacheKey(),
                extracted.pageCount(),
                extracted.wordCount(),
                subjects,
                firstNonBlank(manifest.authorBiography(), extracted.authorBiography()),
                firstNonBlank(manifest.tableOfContents(), extracted.tableOfContents()));
    }

    private CatalogIngestionRepository.CoverAssetInput persistImportedCover(
            ZipFile zip, ManifestEntry manifest, ExtractedBook merged, Path rootPath, UUID bookId) throws IOException {
        int maxCoverBytes = 20 * 1024 * 1024;
        if (manifest != null && manifest.coverArchivePath() != null) {
            String safeCoverEntryPath = normalizeZipEntryName(manifest.coverArchivePath());
            ZipEntry coverEntry = safeCoverEntryPath == null ? null : zip.getEntry(safeCoverEntryPath);
            if (coverEntry != null && !coverEntry.isDirectory() && coverEntry.getSize() <= maxCoverBytes) {
                byte[] coverBytes;
                try (InputStream in = zip.getInputStream(coverEntry)) {
                    coverBytes = in.readNBytes(maxCoverBytes + 1);
                }
                if (coverBytes.length == 0 || coverBytes.length > maxCoverBytes) {
                    return null;
                }
                Path targetDir = rootPath.resolve(".humite-assets/covers/" + bookId).normalize();
                if (!targetDir.startsWith(rootPath)) {
                    return null;
                }
                Files.createDirectories(targetDir);
                String lowerPath = safeCoverEntryPath.toLowerCase(Locale.ROOT);
                String ext = lowerPath.endsWith(".png") ? "png" : lowerPath.endsWith(".webp") ? "webp" : "jpg";
                String mime = "png".equals(ext) ? "image/png" : "webp".equals(ext) ? "image/webp" : "image/jpeg";
                Path temp = targetDir.resolve("import-cover." + ext);
                Files.write(temp, coverBytes);
                String fp = fingerprints.sha256(temp);
                Path finalCover = targetDir.resolve(fp.replace("sha256:", "") + "." + ext);
                if (!Files.exists(finalCover)) {
                    Files.move(temp, finalCover);
                } else {
                    Files.deleteIfExists(temp);
                }
                return new CatalogIngestionRepository.CoverAssetInput(
                        rootPath.relativize(finalCover).toString().replace('\\', '/'),
                        fp, mime, 800, 1200, "CUSTOM");
            }
        }
        return null;
    }

    private LibraryRoot resolveWritableRoot(UUID requestedRootId) {
        if (requestedRootId != null) {
            LibraryRoot root = roots.findById(requestedRootId)
                    .orElseThrow(() -> ApiException.localizedNotFound("LIBRARY_ROOT_NOT_FOUND", "error.upload.library_root_not_found"));
            if (!root.canWrite() || root.status() == LibraryRoot.RootStatus.OFFLINE) {
                throw ApiException.localizedConflict("ROOT_READ_ONLY", "error.upload.library_root_unwritable");
            }
            return root;
        }
        return roots.findAll().stream()
                .filter(root -> root.canWrite() && root.status() != LibraryRoot.RootStatus.OFFLINE)
                .findFirst()
                .orElseThrow(() -> ApiException.localizedConflict("ROOT_READ_ONLY", "error.upload.library_root_unwritable"));
    }

    private TransferJob saveJob(UUID id, String kind, String status, String sourceName, String layout,
                                int total, int imported, int duplicates, int failed, String errorMessage,
                                List<TransferItemResult> items, UUID actorId) {
        List<TransferItemResult> boundedItems = items.size() > 200 ? List.copyOf(items.subList(0, 200)) : List.copyOf(items);
        OffsetDateTime now = OffsetDateTime.now();
        String itemsJson;
        try {
            itemsJson = json.writeValueAsString(boundedItems);
        } catch (Exception ex) {
            itemsJson = "[]";
        }
        dsl.execute("""
                insert into library_transfer_jobs(id, kind, status, requested_by, source_name, layout,
                  total_items, imported_count, duplicate_count, failed_count, error_message, items_json, created_at, completed_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)
                """, id, kind, status, actorId, sourceName, layout, total, imported, duplicates, failed, errorMessage,
                itemsJson, now, now);
        return new TransferJob(id, kind, status, sourceName, layout, total, imported, duplicates, failed, errorMessage,
                List.copyOf(boundedItems), now, now);
    }

    private List<TransferItemResult> parseItems(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            return json.readValue(raw, new TypeReference<>() {});
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private static long copyBoundedStream(InputStream in, Path target, long maxBytes) throws IOException {
        byte[] buf = new byte[64 * 1024];
        long total = 0L;
        try (OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            int read;
            while ((read = in.read(buf)) >= 0) {
                total += read;
                if (total > maxBytes) {
                    throw ApiException.localized(HttpStatus.CONTENT_TOO_LARGE, "UPLOAD_SIZE_LIMIT", "error.upload.file_too_large");
                }
                out.write(buf, 0, read);
            }
        }
        return total;
    }

    private static String normalizeZipEntryName(String raw) {
        if (raw == null || raw.isBlank() || raw.indexOf('\0') >= 0) return null;
        String portable = raw.replace('\\', '/').replaceAll("^/+", "");
        if (portable.startsWith("..") || portable.contains("/../") || portable.endsWith("/..")) return null;
        return portable;
    }

    private static boolean isIgnoredEntry(String name) {
        int slash = name.lastIndexOf('/');
        String base = slash >= 0 ? name.substring(slash + 1) : name;
        return name.startsWith("__MACOSX/")
                || name.startsWith(".humite-")
                || base.equals(".DS_Store")
                || base.startsWith("._");
    }

    private static String normalizeLayout(String layout) {
        if (layout == null || layout.isBlank()) return BookPlacementPath.LAYOUT_CATEGORY_TITLE;
        return switch (layout.strip().toUpperCase(Locale.ROOT)) {
            case BookPlacementPath.LAYOUT_CATEGORY_FORMAT_TITLE -> BookPlacementPath.LAYOUT_CATEGORY_FORMAT_TITLE;
            case BookPlacementPath.LAYOUT_AUTHOR_TITLE -> BookPlacementPath.LAYOUT_AUTHOR_TITLE;
            default -> BookPlacementPath.LAYOUT_CATEGORY_TITLE;
        };
    }

    private static String firstAuthor(List<String> authors) {
        return authors == null || authors.isEmpty() ? null : authors.getFirst();
    }

    private static String baseName(String path) {
        int slash = path.lastIndexOf('/');
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String parentFolder(String path) {
        int slash = path.indexOf('/');
        return slash > 0 ? path.substring(0, slash) : null;
    }

    private static String firstNonBlank(String a, String b) {
        return a != null && !a.isBlank() ? a : b;
    }

    private static String bounded(String value) {
        if (value == null || value.isBlank()) return "Operation failed";
        return value.substring(0, Math.min(480, value.length()));
    }

    private static void deleteRecursively(Path dir) {
        PathCleanup.deleteRecursively(dir, log);
    }

    private UUID actorId(Principal principal) {
        if (principal == null) throw ApiException.localizedForbidden("AUTH_REQUIRED", "error.security.auth_required");
        return users.findByUsername(principal.getName())
                .orElseThrow(() -> ApiException.localizedForbidden("AUTH_REQUIRED", "error.security.auth_required"))
                .id();
    }

    private Path rootPath(LibraryRoot root) {
        return Path.of(root.canonicalPath() == null ? root.configuredPath() : root.canonicalPath());
    }
}
