package com.elexvx.humite.ingestion;

import com.elexvx.humite.catalog.BookFormat;
import com.elexvx.humite.common.HumiteMessages;
import com.elexvx.humite.config.HumiteProperties;
import com.elexvx.humite.filemanagement.FileFingerprints;
import com.elexvx.humite.filemanagement.FileInspector;
import com.elexvx.humite.filemanagement.infrastructure.PrivateContentStore;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jooq.DSLContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

// 扫描读取电子书并更新目录；内部暂存、回收及资源目录不进入常规扫描；跨进程通过 PostgreSQL 会话级咨询锁协调互斥。
// Scanning reads book files and updates the catalog; internal directories are excluded and cross-process runs coordinate via PostgreSQL session advisory lock.
@Service
public class LibraryScanCoordinator {
    private static final Logger log = LoggerFactory.getLogger(LibraryScanCoordinator.class);
    private static final Set<String> INTERNAL = com.elexvx.humite.filemanagement.InternalPaths.DIRECTORIES;
    static final long SCAN_ADVISORY_LOCK_KEY = 784512903112049152L;
    private static final long ROOT_FILE_SETTLE_MILLIS = 5_000L;

    private final LibraryRootRepository roots;
    private final CatalogIngestionRepository catalog;
    private final FileFingerprints fingerprints;
    private final FileInspector inspector;
    private final BookMetadataExtractor metadataExtractor;
    private final HumiteProperties properties;
    private final PrivateContentStore content;
    private final HumiteMessages messages;
    private final DSLContext dsl;

    public LibraryScanCoordinator(LibraryRootRepository roots, CatalogIngestionRepository catalog,
                                  FileFingerprints fingerprints, FileInspector inspector,
                                  BookMetadataExtractor metadataExtractor, HumiteProperties properties, PrivateContentStore content) {
        this(roots, catalog, fingerprints, inspector, metadataExtractor, properties, content, (HumiteMessages) null, null);
    }

    @Autowired
    public LibraryScanCoordinator(LibraryRootRepository roots, CatalogIngestionRepository catalog,
                                  FileFingerprints fingerprints, FileInspector inspector,
                                  BookMetadataExtractor metadataExtractor, HumiteProperties properties,
                                  PrivateContentStore content,
                                  ObjectProvider<HumiteMessages> messagesProvider,
                                  ObjectProvider<DSLContext> dslProvider) {
        this(roots, catalog, fingerprints, inspector, metadataExtractor, properties, content,
                messagesProvider == null ? null : messagesProvider.getIfAvailable(),
                dslProvider == null ? null : dslProvider.getIfAvailable());
    }

    LibraryScanCoordinator(LibraryRootRepository roots, CatalogIngestionRepository catalog,
                           FileFingerprints fingerprints, FileInspector inspector,
                           BookMetadataExtractor metadataExtractor, HumiteProperties properties,
                           PrivateContentStore content, HumiteMessages messages) {
        this(roots, catalog, fingerprints, inspector, metadataExtractor, properties, content, messages, null);
    }

    LibraryScanCoordinator(LibraryRootRepository roots, CatalogIngestionRepository catalog,
                           FileFingerprints fingerprints, FileInspector inspector,
                           BookMetadataExtractor metadataExtractor, HumiteProperties properties,
                           PrivateContentStore content, HumiteMessages messages, DSLContext dsl) {
        this.roots = roots;
        this.catalog = catalog;
        this.fingerprints = fingerprints;
        this.inspector = inspector;
        this.metadataExtractor = metadataExtractor;
        this.properties = properties;
        this.content = content;
        this.messages = messages != null ? messages : HumiteMessages.defaultInstance();
        this.dsl = dsl;
    }

