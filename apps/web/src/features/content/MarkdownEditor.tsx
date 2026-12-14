import { lazy, Suspense } from "react";
import { useI18n } from "../../i18n/I18nContext";
import type { MarkdownEditorProps } from "./markdown-editor-types";

export type { MarkdownEditorProps } from "./markdown-editor-types";

const MarkdownEditorImpl = lazy(() => import("./MarkdownEditorImpl"));

export function MarkdownEditor(props: MarkdownEditorProps) {
  const { t } = useI18n();
  return <Suspense fallback={<div className="bk-markdown-editor-loading" role="status" aria-label={t("content.markdown.loadingEditor")} />}>
    <MarkdownEditorImpl {...props} />
  </Suspense>;
}
