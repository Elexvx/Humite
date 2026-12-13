import { Alert, CircularProgress } from "@/ui/feedback";
import { Button } from "@/ui/buttons";
import { NavigateBeforeRounded, NavigateNextRounded } from "@/ui/icons";
import { Box, Stack, Typography } from "@/ui/primitives";
import { useQuery } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import { api } from "../../api/client";
import type { BookFormat } from "../../domain/types";
import type { TocItem } from "./types";
import { useI18n } from "../../i18n/I18nContext";
import { tokens } from "../../theme/tokens";

interface DocumentTextReaderProps {
  bookId: string;
  bookTitle: string;
  format: BookFormat;
  guest: boolean;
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
  theme,
  fontSize,
  fontFamily,
  target,
  targetRevision,
  onNavigation,
  onPosition,
  onSelect,
}: DocumentTextReaderProps) {
  const { locale } = useI18n();
  const [sectionIndex, setSectionIndex] = useState(0);
  const [comicPageIndex, setComicPageIndex] = useState(0);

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
        label: locale === "en" ? `Section ${chapter.title}` : `第 ${chapter.title} 节`,
        href: `text:section=${index + 1}`,
        depth: 0,
      }));
      const locator = `text:section=${sectionIndex + 1}`;
      const progress = (sectionIndex + 1) / totalSections;
      onNavigation?.(toc);
      onPosition?.(locator, progress);
    }
  }, [comicPageIndex, data, format, locale, onNavigation, onPosition, sectionIndex, totalComicPages, totalSections]);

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
      ? (locale === "en"
        ? `This ${format} book is DRM-protected and cannot be decrypted online. Download the original file to read it in an authorized reader.`
        : `这本 ${format} 书籍带有 DRM 加密保护，无法直接在网页解密阅读，可下载原文件后使用对应阅读器打开。`)
      : (locale === "en"
        ? `${format} files can be stored, organized, and exported cleanly in Humite. Download the original file to read it with a dedicated viewer.`
        : `系统已完整收录并整理好这本 ${format} 格式原书，点击下方按钮即可下载原文件进行阅读。`);
    return (
      <Stack spacing={2} sx={{ height: "100%", alignItems: "center", justifyContent: "center", px: 3, textAlign: "center" }}>
        <Alert severity="info" sx={{ maxWidth: 520 }}>{message}</Alert>
        <Button variant="contained" component="a" href={downloadHref} download>
          {locale === "en" ? "Download Original File" : "下载原书文件"}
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
            {locale === "en" ? "Previous" : "上一页"}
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
            {locale === "en" ? "Next" : "下一页"}
          </Button>
        </Stack>
      </Stack>
    );
  }

  const chapter = data.chapters[sectionIndex];
  return (
    <Stack sx={{ height: "100%", bgcolor: theme.background, color: theme.foreground, overflow: "hidden" }}>
      <Box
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
        {chapter?.text}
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
            {locale === "en" ? "Prev Section" : "上一节"}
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
            {locale === "en" ? "Next Section" : "下一节"}
          </Button>
        </Stack>
      )}
    </Stack>
  );
}
