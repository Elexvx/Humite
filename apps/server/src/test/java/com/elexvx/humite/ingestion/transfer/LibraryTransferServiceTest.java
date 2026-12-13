package com.elexvx.humite.ingestion.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elexvx.humite.audit.AuditService;
import com.elexvx.humite.catalog.BookFormat;
import com.elexvx.humite.catalog.BookMetadataRepository;
import com.elexvx.humite.catalog.BookMetadataRepository.BookMetadata;
import com.elexvx.humite.catalog.BookRepository;
import com.elexvx.humite.catalog.DisplayCatalogService;
import com.elexvx.humite.config.HumiteProperties;
import com.elexvx.humite.filemanagement.FileFingerprints;
import com.elexvx.humite.filemanagement.FileInspector;
import com.elexvx.humite.filemanagement.FileLeaseRepository;
import com.elexvx.humite.filemanagement.PathPolicy;
import com.elexvx.humite.ingestion.BookMetadataExtractor;
import com.elexvx.humite.ingestion.CatalogIngestionRepository;
import com.elexvx.humite.ingestion.LibraryRoot;
import com.elexvx.humite.ingestion.LibraryRootRepository;
import com.elexvx.humite.ingestion.LibraryScanCoordinator;
import com.elexvx.humite.users.HumiteUser;
import com.elexvx.humite.users.UserRepository;
import com.elexvx.humite.users.UserRole;
import com.elexvx.humite.users.UserStatus;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

