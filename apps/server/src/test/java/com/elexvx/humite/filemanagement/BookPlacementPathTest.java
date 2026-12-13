package com.elexvx.humite.filemanagement;

import static org.assertj.core.api.Assertions.assertThat;

import com.elexvx.humite.catalog.BookFormat;
import com.elexvx.humite.common.HumiteMessages;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BookPlacementPathTest {
    private final PathPolicy pathPolicy = new PathPolicy();
    private final HumiteMessages messages = HumiteMessages.defaultInstance();

    @Test
    void buildsCategorizedFormatAndTitleAuthorRelativePaths() {
        String rel = BookPlacementPath.relativePath(
                "三体", List.of("刘慈欣"), List.of("FL"), BookFormat.MOBI, messages);
        assertThat(rel).isEqualTo("小说/MOBI/三体 - 刘慈欣.mobi");
        assertThat(BookPlacementPath.isCategorizedLayout(rel, BookFormat.MOBI)).isTrue();

        String fallback = BookPlacementPath.relativePath(
                "随记", List.of(), List.of(), BookFormat.TXT, messages);
        assertThat(fallback).isEqualTo("未分类/TXT/随记 - 未知作者.txt");
    }

    @Test
    void supportsAllExportArchiveLayoutsAndDeduplicatesZipEntries() {
        assertThat(BookPlacementPath.exportRelativePath(
                BookPlacementPath.LAYOUT_CATEGORY_TITLE, "呐喊", "鲁迅", List.of("DN"), BookFormat.EPUB, messages))
                .isEqualTo("传记与文学/呐喊 - 鲁迅.epub");

        assertThat(BookPlacementPath.exportRelativePath(
                BookPlacementPath.LAYOUT_AUTHOR_TITLE, "呐喊", "鲁迅", List.of("DN"), BookFormat.EPUB, messages))
                .isEqualTo("鲁迅/呐喊.epub");

        Set<String> used = new HashSet<>();
        assertThat(BookPlacementPath.resolveUniqueZipPath(used, "小说/三体 - 刘慈欣.epub"))
                .isEqualTo("小说/三体 - 刘慈欣.epub");
        assertThat(BookPlacementPath.resolveUniqueZipPath(used, "小说/三体 - 刘慈欣.epub"))
                .isEqualTo("小说/三体 - 刘慈欣 (2).epub");
    }

    @Test
    void resolvesUniqueDiskTargetsAndPrunesEmptyParents(@TempDir Path tempDir) throws Exception {
        Path root = tempDir.toRealPath();
        Path existing = root.resolve("小说/EPUB/呐喊 - 鲁迅.epub");
        Files.createDirectories(existing.getParent());
        Files.writeString(existing, "edition-1");

        String next = BookPlacementPath.resolveUniqueRelativePath(root, "小说/EPUB/呐喊 - 鲁迅.epub", pathPolicy);
        assertThat(next).isEqualTo("小说/EPUB/呐喊 - 鲁迅 (2).epub");

        Path internal = root.resolve(".humite-staging");
        Files.createDirectories(internal);
        Files.delete(existing);
        BookPlacementPath.pruneEmptyParents(existing, root);

        assertThat(Files.exists(existing.getParent())).isFalse();
        assertThat(Files.exists(root.resolve("小说"))).isFalse();
        assertThat(Files.isDirectory(internal)).isTrue();
    }
}
