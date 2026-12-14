package com.elexvx.humite.filemanagement.infrastructure;

import com.elexvx.humite.catalog.BookFile;
import com.elexvx.humite.catalog.CatalogBookTextPort;
import com.elexvx.humite.catalog.LibraryRootLookupPort;
import com.elexvx.humite.catalog.LibraryRootView;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.filemanagement.FileFingerprints;
import com.elexvx.humite.filemanagement.FileLeaseRepository;
import com.elexvx.humite.filemanagement.PathPolicy;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Service;

// 从受管文件提取有界只读知识文本的窄接口网关。
/** Narrow gateway for bounded read-only knowledge extraction from a managed file. */
@Service
public class KnowledgeTextGateway implements CatalogBookTextPort {
    private final LibraryRootLookupPort<? extends LibraryRootView> roots;
    private final FileLeaseRepository leases;
    private final PathPolicy paths;
    private final FileFingerprints fingerprints;
    private final BookTextSampler sampler;

    public KnowledgeTextGateway(LibraryRootLookupPort<? extends LibraryRootView> roots, FileLeaseRepository leases,
                                PathPolicy paths, FileFingerprints fingerprints, BookTextSampler sampler) {
        this.roots = roots;
        this.leases = leases;
        this.paths = paths;
        this.fingerprints = fingerprints;
        this.sampler = sampler;
    }

    @Override
    public BookTextSampler.Sample sample(BookFile file) throws Exception {
        return read(file, path -> sampler.sample(path, file.format()));
    }

    /** Verifies current file identity under the same read lease without parsing document contents. */
    @Override
    public void verify(BookFile file) throws Exception {
        read(file, path -> null);
    }

    @Override
    public BookBibliographyReader.Source bibliography(BookFile file) throws Exception {
        return read(file, path -> new BookBibliographyReader().read(path, file.format()));
    }

    @FunctionalInterface
    private interface FileReader<T> {
        T read(Path path) throws Exception;
    }

    private <T> T read(BookFile file, FileReader<T> reader) throws Exception {
        var lease = leases.acquireRead(file.id(), "knowledge:" + UUID.randomUUID(), Duration.ofMinutes(5));
        try {
            var root = roots.findById(file.libraryRootId()).orElseThrow();
            var path = paths.resolveExisting(
                    Path.of(root.canonicalPath() == null ? root.configuredPath() : root.canonicalPath()),
                    file.relativePath());
            if (!fingerprints.sha256(path).equals(file.fingerprint())) {
                throw ApiException.localizedConflict("KNOWLEDGE_SOURCE_CHANGED", "error.knowledge.file_changed");
            }
            var sample = reader.read(path);
            if (!fingerprints.sha256(path).equals(file.fingerprint())) {
                throw ApiException.localizedConflict(
                        "KNOWLEDGE_SOURCE_CHANGED", "error.knowledge.file_changed_during_extraction");
            }
            return sample;
        } finally {
            leases.release(lease);
        }
    }
}
