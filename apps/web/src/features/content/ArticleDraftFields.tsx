import { useI18n } from "../../i18n/I18nContext";
import {
  _AntAlert as Alert,
  Form,
  Input,
  _AntSwitch as Switch,
} from "../../ui/antd";
import type { Draft } from "./api";
import { ArticleBodyEditor } from "./ArticleBodyEditor";
import { ArticleCoverField } from "./ArticleCoverField";

interface ArticleDraftFieldsProps {
  editorKey: string;
  draft: Draft;
  markdown: string;
  error: string;
  busy: boolean;
  onDraftChange: (next: Draft) => void;
  onMarkdownChange: (value: string) => void;
  onImportCover: (file: File) => Promise<void>;
  onRemoveCover: () => void;
  onImportBodyImages: (files: File[]) => Promise<string | undefined>;
}

export function ArticleDraftFields({
  editorKey,
  draft,
  markdown,
  error,
  busy,
  onDraftChange,
  onMarkdownChange,
  onImportCover,
  onRemoveCover,
  onImportBodyImages,
}: ArticleDraftFieldsProps) {
  const { t } = useI18n();
  return (
    <Form component={false} layout="vertical">
      <div className="bk-content-stack">
        {error && <Alert type="error" title={error} />}
        <Form.Item label={t("content.articles.form.titleLabel")}>
          <Input
            disabled={busy}
            aria-label={t("content.articles.form.titleLabel")}
            placeholder={t("content.articles.form.titleLabel")}
            maxLength={300}
            value={draft.title}
            onChange={(e) => onDraftChange({ ...draft, title: e.target.value })}
          />
        </Form.Item>
        <Form.Item label={t("content.articles.form.authorLabel")}>
          <Input
            disabled={busy}
            aria-label={t("content.articles.form.authorLabel")}
            placeholder={t("content.articles.form.authorLabel")}
            value={draft.author}
            maxLength={300}
            onChange={(e) => onDraftChange({ ...draft, author: e.target.value })}
          />
        </Form.Item>
        <Form.Item label={t("content.articles.form.tagsLabel")}>
          <Input
            disabled={busy}
            aria-label={t("content.articles.form.tagsLabel")}
            placeholder={t("content.articles.form.tagsPlaceholder")}
            value={draft.tags}
            maxLength={1000}
            onChange={(e) => onDraftChange({ ...draft, tags: e.target.value })}
          />
        </Form.Item>
        <Form.Item label={t("content.articles.form.sourceUrlLabel")}>
          <Input
            disabled={busy}
            aria-label={t("content.articles.form.sourceUrlAriaLabel")}
            placeholder={t("content.articles.form.sourceUrlLabel")}
            value={draft.sourceUrl}
            onChange={(e) => onDraftChange({ ...draft, sourceUrl: e.target.value })}
          />
        </Form.Item>
        <Form.Item label={t("content.articles.form.publishedAtLabel")}>
          <Input
            disabled={busy}
            aria-label={t("content.articles.form.publishedAtAriaLabel")}
            placeholder={t("content.articles.form.publishedAtPlaceholder")}
            value={draft.publishedAt}
            maxLength={100}
            onChange={(e) => onDraftChange({ ...draft, publishedAt: e.target.value })}
          />
        </Form.Item>
        <Form.Item label={t("content.articles.form.allowMembersRead")} layout="horizontal">
          <Switch
            disabled={busy}
            aria-label={t("content.articles.form.allowMembersRead")}
            checked={draft.visibility === "PUBLIC"}
            onChange={(checked) =>
              onDraftChange({
                ...draft,
                visibility: checked ? "PUBLIC" : "PRIVATE",
              })
            }
          />
        </Form.Item>
        <ArticleCoverField
          readOnly={false}
          value={draft.coverUrl}
          disabled={busy}
          onImport={onImportCover}
          onRemove={onRemoveCover}
        />
        <ArticleBodyEditor
          key={editorKey}
          markdown={markdown}
          onChange={onMarkdownChange}
          disabled={busy}
          onImportImages={onImportBodyImages}
        />
      </div>
    </Form>
  );
}
