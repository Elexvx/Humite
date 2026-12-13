package com.elexvx.humite.catalog;

import static com.elexvx.humite.catalog.DiscoverRecommendationModels.ArticleCandidate;
import static com.elexvx.humite.catalog.DiscoverRecommendationModels.BookCandidate;
import static com.elexvx.humite.catalog.DiscoverRecommendationModels.ItemKind;
import static com.elexvx.humite.catalog.DiscoverRecommendationModels.RecommendationFeed;
import static com.elexvx.humite.catalog.DiscoverRecommendationModels.RecommendationShelf;
import static com.elexvx.humite.catalog.DiscoverRecommendationModels.ShelfCategory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.elexvx.humite.ai.AiMetadataService;
import com.elexvx.humite.auth.RolePermissionService;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.common.HumiteMessages;
import com.elexvx.humite.users.HumiteUser;
import com.elexvx.humite.users.UserRepository;
import com.elexvx.humite.users.UserRole;
import com.elexvx.humite.users.UserStatus;
import java.math.BigDecimal;
import java.security.Principal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class DiscoverRecommendationServiceTest {
    private static final UUID USER_ID = UUID.fromString("00000000-0000-4000-8000-000000000010");
    private static final UUID SERIES_ID = UUID.fromString("00000000-0000-4000-8000-000000000020");
    private static final UUID BOOK_READING_ID = UUID.fromString("00000000-0000-4000-8000-000000000101");
    private static final UUID BOOK_AFFINITY_ID = UUID.fromString("00000000-0000-4000-8000-000000000102");
    private static final UUID BOOK_RATED_ID = UUID.fromString("00000000-0000-4000-8000-000000000103");
    private static final UUID ARTICLE_ID = UUID.fromString("00000000-0000-4000-8000-000000000201");

    private static HumiteUser memberUser() {
        return new HumiteUser(USER_ID, "reader", "Reader", "hash", UserRole.MEMBER,
                UserStatus.ACTIVE, false, null, null);
    }

    private static List<BookCandidate> sampleBooks() {
        OffsetDateTime now = OffsetDateTime.parse("2026-10-01T10:00:00Z");
        return List.of(
                new BookCandidate(
                        BOOK_READING_ID, "山川与灯火", "顾远", "徒步小说",
                        "/api/v1/books/" + BOOK_READING_ID + "/cover", BookFormat.EPUB, true,
                        List.of("文学", "旅行"), List.of("FBA"), SERIES_ID, "灯火集", BigDecimal.ONE,
                        5, 68.0, false, false, now, now.minusDays(2)),
                new BookCandidate(
                        BOOK_AFFINITY_ID, "夜航记", "林栖迟", "星图与潮汐",
                        "/api/v1/books/" + BOOK_AFFINITY_ID + "/cover", BookFormat.PDF, true,
                        List.of("旅行"), List.of("FB"), SERIES_ID, "灯火集", BigDecimal.valueOf(2),
                        4, 0.0, false, false, null, now.minusDays(1)),
                new BookCandidate(
                        BOOK_RATED_ID, "科学简史", "陈默", "科学普及",
                        "/api/v1/books/" + BOOK_RATED_ID + "/cover", BookFormat.EPUB, true,
                        List.of("科普"), List.of("PD"), null, null, null,
                        5, 0.0, false, false, null, now)
        );
    }

    private static List<ArticleCandidate> sampleArticles() {
        OffsetDateTime now = OffsetDateTime.parse("2026-10-02T10:00:00Z");
        return List.of(
                new ArticleCandidate(
                        ARTICLE_ID, "海边慢读笔记", "言之", "关于慢读与旅行的随笔",
                        "/api/v1/articles/assets/" + ARTICLE_ID, List.of("旅行", "随笔"), now)
        );
    }

    @Test
    void guestReceivesOnlyPublicRuleOrganizedBooksWithoutArticlesOrAi() {
        DiscoverRecommendationRepository repo = mock(DiscoverRecommendationRepository.class);
        UserRepository users = mock(UserRepository.class);
        RolePermissionService permissions = mock(RolePermissionService.class);
        AiMetadataService ai = mock(AiMetadataService.class);

        when(permissions.snapshot(null)).thenReturn(new RolePermissionService.Snapshot(
                UserRole.GUEST, 1L, Set.of("library.view", "booklists.view")));
        when(repo.loadBooks(null, true)).thenReturn(sampleBooks());

        var service = new DiscoverRecommendationService(repo, users, permissions, ai, HumiteMessages.defaultInstance());
        RecommendationFeed feed = service.recommend(null);

        assertThat(feed.mode()).isEqualTo("RULE");
        assertThat(feed.aiAvailable()).isFalse();
        assertThat(feed.totalArticles()).isZero();
        assertThat(feed.shelves()).noneMatch(shelf -> shelf.category() == ShelfCategory.PERSONAL);
        assertThat(feed.shelves()).noneMatch(shelf -> shelf.category() == ShelfCategory.ARTICLE);
        assertThat(feed.shelves()).anyMatch(shelf -> "subject-F".equals(shelf.id()));
        assertThat(feed.shelves()).anyMatch(shelf -> shelf.category() == ShelfCategory.SERIES && "灯火集".equals(shelf.title()));
        verify(repo).loadBooks(null, true);
        verifyNoInteractions(ai);
    }

    @Test
    void signedInViewerReceivesPersonalizedMixedMediaShelvesAndLookup() {
        DiscoverRecommendationRepository repo = mock(DiscoverRecommendationRepository.class);
        UserRepository users = mock(UserRepository.class);
        RolePermissionService permissions = mock(RolePermissionService.class);
        AiMetadataService ai = mock(AiMetadataService.class);
        Principal principal = () -> "reader";

        when(users.findByUsername("reader")).thenReturn(Optional.of(memberUser()));
        when(permissions.snapshot(principal)).thenReturn(new RolePermissionService.Snapshot(
                UserRole.MEMBER, 1L, Set.of("library.view", "booklists.view", "articles.collections.view", "articles.view")));
        when(ai.hasAvailableProvider(null)).thenReturn(true);
        when(repo.loadBooks(USER_ID, false)).thenReturn(sampleBooks());
        when(repo.loadArticles(USER_ID, false)).thenReturn(sampleArticles());

        var service = new DiscoverRecommendationService(repo, users, permissions, ai, HumiteMessages.defaultInstance());
        RecommendationFeed feed = service.recommend(principal);

        assertThat(feed.aiAvailable()).isTrue();
        assertThat(feed.totalBooks()).isEqualTo(3);
        assertThat(feed.totalArticles()).isEqualTo(1);
        RecommendationShelf personal = feed.shelves().stream()
                .filter(shelf -> "personal-for-you".equals(shelf.id()))
                .findFirst()
                .orElseThrow();
        assertThat(personal.items().stream().map(DiscoverRecommendationModels.RecommendationItem::id))
                .containsExactly(BOOK_READING_ID.toString(), BOOK_AFFINITY_ID.toString());

        RecommendationShelf tagShelf = feed.shelves().stream()
                .filter(shelf -> shelf.category() == ShelfCategory.TAG && shelf.badgeLabel().equals("旅行"))
                .findFirst()
                .orElseThrow();
        assertThat(tagShelf.bookCount()).isEqualTo(2);
        assertThat(tagShelf.articleCount()).isEqualTo(1);
        assertThat(tagShelf.items()).anyMatch(item -> item.kind() == ItemKind.ARTICLE && item.id().equals(ARTICLE_ID.toString()));

        assertThat(service.getShelf("subject-F", principal).subjectCode()).isEqualTo("F");
        assertThatThrownBy(() -> service.getShelf("missing-shelf", principal))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.code()).isEqualTo("RECOMMENDATION_SHELF_NOT_FOUND"));
    }

    @Test
    void aiGenerationRequiresConsentAuthAndValidatesReturnedIds() throws Exception {
        DiscoverRecommendationRepository repo = mock(DiscoverRecommendationRepository.class);
        UserRepository users = mock(UserRepository.class);
        RolePermissionService permissions = mock(RolePermissionService.class);
        AiMetadataService ai = mock(AiMetadataService.class);
        Principal principal = () -> "reader";

        when(users.findByUsername("reader")).thenReturn(Optional.of(memberUser()));
        when(permissions.snapshot(principal)).thenReturn(new RolePermissionService.Snapshot(
                UserRole.MEMBER, 1L, Set.of("library.view", "booklists.view", "articles.view")));
        when(ai.hasAvailableProvider(null)).thenReturn(true);
        when(repo.loadBooks(USER_ID, false)).thenReturn(sampleBooks());
        when(repo.loadArticles(USER_ID, false)).thenReturn(sampleArticles());

        String aiJson = """
                {
                  "shelves": [
                    {
                      "title": "灯火与远航",
                      "subtitle": "把旅途文学与慢读随笔归入同一主题书单",
                      "badgeLabel": "AI 精选",
                      "items": [
                        {"id": "%s", "kind": "BOOK", "reason": "灯火系列首卷"},
                        {"id": "%s", "kind": "ARTICLE", "reason": "同主题旅行随笔"},
                        {"id": "00000000-0000-0000-0000-999999999999", "kind": "BOOK", "reason": "幻觉书籍应被过滤"}
                      ]
                    }
                  ]
                }
                """.formatted(BOOK_READING_ID, ARTICLE_ID);
        var node = new ObjectMapper().readTree(aiJson);
        when(ai.generateStructured(anyString(), anyMap()))
                .thenReturn(new AiMetadataService.StructuredResult("zhipu", "glm", node));

        var service = new DiscoverRecommendationService(repo, users, permissions, ai, HumiteMessages.defaultInstance());

        assertThatThrownBy(() -> service.generateAi(false, principal))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.code()).isEqualTo("AI_CONSENT_REQUIRED"));

        assertThatThrownBy(() -> service.generateAi(true, null))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.code()).isEqualTo("AUTH_REQUIRED"));

        RecommendationFeed aiFeed = service.generateAi(true, principal);
        assertThat(aiFeed.mode()).isEqualTo("AI");
        RecommendationShelf aiShelf = aiFeed.shelves().getFirst();
        assertThat(aiShelf.sourceMode()).isEqualTo("AI");
        assertThat(aiShelf.category()).isEqualTo(ShelfCategory.AI);
        assertThat(aiShelf.title()).isEqualTo("灯火与远航");
        assertThat(aiShelf.items()).hasSize(2);
        assertThat(aiShelf.items().stream().map(DiscoverRecommendationModels.RecommendationItem::id))
                .containsExactly(BOOK_READING_ID.toString(), ARTICLE_ID.toString());

        assertThat(service.getShelf(aiShelf.id(), principal).title()).isEqualTo("灯火与远航");
    }
}
