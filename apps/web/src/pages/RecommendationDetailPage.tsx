import { useMemo, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link, useLocation, useParams, useSearchParams } from "react-router-dom";
import { api } from "../api/client";
import { useAuth } from "../auth/AuthContext";
import { usePermissions } from "../auth/permissions";
import { AddToBooklistDialog } from "../components/AddToBooklistDialog";
import { BookCatalogEmptyState } from "../components/BookCatalogEmptyState";
import { BookGridSkeleton } from "../components/BookGridSkeleton";
import {
  formatRecommendationShelfMeta,
  RecommendationItemCard,
  resolveRecommendationShelfTitle,
} from "../components/DiscoverRecommendations";
import { PageBackAction, PageContainer, PageTitle } from "../components/PageHeader";
import { articleGridSx, bookGridSx } from "../components/bookGrid";
import type { AppLocale, BrowseBook, RecommendationShelf } from "../domain/types";
import { useI18n } from "../i18n/I18nContext";
import { tokens } from "../theme/tokens";
import { Input } from "@/ui/antd";
import { Chip } from "@/ui/feedback";
import { SearchRounded } from "@/ui/icons";
import { Breadcrumbs, Link as UiLink, Snackbar, Stack, Typography, Box } from "@/ui/primitives";
import { RequestErrorPage } from "./HttpErrorPage";

type ItemTypeFilter = "ALL" | "BOOK" | "ARTICLE";

interface RecommendationRouteState {
  returnTo?: string;
  shelf?: RecommendationShelf;
  locale?: AppLocale;
}

function safeReturnTo(value: string | null | undefined): string {
  if (value === "/discover" || value?.startsWith("/discover?")) return value;
  return "/discover";
}

