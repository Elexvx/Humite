import DOMPurify from "dompurify";
import { marked, Renderer } from "marked";
import { useMemo, type ReactNode } from "react";
import type { ReleaseSummaryView } from "../domain/types";
import { highlightSanitizedCodeHtml } from "../features/content/code-highlighting";
import "../features/content/content.css";
import { getActiveLocale } from "../i18n/active-locale";
import { formatDateTime } from "../i18n/format";
import { useI18n } from "../i18n/I18nContext";
import { translate } from "../i18n/messages";
import type { AppLocale } from "../i18n/types";
import { Button } from "../ui/buttons";
import { Chip } from "../ui/feedback";
import { Dialog, DialogActions, DialogContent, DialogTitle } from "../ui/overlays";
import { Box, mergeClassNames, Stack, Typography, type SxProps, type UiTheme } from "../ui/primitives";

export function isSafeExternalUrl(url: string | null | undefined): url is string {
  return Boolean(url && /^https?:\/\//i.test(url));
}

export interface ReleaseNotesSanitizeLabels {
  checkboxDone?: string;
  checkboxTodo?: string;
  imageFallback?: string;
}

function escapeHtmlAttribute(value: string): string {
  return value
    .replaceAll("&", "&amp;")
    .replaceAll('"', "&quot;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;");
}

/**
 * Sanitize and render GitHub release-note Markdown safely without executing scripts,
 * loading remote images, or allowing unsafe protocols/embedded frames.
 */
export function releaseNotesMarkdownToHtml(
  markdown: string,
  labels: ReleaseNotesSanitizeLabels = {},
  locale: AppLocale = getActiveLocale(),
): string {
  if (!markdown.trim()) return "";
  const checkboxDone = escapeHtmlAttribute(labels.checkboxDone ?? translate(locale, "settings.updates.releaseNotes.checkboxDone"));
  const checkboxTodo = escapeHtmlAttribute(labels.checkboxTodo ?? translate(locale, "settings.updates.releaseNotes.checkboxTodo"));
  const imageFallback = labels.imageFallback ?? translate(locale, "settings.updates.releaseNotes.imageFallback");

  const renderer = new Renderer();
  renderer.checkbox = ({ checked }) =>
    checked
      ? `<span aria-label="${checkboxDone}">☑</span> `
      : `<span aria-label="${checkboxTodo}">☐</span> `;

  const parsed = marked.parse(markdown, {
    async: false,
    gfm: true,
    renderer,
  });
  const rawHtml = typeof parsed === "string" ? parsed : "";

  const sanitized = DOMPurify.sanitize(rawHtml, {
    FORBID_TAGS: [
      "script",
      "noscript",
      "style",
      "iframe",
      "form",
      "input",
      "button",
      "textarea",
      "select",
      "option",
      "video",
      "audio",
      "svg",
      "math",
      "object",
      "embed",
      "link",
      "meta",
      "base",
      "picture",
      "source",
    ],
    FORBID_ATTR: ["style", "srcset"],
    ALLOW_DATA_ATTR: false,
  });

  const doc = new DOMParser().parseFromString(sanitized, "text/html");

  for (const image of doc.querySelectorAll("img")) {
    const source = image.getAttribute("src") ?? "";
    const label = image.getAttribute("alt") || imageFallback;
    if (/^https:\/\//i.test(source)) {
      const link = doc.createElement("a");
      link.href = source;
      link.textContent = label;
      link.setAttribute("target", "_blank");
      link.setAttribute("rel", "noreferrer noopener");
      image.replaceWith(link);
    } else {
      image.replaceWith(doc.createTextNode(label));
    }
  }

  for (const link of doc.querySelectorAll("a")) {
    const href = link.getAttribute("href") ?? "";
    if (!/^https?:\/\//i.test(href) && !href.startsWith("#")) {
      link.removeAttribute("href");
      link.removeAttribute("target");
    } else if (/^https?:\/\//i.test(href)) {
      link.setAttribute("target", "_blank");
    }
    link.setAttribute("rel", "noreferrer noopener");
  }

  return highlightSanitizedCodeHtml(doc.body.innerHTML, locale);
}

export function ReleaseNotesMarkdown({
  markdown,
  emptyText,
  className,
  sx,
}: {
  markdown: string;
  emptyText?: string;
  className?: string;
  sx?: SxProps<UiTheme>;
}) {
  const { locale, t } = useI18n();
  const checkboxDone = t("settings.updates.releaseNotes.checkboxDone");
  const checkboxTodo = t("settings.updates.releaseNotes.checkboxTodo");
  const imageFallback = t("settings.updates.releaseNotes.imageFallback");
  const resolvedEmptyText = emptyText ?? t("settings.updates.releaseNotes.empty");

  const html = useMemo(
    () =>
      releaseNotesMarkdownToHtml(markdown, {
        checkboxDone,
        checkboxTodo,
        imageFallback,
      }, locale),
    [checkboxDone, checkboxTodo, imageFallback, locale, markdown],
  );

  if (!html) {
    return (
      <Typography variant="body2" color="text.secondary">
        {resolvedEmptyText}
      </Typography>
    );
  }

  return (
    <Box
      className={mergeClassNames("bk-content-prose bk-markdown-prose bk-article-markdown-preview", className)}
      sx={sx}
      dangerouslySetInnerHTML={{ __html: html }}
    />
  );
}

export function ReleaseNotesDialog({
  open,
  onClose,
  release,
  extraActions,
}: {
  open: boolean;
  onClose: () => void;
  release: ReleaseSummaryView;
  extraActions?: ReactNode;
}) {
  const { locale, t } = useI18n();
  const safeReleaseUrl = isSafeExternalUrl(release.htmlUrl) ? release.htmlUrl : null;

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="md">
      <DialogTitle>
        {t("settings.updates.releaseNotes.title", { tag: release.name || release.tagName })}
      </DialogTitle>
      <DialogContent dividers>
        <Stack spacing={2}>
          <Stack direction="row" spacing={1} sx={{ alignItems: "center", flexWrap: "wrap" }}>
            <Chip size="small" variant="outlined" label={release.tagName} />
            {release.prerelease && (
              <Chip size="small" color="warning" label={t("settings.updates.banner.prereleaseTag")} />
            )}
            {release.publishedAt && (
              <Typography variant="caption" color="text.secondary">
                {t("settings.updates.releaseNotes.publishedAt", {
                  date: formatDateTime(release.publishedAt, locale),
                })}
              </Typography>
            )}
          </Stack>
          <ReleaseNotesMarkdown markdown={release.body ?? ""} />
        </Stack>
      </DialogContent>
      <DialogActions>
        {safeReleaseUrl && (
          <Button
            component="a"
            href={safeReleaseUrl}
            target="_blank"
            rel="noreferrer noopener"
            variant="outlined"
            sx={{ mr: { sm: "auto" } }}
          >
            {t("settings.updates.releaseNotes.openOnGitHub")}
          </Button>
        )}
        <Button variant="outlined" onClick={onClose}>
          {t("common.close")}
        </Button>
        {extraActions}
      </DialogActions>
    </Dialog>
  );
}
