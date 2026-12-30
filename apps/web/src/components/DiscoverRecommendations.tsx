import { useMemo, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { usePermissions } from "../auth/permissions";
import { themaLabel } from "../domain/thema";
import type {
  AppLocale,
  BrowseBook,
  RecommendationFeed,
  RecommendationItem,
  RecommendationShelf,
  RecommendationShelfCategory,
} from "../domain/types";
import { useI18n } from "../i18n/I18nContext";
import { tokens } from "../theme/tokens";
import { Button } from "@/ui/buttons";
import { Alert, Chip, CircularProgress } from "@/ui/feedback";
import { ArrowForwardRounded } from "@/ui/icons";
import { Box, Stack, Typography } from "@/ui/primitives";
import { BookCardPresentation } from "./BookCardPresentation";
import { BookCatalogEmptyState } from "./BookCatalogEmptyState";
import { CatalogSection, DISCOVER_SECTION_STACK_SX } from "./CatalogSection";
import { articleGridSx, bookGridSx } from "./bookGrid";

const INLINE_ITEMS_LIMIT = 6;
const CATEGORY_FILTER_ORDER: readonly RecommendationShelfCategory[] = [
  "AI",
  "PERSONAL",
  "SUBJECT",
  "TAG",
  "SERIES",
  "FRESH",
  "ARTICLE",
];

export function resolveRecommendationShelfTitle(shelf: RecommendationShelf, locale: AppLocale): string {
  if (shelf.subjectCode) {
    return themaLabel(shelf.subjectCode, locale);
  }
  return shelf.title;
}

export function formatRecommendationShelfMeta(
  shelf: RecommendationShelf,
  t: (
    key:
      | "catalog.discover.recommendations.shelfMeta"
      | "catalog.discover.recommendations.shelfMetaBooksOnlyOne"
      | "catalog.discover.recommendations.shelfMetaBooksOnly"
      | "catalog.discover.recommendations.shelfMetaArticlesOnlyOne"
      | "catalog.discover.recommendations.shelfMetaArticlesOnly",
    params?: Record<string, string | number>,
  ) => string,
): string {
  if (shelf.bookCount > 0 && shelf.articleCount > 0) {
    return t("catalog.discover.recommendations.shelfMeta", {
      books: shelf.bookCount,
      articles: shelf.articleCount,
    });
  }
  if (shelf.bookCount > 0) {
    return t(
      shelf.bookCount === 1
        ? "catalog.discover.recommendations.shelfMetaBooksOnlyOne"
        : "catalog.discover.recommendations.shelfMetaBooksOnly",
      { books: shelf.bookCount },
    );
  }
  return t(
    shelf.articleCount === 1
      ? "catalog.discover.recommendations.shelfMetaArticlesOnlyOne"
      : "catalog.discover.recommendations.shelfMetaArticlesOnly",
    { articles: shelf.articleCount },
  );
}

function toBrowseBook(item: RecommendationItem): BrowseBook {
  return {
    id: item.id,
    title: item.title,
    author: item.author,
    description: item.description,
    format: item.format ?? undefined,
    coverUrl: item.coverUrl ?? "",
    available: item.available,
    addedAt: item.addedAt,
  };
}

export function RecommendationItemCard({
  item,
  onAddToBooklist,
}: {
  item: RecommendationItem;
  onAddToBooklist?: (book: BrowseBook) => void;
}) {
  const { t } = useI18n();
  const { can } = usePermissions();
  const navigate = useNavigate();

  if (item.kind === "ARTICLE") {
    return (
      <BookCardPresentation
        variant="article"
        book={{
          id: item.id,
          title: item.title,
          author: item.author,
          coverUrl: item.coverUrl ?? undefined,
          available: true,
        }}
        href={`/articles/${encodeURIComponent(item.id)}`}
        description={item.description}
        status={item.reason}
      />
    );
  }

  const browseBook = toBrowseBook(item);
  const canRead = can("reader.read");
  const canDetails = can("library.details.view");
  const href = canRead ? `/reader/${encodeURIComponent(item.id)}` : `/library/books/${encodeURIComponent(item.id)}`;
  const actions = [
    ...(canDetails
      ? [{ label: t("catalog.discover.recommendations.detail.openBookDetails"), onClick: () => navigate(`/library/books/${encodeURIComponent(item.id)}`) }]
      : []),
    ...(onAddToBooklist ? [{ label: t("catalog.card.addToBooklist"), onClick: () => onAddToBooklist(browseBook) }] : []),
  ];

  return (
    <BookCardPresentation
      variant="book"
      book={browseBook}
      href={href}
      status={item.reason}
      showReadAction={canRead}
      actions={actions}
    />
  );
}

export function DiscoverRecommendationsTab({
  feed,
  loading,
  error,
  onRetry,
  returnTo,
  onAddToBooklist,
}: {
  feed?: RecommendationFeed;
  loading: boolean;
  error: boolean;
  onRetry: () => void;
  returnTo: string;
  onAddToBooklist?: (book: BrowseBook) => void;
}) {
  const { t, locale } = useI18n();
  const [selectedCategory, setSelectedCategory] = useState<"ALL" | RecommendationShelfCategory>("ALL");
  const [expandedShelfIds, setExpandedShelfIds] = useState<Set<string>>(() => new Set());

  const shelves = feed?.shelves ?? [];
  const availableCategories = useMemo(() => {
    const present = new Set(shelves.map((shelf) => shelf.category));
    return CATEGORY_FILTER_ORDER.filter((category) => present.has(category));
  }, [shelves]);

  const activeFilter: "ALL" | RecommendationShelfCategory =
    selectedCategory !== "ALL" && availableCategories.includes(selectedCategory) ? selectedCategory : "ALL";

  const visibleShelves = useMemo(
    () => (activeFilter === "ALL" ? shelves : shelves.filter((shelf) => shelf.category === activeFilter)),
    [activeFilter, shelves],
  );

  const toggleExpand = (shelfId: string) => {
    setExpandedShelfIds((previous) => {
      const next = new Set(previous);
      if (next.has(shelfId)) next.delete(shelfId);
      else next.add(shelfId);
      return next;
    });
  };

  if (loading) {
    return (
      <Stack role="status" aria-label={t("catalog.discover.recommendations.loadingAriaLabel")} sx={{ alignItems: "center", py: `${tokens.spacing[12]}px` }}>
        <CircularProgress />
        <Typography color="text.secondary" sx={{ mt: 2 }}>{t("catalog.discover.recommendations.loadingText")}</Typography>
      </Stack>
    );
  }

  if (error && !feed) {
    return (
      <Alert severity="error" action={<Button color="inherit" onClick={onRetry}>{t("common.retry")}</Button>}>
        {t("catalog.discover.recommendations.loadError")}
      </Alert>
    );
  }

  return (
    <Stack sx={{ gap: { xs: "20px", md: `${tokens.spacing[8]}px` } }}>
      {availableCategories.length > 1 ? (
        <Stack direction="row" role="group" aria-label={t("catalog.discover.recommendations.previewTitle")} sx={{ gap: `${tokens.spacing[2]}px`, flexWrap: "wrap" }}>
          <Chip
            clickable
            aria-pressed={activeFilter === "ALL"}
            color={activeFilter === "ALL" ? "primary" : "default"}
            variant={activeFilter === "ALL" ? "filled" : "outlined"}
            label={t("catalog.discover.recommendations.filters.all")}
            onClick={() => setSelectedCategory("ALL")}
          />
          {availableCategories.map((category) => (
            <Chip
              key={category}
              clickable
              aria-pressed={activeFilter === category}
              color={activeFilter === category ? "primary" : "default"}
              variant={activeFilter === category ? "filled" : "outlined"}
              label={t(`catalog.discover.recommendations.filters.${category}`)}
              onClick={() => setSelectedCategory(category)}
            />
          ))}
        </Stack>
      ) : null}

      {visibleShelves.length === 0 ? (
        <BookCatalogEmptyState
          title={shelves.length === 0
            ? t("catalog.discover.recommendations.empty")
            : t("catalog.discover.recommendations.emptyFiltered")}
        />
      ) : (
        <Stack sx={DISCOVER_SECTION_STACK_SX}>
          {visibleShelves.map((shelf) => {
            const title = resolveRecommendationShelfTitle(shelf, locale);
            const expanded = expandedShelfIds.has(shelf.id);
            const shownItems = expanded ? shelf.items : shelf.items.slice(0, INLINE_ITEMS_LIMIT);
            const from = new URLSearchParams({ from: returnTo });
            const detailUrl = `/discover/recommendations/${encodeURIComponent(shelf.id)}?${from.toString()}`;
            const gridSx = shelf.bookCount === 0 && shelf.articleCount > 0 ? articleGridSx : bookGridSx;

            return (
              <Box key={shelf.id} component="section" aria-label={title} sx={{ minWidth: 0 }}>
                <CatalogSection
                  title={title}
                  summary={(
                    <Stack direction="row" sx={{ alignItems: "center", gap: `${tokens.spacing[2]}px`, flexWrap: "wrap" }}>
                      <Chip
                        size="small"
                        variant={shelf.sourceMode === "AI" ? "filled" : "outlined"}
                        color={shelf.sourceMode === "AI" ? "primary" : "default"}
                        label={shelf.badgeLabel}
                      />
                      <Typography variant="body2" color="text.secondary">{shelf.subtitle}</Typography>
                      <Typography variant="caption" color="text.secondary">· {formatRecommendationShelfMeta(shelf, t)}</Typography>
                    </Stack>
                  )}
                  tools={(
                    <Stack direction="row" sx={{ gap: `${tokens.spacing[2]}px`, alignItems: "center", flexWrap: "nowrap" }}>
                      {shelf.items.length > INLINE_ITEMS_LIMIT ? (
                        <Button variant="text" onClick={() => toggleExpand(shelf.id)}>
                          {expanded
                            ? t("catalog.discover.recommendations.collapse")
                            : t("catalog.discover.recommendations.expandMore", { count: shelf.items.length })}
                        </Button>
                      ) : null}
                      <Button
                        component={Link}
                        to={detailUrl}
                        state={{ returnTo, shelf, locale }}
                        variant="outlined"
                        endIcon={<ArrowForwardRounded />}
                      >
                        {t("catalog.discover.recommendations.openShelf")}
                      </Button>
                    </Stack>
                  )}
                >
                  <Box sx={gridSx}>
                    {shownItems.map((item) => (
                      <RecommendationItemCard
                        key={`${item.kind}:${item.id}`}
                        item={item}
                        onAddToBooklist={onAddToBooklist}
                      />
                    ))}
                  </Box>
                </CatalogSection>
              </Box>
            );
          })}
        </Stack>
      )}
    </Stack>
  );
}