export function RecommendationDetailPage() {
  const { t, locale } = useI18n();
  const { shelfId = "" } = useParams();
  const { user, ready } = useAuth();
  const { can } = usePermissions();
  const location = useLocation();
  const [params] = useSearchParams();
  const routeState = (location.state as RecommendationRouteState | null) ?? null;
  const returnTo = safeReturnTo(routeState?.returnTo ?? params.get("from"));
  const [query, setQuery] = useState("");
  const [kindFilter, setKindFilter] = useState<ItemTypeFilter>("ALL");
  const [addBook, setAddBook] = useState<BrowseBook | null>(null);
  const [notice, setNotice] = useState("");

  const audienceKey = user?.id ?? "anonymous";
  const initialShelf =
    routeState?.shelf && routeState.shelf.id === shelfId && routeState.locale === locale
      ? routeState.shelf
      : undefined;

  const shelfQuery = useQuery({
    queryKey: ["discover-recommendation-shelf", shelfId, audienceKey, locale],
    queryFn: ({ signal }) => api.getDiscoverRecommendationShelf(shelfId, signal),
    enabled: ready && Boolean(shelfId),
    placeholderData: initialShelf,
  });

  const shelf = shelfQuery.data;
  const normalizedQuery = query.trim().toLowerCase();

  const filteredItems = useMemo(() => {
    const items = shelf?.items ?? [];
    return items.filter((item) => {
      if (kindFilter !== "ALL" && item.kind !== kindFilter) return false;
      if (!normalizedQuery) return true;
      return `${item.title} ${item.author} ${item.reason} ${item.tags.join(" ")}`.toLowerCase().includes(normalizedQuery);
    });
  }, [kindFilter, normalizedQuery, shelf?.items]);

  if (shelfQuery.isPending && !shelf) {
    return (
      <PageContainer>
        <PageBackAction to={returnTo}>{t("catalog.discover.recommendations.detail.back")}</PageBackAction>
        <BookGridSkeleton label={t("catalog.discover.recommendations.loadingAriaLabel")} />
      </PageContainer>
    );
  }

  if (shelfQuery.isError && !shelf) {
    return (
      <RequestErrorPage
        error={shelfQuery.error}
        retrying={shelfQuery.isFetching}
        onRetry={() => void shelfQuery.refetch()}
        back={<PageBackAction to={returnTo}>{t("catalog.discover.recommendations.detail.back")}</PageBackAction>}
      />
    );
  }

  if (!shelf) return null;

  const title = resolveRecommendationShelfTitle(shelf, locale);
  const canAddToBooklist = Boolean(user && can("booklists.edit"));
  const showTypeFilters = shelf.bookCount > 0 && shelf.articleCount > 0;
  const gridSx = shelf.bookCount === 0 && shelf.articleCount > 0 ? articleGridSx : bookGridSx;

  return (
    <PageContainer>
      <Stack direction="row" sx={{ alignItems: "center", gap: "12px", mb: `${tokens.spacing[5]}px`, minWidth: 0, flexWrap: "wrap" }}>
        <PageBackAction inline to={returnTo}>{t("catalog.discover.recommendations.detail.back")}</PageBackAction>
        <Breadcrumbs sx={{ mb: 0, minWidth: 0 }}>
          <UiLink component={Link} to={returnTo} underline="hover" color="inherit">
            {t("catalog.discover.recommendations.detail.breadcrumbRoot")}
          </UiLink>
          <Typography color="text.primary">{title}</Typography>
        </Breadcrumbs>
      </Stack>

      <Stack
        sx={{
          gap: `${tokens.spacing[3]}px`,
          p: { xs: `${tokens.spacing[4]}px`, md: `${tokens.spacing[6]}px` },
          mb: `${tokens.spacing[8]}px`,
          borderRadius: `${tokens.radius.xl}px`,
          bgcolor: "background.paper",
          border: 1,
          borderColor: "divider",
        }}
      >
        <Stack direction="row" sx={{ alignItems: "center", gap: `${tokens.spacing[2]}px`, flexWrap: "wrap" }}>
          <Chip
            size="small"
            variant={shelf.sourceMode === "AI" ? "filled" : "outlined"}
            color={shelf.sourceMode === "AI" ? "primary" : "default"}
            label={shelf.badgeLabel}
          />
          <Typography variant="caption" color="text.secondary">{formatRecommendationShelfMeta(shelf, t)}</Typography>
        </Stack>
        <PageTitle>{title}</PageTitle>
        <Typography color="text.secondary" sx={{ maxWidth: 720 }}>{shelf.subtitle}</Typography>
      </Stack>

      <Stack
        direction={{ xs: "column", sm: "row" }}
        sx={{
          justifyContent: "space-between",
          alignItems: { xs: "stretch", sm: "center" },
          gap: `${tokens.spacing[3]}px`,
          mb: `${tokens.spacing[6]}px`,
        }}
      >
        {showTypeFilters ? (
          <Stack direction="row" sx={{ gap: `${tokens.spacing[2]}px`, flexWrap: "wrap" }}>
            <Chip
              clickable
              aria-pressed={kindFilter === "ALL"}
              color={kindFilter === "ALL" ? "primary" : "default"}
              variant={kindFilter === "ALL" ? "filled" : "outlined"}
              label={t("catalog.discover.recommendations.detail.filterAll", { count: shelf.items.length })}
              onClick={() => setKindFilter("ALL")}
            />
            <Chip
              clickable
              aria-pressed={kindFilter === "BOOK"}
              color={kindFilter === "BOOK" ? "primary" : "default"}
              variant={kindFilter === "BOOK" ? "filled" : "outlined"}
              label={t("catalog.discover.recommendations.detail.filterBooks", { count: shelf.bookCount })}
              onClick={() => setKindFilter("BOOK")}
            />
            <Chip
              clickable
              aria-pressed={kindFilter === "ARTICLE"}
              color={kindFilter === "ARTICLE" ? "primary" : "default"}
              variant={kindFilter === "ARTICLE" ? "filled" : "outlined"}
              label={t("catalog.discover.recommendations.detail.filterArticles", { count: shelf.articleCount })}
              onClick={() => setKindFilter("ARTICLE")}
            />
          </Stack>
        ) : <Box />}

        <Box sx={{ width: { xs: "100%", sm: 320 } }}>
          <Input
            allowClear
            prefix={<SearchRounded />}
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder={t("catalog.discover.recommendations.detail.searchPlaceholder")}
            aria-label={t("catalog.discover.recommendations.detail.searchPlaceholder")}
          />
        </Box>
      </Stack>

      {filteredItems.length ? (
        <Box sx={gridSx}>
          {filteredItems.map((item) => (
            <RecommendationItemCard
              key={`${item.kind}:${item.id}`}
              item={item}
              onAddToBooklist={canAddToBooklist ? setAddBook : undefined}
            />
          ))}
        </Box>
      ) : (
        <BookCatalogEmptyState title={t("catalog.discover.recommendations.detail.emptyFilter")} />
      )}

      {addBook ? (
        <AddToBooklistDialog
          open
          bookId={addBook.id}
          bookTitle={addBook.title}
          onClose={() => setAddBook(null)}
          onCompleted={setNotice}
        />
      ) : null}

      <Snackbar open={Boolean(notice)} autoHideDuration={4200} onClose={() => setNotice("")} message={notice} />
    </PageContainer>
  );
}
