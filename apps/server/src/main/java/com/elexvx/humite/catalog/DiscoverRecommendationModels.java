package com.elexvx.humite.catalog;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

// 发现页自动整理与 AI 推荐共享的领域模型与传输结构。
// Domain models and transport DTOs shared by rule-based organization and AI curation on the Discover recommendations page.
public final class DiscoverRecommendationModels {
    private DiscoverRecommendationModels() {
    }

    public enum ShelfCategory {
        PERSONAL,
        SUBJECT,
        TAG,
        SERIES,
        FRESH,
        ARTICLE,
        AI
    }

    public enum ItemKind {
        BOOK,
        ARTICLE
    }

    public record BookCandidate(
            UUID id,
            String title,
            String author,
            String description,
            String coverUrl,
            BookFormat format,
            boolean available,
            List<String> tags,
            List<String> subjectCodes,
            UUID seriesId,
            String seriesName,
            BigDecimal seriesIndex,
            Integer rating,
            double progress,
            boolean read,
            boolean archived,
            OffsetDateTime lastReadAt,
            OffsetDateTime addedAt
    ) {
    }

    public record ArticleCandidate(
            UUID id,
            String title,
            String author,
            String excerpt,
            String coverUrl,
            List<String> tags,
            OffsetDateTime createdAt
    ) {
    }

    public record RecommendationItem(
            String id,
            ItemKind kind,
            String title,
            String author,
            String description,
            String coverUrl,
            BookFormat format,
            boolean available,
            String reason,
            List<String> tags,
            List<String> subjectCodes,
            Double progress,
            Integer rating,
            OffsetDateTime addedAt
    ) {
    }

    public record RecommendationShelf(
            String id,
            String title,
            String subtitle,
            ShelfCategory category,
            String badgeLabel,
            String subjectCode,
            String sourceMode,
            int bookCount,
            int articleCount,
            List<RecommendationItem> items
    ) {
    }

    public record RecommendationFeed(
            String mode,
            OffsetDateTime generatedAt,
            boolean aiAvailable,
            int totalShelves,
            int totalBooks,
            int totalArticles,
            List<RecommendationShelf> shelves
    ) {
    }
}
