package com.elexvx.humite.catalog;

import static com.elexvx.humite.catalog.DiscoverRecommendationModels.ArticleCandidate;
import static com.elexvx.humite.catalog.DiscoverRecommendationModels.BookCandidate;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Repository;

@Repository
// 按请求者权限边界查询书籍与文章候选集，供自动归类与 AI 专题策划使用。
// Queries authorized book and article candidates for rule-based organization and AI curation.
public class DiscoverRecommendationRepository {
    private static final int BOOK_CANDIDATE_LIMIT = 240;
    private static final int ARTICLE_CANDIDATE_LIMIT = 120;

    private final DSLContext dsl;

    public DiscoverRecommendationRepository(DSLContext dsl) {
        this.dsl = dsl;
    }

    public List<BookCandidate> loadBooks(UUID viewerId, boolean publicOnly) {
        String coverPrefix = publicOnly ? "/api/v1/display-books/" : "/api/v1/books/";
        String joinClause = publicOnly
                ? """
                  join display_catalog_entries de on de.catalog_id = 1 and de.book_id = b.id
                  join lateral (
                    select f.format, f.status from book_files f
                     where f.book_id = b.id and f.status not in ('TRASHED', 'DELETED')
                     order by case f.status when 'AVAILABLE' then 0 else 1 end,
                              case f.format when 'EPUB' then 0 else 1 end, f.id
                     limit 1
                  ) bf on true
                  """
                : """
                  join lateral (
                    select f.format, f.status from book_files f
                     where f.book_id = b.id and f.status = 'AVAILABLE'
                     order by case f.format when 'EPUB' then 0 else 1 end, f.id
                     limit 1
                  ) bf on true
                  """;

        var records = viewerId == null
                ? dsl.fetch("""
                        select b.id, b.title, b.primary_author, b.description, b.rating, b.created_at, b.updated_at,
                               b.series_id, s.name as series_name, b.series_index,
                               bf.format, bf.status,
                               coalesce(b.subject_codes, array[]::text[]) as subject_codes,
                               coalesce(array(
                                 select t.name from book_tags bt
                                   join tags t on t.id = bt.tag_id
                                  where bt.book_id = b.id
                                  order by t.name
                               ), array[]::text[]) as tags,
                               0::double precision as progress,
                               false as is_read,
                               false as archived,
                               null::timestamptz as last_read_at
                          from books b
                          left join series s on s.id = b.series_id
                        """ + joinClause + """
                         order by b.created_at desc, b.id desc
                         limit ?
                        """, BOOK_CANDIDATE_LIMIT)
                : dsl.fetch("""
                        select b.id, b.title, b.primary_author, b.description, b.rating, b.created_at, b.updated_at,
                               b.series_id, s.name as series_name, b.series_index,
                               bf.format, bf.status,
                               coalesce(b.subject_codes, array[]::text[]) as subject_codes,
                               coalesce(array(
                                 select t.name from book_tags bt
                                   join tags t on t.id = bt.tag_id
                                  where bt.book_id = b.id
                                  order by t.name
                               ), array[]::text[]) as tags,
                               coalesce(rp.progress, 0) as progress,
                               coalesce(ubs.is_read, false) as is_read,
                               coalesce(ubs.archived, false) as archived,
                               rp.updated_at as last_read_at
                          from books b
                          left join series s on s.id = b.series_id
                        """ + joinClause + """
                          left join reading_positions rp on rp.book_id = b.id and rp.user_id = ?
                          left join user_book_states ubs on ubs.book_id = b.id and ubs.user_id = ?
                         order by b.created_at desc, b.id desc
                         limit ?
                        """, viewerId, viewerId, BOOK_CANDIDATE_LIMIT);

        return records.stream().map(record -> mapBook(record, coverPrefix)).toList();
    }

    public List<ArticleCandidate> loadArticles(UUID viewerId, boolean canManageArticles) {
        if (viewerId == null) {
            return List.of();
        }
        var records = dsl.fetch("""
                select a.id, a.title, a.author, a.tags, a.cover_asset_id, a.created_at,
                       left(a.html, 6000) as html_snippet
                  from articles a
                 where a.visibility = 'PUBLIC' or a.owner_id = ? or ?
                 order by a.created_at desc, a.id desc
                 limit ?
                """, viewerId, canManageArticles, ARTICLE_CANDIDATE_LIMIT);
        return records.stream().map(this::mapArticle).toList();
    }

    private BookCandidate mapBook(Record record, String coverPrefix) {
        UUID id = record.get("id", UUID.class);
        OffsetDateTime updatedAt = record.get("updated_at", OffsetDateTime.class);
        String formatName = record.get("format", String.class);
        String status = record.get("status", String.class);
        String[] tags = record.get("tags", String[].class);
        String[] subjects = record.get("subject_codes", String[].class);
        Number progressNumber = record.get("progress", Number.class);
        Short ratingValue = record.get("rating", Short.class);
        return new BookCandidate(
                id,
                nonNull(record.get("title", String.class), ""),
                nonNull(record.get("primary_author", String.class), ""),
                nonNull(record.get("description", String.class), ""),
                coverPrefix + id + "/cover?v=" + (updatedAt == null ? 0L : updatedAt.toInstant().toEpochMilli()),
                formatName == null ? null : BookFormat.valueOf(formatName),
                "AVAILABLE".equals(status),
                tags == null ? List.of() : Arrays.stream(tags).filter(t -> t != null && !t.isBlank()).toList(),
                subjects == null ? List.of() : Arrays.stream(subjects).filter(s -> s != null && !s.isBlank()).toList(),
                record.get("series_id", UUID.class),
                record.get("series_name", String.class),
                record.get("series_index", BigDecimal.class),
                ratingValue == null ? null : ratingValue.intValue(),
                progressNumber == null ? 0.0 : progressNumber.doubleValue(),
                Boolean.TRUE.equals(record.get("is_read", Boolean.class)),
                Boolean.TRUE.equals(record.get("archived", Boolean.class)),
                record.get("last_read_at", OffsetDateTime.class),
                record.get("created_at", OffsetDateTime.class)
        );
    }

    private ArticleCandidate mapArticle(Record record) {
        UUID id = record.get("id", UUID.class);
        UUID coverAssetId = record.get("cover_asset_id", UUID.class);
        return new ArticleCandidate(
                id,
                nonNull(record.get("title", String.class), ""),
                nonNull(record.get("author", String.class), ""),
                excerpt(record.get("html_snippet", String.class)),
                coverAssetId == null ? null : "/api/v1/articles/assets/" + coverAssetId,
                splitTags(record.get("tags", String.class)),
                record.get("created_at", OffsetDateTime.class)
        );
    }

    private static List<String> splitTags(String rawTags) {
        if (rawTags == null || rawTags.isBlank()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String part : rawTags.split("[,，;；/]+")) {
            String clean = part.strip();
            if (!clean.isEmpty() && !result.contains(clean)) {
                result.add(clean);
            }
        }
        return List.copyOf(result);
    }

    private static String excerpt(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        var doc = Jsoup.parseBodyFragment(html);
        doc.select("script,style,iframe,form,object,embed,svg,video,audio,template,noscript").remove();
        String text = doc.body().text().strip();
        if (text.length() <= 160) {
            return text;
        }
        return text.substring(0, 160) + "…";
    }

    private static String nonNull(String value, String fallback) {
        return value == null ? fallback : value;
    }
}