    public synchronized ScanSummary scanAll() {
        if (dsl == null) {
            return executeScanAll();
        }
        return dsl.connectionResult(connection -> {
            boolean locked = false;
            try (PreparedStatement lockStmt = connection.prepareStatement("select pg_try_advisory_lock(?)")) {
                lockStmt.setLong(1, SCAN_ADVISORY_LOCK_KEY);
                try (ResultSet rs = lockStmt.executeQuery()) {
                    locked = rs.next() && rs.getBoolean(1);
                }
            }
            if (!locked) {
                log.info("Skipping library scan because another Humite process currently holds the scan advisory lock");
                return new ScanSummary(0, 0, 0);
            }
            try {
                return executeScanAll();
            } finally {
                try (PreparedStatement unlockStmt = connection.prepareStatement("select pg_advisory_unlock(?)")) {
                    unlockStmt.setLong(1, SCAN_ADVISORY_LOCK_KEY);
                    unlockStmt.execute();
                } catch (Exception unlockError) {
                    log.warn("Failed to release PostgreSQL scan advisory lock cleanly: {}", unlockError.getMessage());
                }
            }
        });
    }

    private ScanSummary executeScanAll() {
        AtomicInteger seen = new AtomicInteger();
        AtomicInteger changed = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        for (LibraryRoot root : roots.findAll()) {
            if (!root.canRead() || root.status() == LibraryRoot.RootStatus.OFFLINE) continue;
            ScanSummary result = scan(root);
            seen.addAndGet(result.seen());
            changed.addAndGet(result.changed());
            failed.addAndGet(result.failed());
        }
        return new ScanSummary(seen.get(), changed.get(), failed.get());
    }

