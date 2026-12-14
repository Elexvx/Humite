package com.elexvx.humite.filemanagement;

import com.elexvx.humite.catalog.BookFormat;
import com.elexvx.humite.catalog.ThemaSubjects;
import com.elexvx.humite.common.HumiteMessages;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Unified categorized NAS & export path builder using "Category/Format/Title - Author.ext"
 * with deterministic Thema root classification, UTF-8 byte safety, collision disambiguation,
 * and empty-directory pruning.
 */
public final class BookPlacementPath {
    public static final String LAYOUT_CATEGORY_TITLE = "CATEGORY_TITLE";
    public static final String LAYOUT_CATEGORY_FORMAT_TITLE = "CATEGORY_FORMAT_TITLE";
    public static final String LAYOUT_AUTHOR_TITLE = "AUTHOR_TITLE";
    public static final String UNCATEGORIZED_FOLDER = "未分类";

    private static final Map<String, String> ROOT_FOLDERS = buildRootFolders();
    private static final Map<String, String> KEYWORD_SUBJECTS = buildKeywordSubjects();

    private BookPlacementPath() {}

    public static boolean isCategorizedLayout(String relativePath, BookFormat format) {
        if (relativePath == null || relativePath.isBlank() || format == null) return false;
        String[] parts = relativePath.replace('\\', '/').split("/");
        if (parts.length != 3) return false;
        String category = parts[0];
        boolean validCategory = UNCATEGORIZED_FOLDER.equals(category) || ROOT_FOLDERS.containsValue(category);
        return validCategory && format.name().equalsIgnoreCase(parts[1]);
    }

