import { Alert, CircularProgress } from "@/ui/feedback";
import { Button } from "@/ui/buttons";
import { NavigateBeforeRounded, NavigateNextRounded } from "@/ui/icons";
import { Box, Stack, Typography } from "@/ui/primitives";
import { useQuery } from "@tanstack/react-query";
import { useEffect, useMemo, useRef, useState } from "react";
import { api } from "../../api/client";
import type { Annotation, BookFormat } from "../../domain/types";
import { bindAnnotationNoteActivation } from "./annotation-activation";
import { renderAnnotatedText } from "./renderAnnotatedText";
import type { TocItem } from "./types";
import { useI18n } from "../../i18n/I18nContext";
import { tokens } from "../../theme/tokens";

interface DocumentTextReaderProps {
  bookId: string;
  bookTitle: string;
  format: BookFormat;
  guest: boolean;
  annotations?: Annotation[];
  onAnnotationActivate?: (id: string, rect?: DOMRect) => void;
  theme: { background: string; foreground: string; muted: string };
  fontSize: number;
  fontFamily: string;
  target?: string;
  targetRevision?: number;
  onNavigation?: (toc: TocItem[]) => void;
  onPosition?: (locator: string, progress: number) => void;
  onSelect?: () => void;
}

export function DocumentTextReader({
  bookId,
  bookTitle,
  format,
  guest,
  annotations = [],
  onAnnotationActivate,
  theme,
  fontSize,
  fontFamily,
  target,
  targetRevision,
  onNavigation,
  onPosition,
  onSelect,
}: DocumentTextReaderProps) {
  const { t } = useI18n();
  const [sectionIndex, setSectionIndex] = useState(0);
  const [comicPageIndex, setComicPageIndex] = useState(0);
  const contentRef = useRef<HTMLDivElement | null>(null);

  const sectionLocator = `text:section=${sectionIndex + 1}`;
  const visibleAnnotations = useMemo(
    () =>
      annotations.filter(
        (item) =>
          item.type !== "BOOKMARK" &&
          (!item.locator || !item.locator.startsWith("text:section=") || item.locator === sectionLocator),
      ),
    [annotations, sectionLocator],
  );

  useEffect(() => {
    const container = contentRef.current;
    if (!container || !onAnnotationActivate) return;
    return bindAnnotationNoteActivation(
      container,
      (id) => visibleAnnotations.find((item) => item.id === id),
      onAnnotationActivate,
    );
  }, [onAnnotationActivate, visibleAnnotations]);

  const query = useQuery({
    queryKey: ["book-readable-content", bookId, guest],
    queryFn: () => api.getReadableBookContent(bookId, guest),
  });

  const data = query.data;
  const totalSections = data?.chapters.length ?? 0;
  const totalComicPages = data?.pageCount ?? 0;

  useEffect(() => {
    if (!target) return;
    const textMatch = target.match(/^text:section=(\d+)/);
    if (textMatch && totalSections > 0) {
      const idx = Math.max(0, Math.min(totalSections - 1, Number(textMatch[1]) - 1));
      setSectionIndex(idx);
    }
    const comicMatch = target.match(/^cbz:page=(\d+)/);
    if (comicMatch && totalComicPages > 0) {
      const idx = Math.max(0, Math.min(totalComicPages - 1, Number(comicMatch[1]) - 1));
      setComicPageIndex(idx);
    }
  }, [target, targetRevision, totalSections, totalComicPages]);

  useEffect(() => {
    if (!data) return;
    if (format === "CBZ" && totalComicPages > 0) {
      const locator = `cbz:page=${comicPageIndex + 1}`;
      const progress = (comicPageIndex + 1) / totalComicPages;
      onNavigation?.([]);
      onPosition?.(locator, progress);
    } else if (totalSections > 0) {
      const toc: TocItem[] = data.chapters.map((chapter, index) => ({
        label: t("reader.documentText.sectionTitle", { title: chapter.title }),
        href: `text:section=${index + 1}`,
        depth: 0,
      }));
      const locator = `text:section=${sectionIndex + 1}`;
      const progress = (sectionIndex + 1) / totalSections;
      onNavigation?.(toc);
      onPosition?.(locator, progress);
    }
  }, [comicPageIndex, data, format, onNavigation, onPosition, sectionIndex, t, totalComicPages, totalSections]);

  if (query.isPending) {
    return (
      <Stack sx={{ height: "100%", alignItems: "center", justifyContent: "center" }}>
        <CircularProgress />
      </Stack>
    );
  }

  const downloadHref = guest ? `/api/v1/display-books/${bookId}/download` : `/api/v1/books/${bookId}/download`;

  if (query.isError || !data || !data.readable) {
    const message = data?.drmProtected
      ? t("reader.documentText.drmProtectedNotice", { format })
      : t("reader.documentText.downloadFallbackNotice", { format });
    return (
      <Stack spacing={2} sx={{ height: "100%", alignItems: "center", justifyContent: "center", px: 3, textAlign: "center" }}>
        <Alert severity="info" sx={{ maxWidth: 520 }}>{message}</Alert>
        <Button variant="contained" component="a" href={downloadHref} download>
          {t("reader.documentText.downloadOriginal")}
        </Button>
      </Stack>
    );
  }

  if (format === "CBZ") {
    const pageUrl = api.comicBookPageUrl(bookId, comicPageIndex, guest);
    return (
      <Stack sx={{ height: "100%", bgcolor: theme.background, color: theme.foreground, p: 2, alignItems: "center", justifyContent: "space-between", gap: 2 }}>
        <Box sx={{ flex: 1, minHeight: 0, width: "100%", display: "flex", alignItems: "center", justifyContent: "center", overflow: "auto" }}>
          <img
            src={pageUrl}
            alt={`${bookTitle} - ${comicPageIndex + 1}`}
            style={{ maxWidth: "100%", maxHeight: "100%", objectFit: "contain", borderRadius: tokens.radius.sm }}
          />
        </Box>
        <Stack direction="row" sx={{ alignItems: "center", gap: 2 }}>
          <Button
            variant="outlined"
            startIcon={<NavigateBeforeRounded />}
            disabled={comicPageIndex <= 0}
            onClick={() => setComicPageIndex((i) => Math.max(0, i - 1))}
          >
            {t("reader.documentText.prevPage")}
          </Button>
          <Typography variant="body2" sx={{ color: theme.muted }}>
            {comicPageIndex + 1} / {totalComicPages}
          </Typography>
          <Button
            variant="outlined"
            endIcon={<NavigateNextRounded />}
            disabled={comicPageIndex >= totalComicPages - 1}
            onClick={() => setComicPageIndex((i) => Math.min(totalComicPages - 1, i + 1))}
          >
            {t("reader.documentText.nextPage")}
          </Button>
        </Stack>
      </Stack>
    );
  }

  const chapter = data.chapters[sectionIndex];
  return (
    <Stack sx={{ height: "100%", bgcolor: theme.background, color: theme.foreground, overflow: "hidden" }}>
      <Box
        ref={contentRef}
        onMouseUp={onSelect}
        onTouchEnd={onSelect}
        sx={{
          flex: 1,
          minHeight: 0,
          overflowY: "auto",
          px: { xs: 2.5, sm: 6, md: 10 },
          py: 4,
          maxWidth: 820,
          width: "100%",
          mx: "auto",
          fontFamily,
          fontSize: `${fontSize}px`,
          lineHeight: 1.85,
          whiteSpace: "pre-wrap",
          wordBreak: "break-word",
        }}
      >
        <Typography variant="overline" sx={{ color: theme.muted, display: "block", mb: 2 }}>
          {bookTitle} · {format}
        </Typography>
        {chapter?.text
          ? renderAnnotatedText(chapter.text, visibleAnnotations, theme, t("reader.annotations.viewNoteAriaLabel"))
          : null}
      </Box>
      {totalSections > 1 && (
        <Stack direction="row" sx={{ py: 1.5, px: 3, borderTop: 1, borderColor: "divider", alignItems: "center", justifyContent: "center", gap: 2 }}>
          <Button
            variant="outlined"
            size="small"
            startIcon={<NavigateBeforeRounded />}
            disabled={sectionIndex <= 0}
            onClick={() => setSectionIndex((i) => Math.max(0, i - 1))}
          >
            {t("reader.documentText.prevSection")}
          </Button>
          <Typography variant="body2" sx={{ color: theme.muted }}>
            {sectionIndex + 1} / {totalSections}
          </Typography>
          <Button
            variant="outlined"
            size="small"
            endIcon={<NavigateNextRounded />}
            disabled={sectionIndex >= totalSections - 1}
            onClick={() => setSectionIndex((i) => Math.min(totalSections - 1, i + 1))}
          >
            {t("reader.documentText.nextSection")}
          </Button>
        </Stack>
      )}
    </Stack>
  );
}
