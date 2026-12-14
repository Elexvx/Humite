package com.elexvx.humite.filemanagement;

import com.elexvx.humite.catalog.ContentFingerprintPort;
import com.elexvx.humite.common.Digests;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.stereotype.Component;

@Component
// 流式计算文件 SHA-256 指纹，供预览、执行及入库校验使用。
// Streams file bytes into SHA-256 fingerprints for preview, execution and ingestion checks.
public class FileFingerprints implements ContentFingerprintPort {
    @Override
    public String sha256(Path path) throws IOException {
        return Digests.sha256Prefixed(path);
    }

    @Override
    public String quick(Path path) throws IOException {
        var attributes = Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes.class);
        return attributes.size() + ":" + attributes.lastModifiedTime().toMillis();
    }
}