    private ScanSummary scan(LibraryRoot root) {
        UUID scanId = UUID.randomUUID();
        AtomicInteger seen = new AtomicInteger();
        AtomicInteger changed = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        Path rootPath = Path.of(root.canonicalPath() == null ? root.configuredPath() : root.canonicalPath());
        try {
            if (content.overlaps(rootPath.toRealPath())) {
                log.warn("Refusing book scan of overlapping content storage root {}", root.name());
                return new ScanSummary(0, 0, 1);
            }
            var knownFingerprints = catalog.quickFingerprints(root.id());
            var unchangedPaths = new ArrayList<String>();
            int batchSize = Math.max(1, properties.scan().batchSize());
            Files.walkFileTree(rootPath, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                    return !directory.equals(rootPath) && isInternal(rootPath.relativize(directory))
                            ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path path, BasicFileAttributes attributes) {
                    if (!attributes.isRegularFile() || !isBook(path) || isInternal(rootPath.relativize(path))) {
                        return FileVisitResult.CONTINUE;
                    }
                    seen.incrementAndGet();
                    try {
                        String relative = Normalizer.normalize(rootPath.relativize(path).toString(), Normalizer.Form.NFC)
                                .replace('\\', '/');
                        String normalized = relative.toLowerCase(Locale.ROOT);
                        String quick = attributes.size() + ":" + attributes.lastModifiedTime().toMillis();
                        if (quick.equals(knownFingerprints.get(normalized))) {
                            unchangedPaths.add(normalized);
                            if (unchangedPaths.size() >= batchSize) {
                                var batch = new ArrayList<>(unchangedPaths);
                                unchangedPaths.clear();
                                catalog.touchBatch(root.id(), batch, scanId);
                            }
                            return FileVisitResult.CONTINUE;
                        }
                        var formatOpt = BookFormat.fromFilename(relative);
                        if (formatOpt.isEmpty()) {
                            return FileVisitResult.CONTINUE;
                        }
                        if (!relative.contains("/") && isRecentlyModified(attributes)) {
                            log.debug("Deferring root-level book {} until active file write settles", relative);
                            return FileVisitResult.CONTINUE;
                        }
                        BookFormat format = formatOpt.get();
                        String fingerprint = fingerprints.sha256(path);
                        var inspection = inspector.inspect(path, format);
                        if (!inspection.parseable()) {
                            throw new IllegalArgumentException(messages.get("error.inspector.unparseable"));
                        }
                        var metadata = metadataExtractor.extract(path, format, rootPath, fingerprint);
                        if (metadata.subjectCodes().isEmpty()) {
                            String folderHint = relative.contains("/") ? relative.substring(0, relative.indexOf('/')) : null;
                            var classified = com.elexvx.humite.filemanagement.BookPlacementPath.classifyFallback(
                                    metadata.title(), metadata.tags(), metadata.description(), folderHint, format);
                            if (!classified.isEmpty()) {
                                metadata = new ExtractedBook(metadata.title(), metadata.subtitle(), metadata.authors(),
                                        metadata.translators(), metadata.description(), metadata.language(),
                                        metadata.publisher(), metadata.publishedDate(), metadata.isbn(),
                                        metadata.identifiers(), metadata.rating(), metadata.series(),
                                        metadata.seriesIndex(), metadata.tags(), metadata.coverCacheKey(),
                                        metadata.pageCount(), metadata.wordCount(), classified,
                                        metadata.authorBiography(), metadata.tableOfContents());
                            }
                        }
                        Path activePath = path;
                        String activeRelative = relative;
                        String activeNormalized = normalized;
                        BasicFileAttributes activeAttributes = attributes;
                        String activeQuick = quick;
                        if (root.canWrite() && !relative.contains("/")) {
                            String desiredRelative = com.elexvx.humite.filemanagement.BookPlacementPath.relativePath(
                                    metadata.title(), metadata.authors(), metadata.subjectCodes(), format, messages);
                            Path desiredTarget = rootPath.resolve(desiredRelative).normalize();
                            if (desiredTarget.startsWith(rootPath) && !Files.exists(desiredTarget)) {
                                Files.createDirectories(desiredTarget.getParent());
                                Files.move(path, desiredTarget);
                                activePath = desiredTarget;
                                activeRelative = Normalizer.normalize(rootPath.relativize(activePath).toString(), Normalizer.Form.NFC)
                                        .replace('\\', '/');
                                activeNormalized = activeRelative.toLowerCase(Locale.ROOT);
                                activeAttributes = Files.readAttributes(activePath, BasicFileAttributes.class);
                                activeQuick = activeAttributes.size() + ":" + activeAttributes.lastModifiedTime().toMillis();
                            }
                        }
                        var result = catalog.upsert(root.id(), activeRelative, activeNormalized, format,
                                activeAttributes, activeQuick, fingerprint, inspection, metadata, scanId);
                        if (!result.imported()) {
                            log.info("Duplicate book content at {} matches catalog book {}", activePath, result.duplicateBookId());
                            return FileVisitResult.CONTINUE;
                        }
                        changed.incrementAndGet();
                        if (changed.get() % batchSize == 0) log.info("Scanned {} changed files in root {}", changed.get(), root.name());
                    } catch (Exception exception) {
                        failed.incrementAndGet();
                        log.warn("Skipping unreadable book {}: {}", path, exception.getMessage());
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path path, IOException exception) {
                    failed.incrementAndGet();
                    log.warn("Unable to visit {} during library scan: {}", path, exception.getMessage());
                    return FileVisitResult.CONTINUE;
                }
            });
            if (!unchangedPaths.isEmpty()) catalog.touchBatch(root.id(), unchangedPaths, scanId);
            if (failed.get() == 0) catalog.markMissing(root.id(), scanId);
            roots.recordScan(root.id());
        } catch (Exception exception) {
            log.error("Library scan failed for {}", root.name(), exception);
            failed.incrementAndGet();
        }
        return new ScanSummary(seen.get(), changed.get(), failed.get());
    }

    private static boolean isRecentlyModified(BasicFileAttributes attributes) {
        long ageMillis = Duration.between(attributes.lastModifiedTime().toInstant(), Instant.now()).toMillis();
        return ageMillis >= 0 && ageMillis < ROOT_FILE_SETTLE_MILLIS;
    }

    private boolean isBook(Path path) {
        return BookFormat.fromFilename(path.getFileName().toString()).isPresent();
    }

    private boolean isInternal(Path relative) {
        return relative.getNameCount() > 0 && INTERNAL.contains(relative.getName(0).toString());
    }

    public record ScanSummary(int seen, int changed, int failed) {}
}