class LibraryTransferServiceTest {
    @Test
    void exportsCategorizedZipArchiveAndImportsThirdPartyBooksDirectToCatalog(@TempDir Path rootDir) throws Exception {
        Path root = rootDir.toRealPath();
        UUID ownerId = UUID.randomUUID();
        UUID rootId = UUID.randomUUID();
        UUID existingBookId = UUID.randomUUID();
        UUID existingFileId = UUID.randomUUID();

        Path bookPath = root.resolve("小说/TXT/红楼梦 - 曹雪芹.txt");
        Files.createDirectories(bookPath.getParent());
        Files.writeString(bookPath, "满纸荒唐言", StandardCharsets.UTF_8);

        DSLContext dsl = mock(DSLContext.class);
        BookRepository books = mock(BookRepository.class);
        BookMetadataRepository metaRepo = mock(BookMetadataRepository.class);
        LibraryRootRepository roots = mock(LibraryRootRepository.class);
        CatalogIngestionRepository catalog = mock(CatalogIngestionRepository.class);
        DisplayCatalogService display = mock(DisplayCatalogService.class);
        UserRepository users = mock(UserRepository.class);
        FileLeaseRepository leases = mock(FileLeaseRepository.class);

        when(users.findByUsername("owner")).thenReturn(Optional.of(new HumiteUser(
                ownerId, "owner", "Owner", "hash", UserRole.OWNER, UserStatus.ACTIVE,
                false, OffsetDateTime.now(), null)));
        when(roots.findAll()).thenReturn(List.of(new LibraryRoot(
                rootId, "主书库", root.toString(), root.toString(),
                LibraryRoot.RootStatus.ONLINE, true, true, true, true, 10_000_000_000L, OffsetDateTime.now(), null)));
        when(roots.findById(rootId)).thenReturn(Optional.of(new LibraryRoot(
                rootId, "主书库", root.toString(), root.toString(),
                LibraryRoot.RootStatus.ONLINE, true, true, true, true, 10_000_000_000L, OffsetDateTime.now(), null)));

        Record exportRow = mock(Record.class);
        when(exportRow.get("book_id", UUID.class)).thenReturn(existingBookId);
        when(exportRow.get("file_id", UUID.class)).thenReturn(existingFileId);
        when(exportRow.get("library_root_id", UUID.class)).thenReturn(rootId);
        when(exportRow.get("relative_path", String.class)).thenReturn("小说/TXT/红楼梦 - 曹雪芹.txt");
        when(exportRow.get("format", String.class)).thenReturn("TXT");
        when(exportRow.get("fingerprint", String.class)).thenReturn("sha256:existing");
        @SuppressWarnings("unchecked")
        Result<Record> exportResult = mock(Result.class);
        when(exportResult.iterator()).thenReturn(List.of(exportRow).iterator());
        when(dsl.fetch(any(String.class), any(Object[].class))).thenReturn(exportResult);

        when(metaRepo.find(existingBookId)).thenReturn(Optional.of(new BookMetadata(
                existingBookId, "红楼梦", null, List.of("曹雪芹"), List.of(),
                "zh", null, null, null, "古典长篇小说", null, null,
                List.of("古典"), List.of("FB"), null, "/cover", Map.of(), true)));
        when(books.findCover(existingBookId)).thenReturn(Optional.empty());
        when(leases.acquireRead(any(), any(), any())).thenReturn(mock(FileLeaseRepository.Lease.class));

        TransactionTemplate tx = new TransactionTemplate(new NoopTxManager());
        LibraryTransferService service = new LibraryTransferService(
                dsl, books, metaRepo, roots, catalog, display, users,
                new FileInspector(), new FileFingerprints(), new PathPolicy(),
                new BookMetadataExtractor(), leases, mock(LibraryScanCoordinator.class),
                null, mock(AuditService.class),
                new HumiteProperties(null, null, null, null, null, null, null, null, null, null, null),
                null, null, tx);

        ByteArrayOutputStream exportedZip = new ByteArrayOutputStream();
        service.exportArchive("CATEGORY_TITLE", true, null, null, exportedZip, () -> "owner");

        boolean foundBookEntry = false;
        boolean foundManifest = false;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(exportedZip.toByteArray()))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if ("小说/红楼梦 - 曹雪芹.txt".equals(entry.getName())) foundBookEntry = true;
                if ("humite-manifest.json".equals(entry.getName())) foundManifest = true;
            }
        }
        assertThat(foundBookEntry).isTrue();
        assertThat(foundManifest).isTrue();

        // Build third-party import ZIP containing two books + path-traversal junk
        ByteArrayOutputStream importZip = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(importZip, StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry("../evil.txt"));
            zos.write("ignored".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("科幻/三体 - 刘慈欣.txt"));
            zos.write("不要回答".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("duplicate.txt"));
            zos.write("满纸荒唐言".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        String duplicateFp = new FileFingerprints().sha256(bookPath);
        when(catalog.duplicateBookId(duplicateFp)).thenReturn(existingBookId);

        var job = service.importArchive(rootId, "external-books.zip",
                new ByteArrayInputStream(importZip.toByteArray()), true, () -> "owner");

        assertThat(job.totalItems()).isEqualTo(2);
        assertThat(job.importedCount()).isEqualTo(1);
        assertThat(job.duplicateCount()).isEqualTo(1);
        assertThat(job.failedCount()).isZero();

        ArgumentCaptor<String> targetPathCaptor = ArgumentCaptor.forClass(String.class);
        verify(catalog, times(1)).createUploaded(any(), eq(ownerId), eq(rootId), targetPathCaptor.capture(),
                any(), eq(BookFormat.TXT), any(), any(), any(), any(), any(), any(), any());
        assertThat(targetPathCaptor.getValue()).isEqualTo("小说/TXT/三体 - 刘慈欣.txt");
        assertThat(Files.exists(root.resolve("小说/TXT/三体 - 刘慈欣.txt"))).isTrue();
        verify(display, times(1)).publish(any(), eq(ownerId));

        // Verify manifest-backed WebP cover with streamed (-1 header size) entry preserves image/webp MIME
        UUID coverBookId = UUID.randomUUID();
        LibraryTransferService.Manifest manifest = new LibraryTransferService.Manifest(
                1, OffsetDateTime.now(), "CATEGORY_TITLE",
                List.of(new LibraryTransferService.ManifestEntry(
                        coverBookId, "文学/朝花夕拾.txt", ".humite-export/covers/鲁迅.webp",
                        BookFormat.TXT, null, "朝花夕拾", null, List.of("鲁迅"), List.of(),
                        "zh", null, null, null, List.of(), null, null, null, null,
                        List.of("散文"), List.of("DN"), null, null, false)));
        ByteArrayOutputStream webpImportZip = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(webpImportZip, StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry("文学/朝花夕拾.txt"));
            zos.write("我家的后面有一个很大的园".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry(".humite-export/covers/鲁迅.webp"));
            zos.write(new byte[] {'R', 'I', 'F', 'F', 8, 0, 0, 0, 'W', 'E', 'B', 'P'});
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("humite-manifest.json"));
            zos.write(new ObjectMapper().writeValueAsBytes(manifest));
            zos.closeEntry();
        }

        ArgumentCaptor<CatalogIngestionRepository.CoverAssetInput> coverCaptor =
                ArgumentCaptor.forClass(CatalogIngestionRepository.CoverAssetInput.class);
        var webpJob = service.importArchive(rootId, "webp-bundle.zip",
                new ByteArrayInputStream(webpImportZip.toByteArray()), false, () -> "owner");
        assertThat(webpJob.importedCount()).isEqualTo(1);
        verify(catalog, times(2)).createUploaded(any(), eq(ownerId), eq(rootId), any(),
                any(), eq(BookFormat.TXT), any(), any(), any(), any(), any(), any(), coverCaptor.capture());
        assertThat(coverCaptor.getValue()).isNotNull();
        assertThat(coverCaptor.getValue().mimeType()).isEqualTo("image/webp");
        assertThat(coverCaptor.getValue().relativePath()).endsWith(".webp");
    }

    private static final class NoopTxManager extends AbstractPlatformTransactionManager {
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected void doBegin(Object transaction, TransactionDefinition definition) {}
        @Override protected void doCommit(DefaultTransactionStatus status) {}
        @Override protected void doRollback(DefaultTransactionStatus status) {}
    }
}