    private static Map<String, String> buildRootFolders() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("A", "艺术");
        map.put("C", "语言与语言学");
        map.put("D", "传记与文学");
        map.put("F", "小说");
        map.put("G", "参考与跨学科");
        map.put("J", "社会与社会科学");
        map.put("K", "经济与管理");
        map.put("L", "法律");
        map.put("M", "医学与护理");
        map.put("N", "历史与考古");
        map.put("P", "数学与科学");
        map.put("Q", "哲学与宗教");
        map.put("R", "地球与环境");
        map.put("S", "体育与户外");
        map.put("T", "技术与工程");
        map.put("U", "计算机与信息技术");
        map.put("V", "健康与成长");
        map.put("W", "生活与爱好");
        map.put("X", "图像小说与漫画");
        map.put("Y", "少儿与教育");
        return Map.copyOf(map);
    }

    private static Map<String, String> buildKeywordSubjects() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("小说", "FB");
        map.put("fiction", "FB");
        map.put("novel", "FB");
        map.put("科幻", "FL");
        map.put("sci-fi", "FL");
        map.put("science fiction", "FL");
        map.put("悬疑", "FH");
        map.put("推理", "FF");
        map.put("文学", "DN");
        map.put("散文", "DN");
        addHistorySubjectKeys(map);
        map.put("传记", "DN");
        map.put("biography", "DN");
        map.put("计算机", "UB");
        map.put("编程", "UM");
        map.put("软件", "UM");
        map.put("算法", "UY");
        map.put("computer", "UB");
        map.put("programming", "UM");
        map.put("技术", "TB");
        map.put("工程", "TB");
        map.put("数学", "PB");
        map.put("物理", "PH");
        map.put("科学", "PD");
        map.put("science", "PD");
        map.put("哲学", "QD");
        map.put("宗教", "QR");
        map.put("philosophy", "QD");
        map.put("经济", "KC");
        map.put("商业", "KJ");
        map.put("管理", "KJ");
        map.put("金融", "KF");
        map.put("法律", "LA");
        map.put("医学", "MB");
        map.put("艺术", "AB");
        map.put("设计", "AK");
        map.put("摄影", "AJ");
        map.put("社会", "JH");
        map.put("心理", "JM");
        map.put("健康", "VF");
        map.put("生活", "WB");
        map.put("漫画", "XB");
        map.put("少儿", "YF");
        return Map.copyOf(map);
    }

    private static void addHistorySubjectKeys(Map<String, String> map) {
        map.put("历史", "NH");
        map.put("history", "NH");
        map.put("考古", "NK");
    }

    public static String categoryFolder(List<String> subjectCodes) {
        if (subjectCodes != null) {
            for (String code : subjectCodes) {
                if (code == null || code.isBlank()) continue;
                String root = code.strip().substring(0, 1).toUpperCase(Locale.ROOT);
                String folder = ROOT_FOLDERS.get(root);
                if (folder != null) {
                    return folder;
                }
            }
        }
        return UNCATEGORIZED_FOLDER;
    }

    public static List<String> classifyFallback(String title, List<String> tags, String description,
                                              String folderHint, BookFormat format) {
        List<String> candidates = new ArrayList<>();
        String combined = String.join(" ",
                folderHint == null ? "" : folderHint,
                title == null ? "" : title,
                tags == null ? "" : String.join(" ", tags),
                description == null ? "" : description.substring(0, Math.min(300, description.length())))
                .toLowerCase(Locale.ROOT);

        if (folderHint != null) {
            for (var entry : ROOT_FOLDERS.entrySet()) {
                if (folderHint.contains(entry.getValue())) {
                    for (var kw : KEYWORD_SUBJECTS.entrySet()) {
                        if (kw.getValue().startsWith(entry.getKey())) {
                            candidates.add(kw.getValue());
                            break;
                        }
                    }
                }
            }
        }
        for (var entry : KEYWORD_SUBJECTS.entrySet()) {
            if (combined.contains(entry.getKey())) {
                candidates.add(entry.getValue());
            }
        }
        if (candidates.isEmpty() && format == BookFormat.CBZ) {
            candidates.add("XB");
        }
        return ThemaSubjects.extract(candidates);
    }

    public static String formattedStem(String title, String author, HumiteMessages messages) {
        HumiteMessages resolvedMessages = messages == null ? HumiteMessages.defaultInstance() : messages;
        String safeTitle = BookTitleFilename.segment(title);
        String resolvedAuthor = (author == null || author.isBlank())
                ? resolvedMessages.get("ingestion.book.unknown_author")
                : author;
        String safeAuthor = BookTitleFilename.segment(resolvedAuthor);
        String combined = safeTitle + " - " + safeAuthor;
        return boundUtf8(combined, 224);
    }

    public static String filename(String title, String author, BookFormat format, HumiteMessages messages) {
        return formattedStem(title, author, messages) + "." + format.extension();
    }

    public static String relativePath(String title, List<String> authors, List<String> subjectCodes,
                                      BookFormat format, HumiteMessages messages) {
        String author = authors == null || authors.isEmpty() ? null : authors.getFirst();
        return exportRelativePath(LAYOUT_CATEGORY_FORMAT_TITLE, title, author, subjectCodes, format, messages);
    }

    public static String exportRelativePath(String layout, String title, String primaryAuthor,
                                            List<String> subjectCodes, BookFormat format, HumiteMessages messages) {
        String mode = layout == null || layout.isBlank() ? LAYOUT_CATEGORY_TITLE : layout.strip().toUpperCase(Locale.ROOT);
        String stem = formattedStem(title, primaryAuthor, messages);
        String ext = "." + format.extension();
        String category = categoryFolder(subjectCodes);
        return switch (mode) {
            case LAYOUT_CATEGORY_FORMAT_TITLE -> category + "/" + format.name() + "/" + stem + ext;
            case LAYOUT_AUTHOR_TITLE -> {
                HumiteMessages resolved = messages == null ? HumiteMessages.defaultInstance() : messages;
                String authorFolder = BookTitleFilename.segment(
                        (primaryAuthor == null || primaryAuthor.isBlank())
                                ? resolved.get("ingestion.book.unknown_author")
                                : primaryAuthor);
                String titleFile = boundUtf8(BookTitleFilename.segment(title), 224) + ext;
                yield authorFolder + "/" + titleFile;
            }
            default -> category + "/" + stem + ext;
        };
    }

    public static String resolveUniqueRelativePath(Path rootPath, String desiredRelative, PathPolicy paths) throws IOException {
        String normalized = paths.normalizeRelative(desiredRelative);
        Path candidate = paths.resolveTarget(rootPath, normalized);
        if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS) && !paths.hasCaseInsensitiveConflict(candidate)) {
            return normalized;
        }
        int dot = normalized.lastIndexOf('.');
        String prefix = dot > 0 ? normalized.substring(0, dot) : normalized;
        String ext = dot > 0 ? normalized.substring(dot) : "";
        for (int index = 2; index < 10_000; index++) {
            String suffixed = paths.normalizeRelative(prefix + " (" + index + ")" + ext);
            Path alt = paths.resolveTarget(rootPath, suffixed);
            if (!Files.exists(alt, LinkOption.NOFOLLOW_LINKS) && !paths.hasCaseInsensitiveConflict(alt)) {
                return suffixed;
            }
        }
        return paths.normalizeRelative(prefix + " (" + java.util.UUID.randomUUID().toString().substring(0, 8) + ")" + ext);
    }

    public static String resolveUniqueZipPath(Set<String> usedLowerPaths, String desiredRelative) {
        String normalized = desiredRelative.replace('\\', '/');
        if (usedLowerPaths.add(normalized.toLowerCase(Locale.ROOT))) {
            return normalized;
        }
        int dot = normalized.lastIndexOf('.');
        String prefix = dot > 0 ? normalized.substring(0, dot) : normalized;
        String ext = dot > 0 ? normalized.substring(dot) : "";
        for (int index = 2; index < 100_000; index++) {
            String candidate = prefix + " (" + index + ")" + ext;
            if (usedLowerPaths.add(candidate.toLowerCase(Locale.ROOT))) {
                return candidate;
            }
        }
        String fallback = prefix + " (" + java.util.UUID.randomUUID().toString().substring(0, 8) + ")" + ext;
        usedLowerPaths.add(fallback.toLowerCase(Locale.ROOT));
        return fallback;
    }

    public static void pruneEmptyParents(Path child, Path rootPath) {
        if (child == null || rootPath == null) return;
        try {
            Path canonicalRoot = rootPath.toRealPath();
            Path current = child.getParent();
            while (current != null && !current.equals(canonicalRoot) && current.startsWith(canonicalRoot)) {
                String name = current.getFileName() == null ? "" : current.getFileName().toString();
                if (InternalPaths.DIRECTORIES.contains(name)) break;
                try (var stream = Files.list(current)) {
                    if (stream.findAny().isPresent()) break;
                }
                Files.deleteIfExists(current);
                current = current.getParent();
            }
        } catch (IOException ignored) {
            // Best-effort cleanup of empty folders must not fail primary file mutations.
        }
    }

    private static String boundUtf8(String raw, int maxBytes) {
        String value = raw == null ? "" : raw.strip();
        while (value.getBytes(StandardCharsets.UTF_8).length > maxBytes && !value.isEmpty()) {
            value = value.substring(0, value.offsetByCodePoints(value.length(), -1));
        }
        value = value.replaceAll("[. ]+$", "");
        return value.isBlank() ? BookTitleFilename.segment("") : value;
    }
}
