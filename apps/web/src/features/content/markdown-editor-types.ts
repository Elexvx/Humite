export type MarkdownEditorProps = {
  value: string;
  onChange: (markdown: string) => void;
  label: string;
  mode: "article" | "note";
  disabled?: boolean;
  maxLength?: number;
  placeholder?: string;
  autoFocus?: boolean;
  onImportFiles?: (files: File[]) => Promise<string | undefined>;
};
