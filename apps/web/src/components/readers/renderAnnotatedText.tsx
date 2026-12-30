import { Box } from "@/ui/primitives";
import type { ReactNode } from "react";
import { annotationColorHex, readerHighlightStyle, type AnnotationTextTheme } from "../../domain/annotation-colors";
import type { Annotation } from "../../domain/types";

export function renderAnnotatedText(
  paragraph: string,
  annotations: Annotation[],
  theme: AnnotationTextTheme,
  viewNoteAriaLabel: string,
): ReactNode {
  const ranges = annotations
    .filter((annotation) => annotation.quote && paragraph.includes(annotation.quote))
    .map((annotation) => ({
      annotation,
      start: paragraph.indexOf(annotation.quote!),
      end: paragraph.indexOf(annotation.quote!) + annotation.quote!.length,
    }))
    .sort((left, right) => left.start - right.start || right.end - left.end)
    .filter((range, index, all) => index === 0 || range.start >= all[index - 1].end);
  if (ranges.length === 0) return paragraph;

  const pieces: ReactNode[] = [];
  let cursor = 0;
  ranges.forEach(({ annotation, start, end }) => {
    if (start > cursor) pieces.push(paragraph.slice(cursor, start));
    const style = annotation.style;
    pieces.push(
      <Box
        component="mark"
        key={annotation.id}
        data-annotation-id={annotation.id}
        role={annotation.note?.trim() ? "button" : undefined}
        aria-label={annotation.note?.trim() ? viewNoteAriaLabel : undefined}
        tabIndex={annotation.note?.trim() ? 0 : undefined}
        data-highlight-color={annotation.color ?? "YELLOW"}
        sx={{
          ...(style === "HIGHLIGHT" ? readerHighlightStyle(annotation.color, theme) : { color: "inherit", background: "transparent" }),
          borderRadius: style === "HIGHLIGHT" ? "var(--radius-md)" : 0,
          fontWeight: style === "BOLD" ? 700 : "inherit",
          textDecoration: style === "UNDERLINE" ? "underline" : "none",
          textDecorationColor: style === "UNDERLINE" ? annotationColorHex(annotation.color) : undefined,
          textDecorationThickness: style === "UNDERLINE" ? "3px" : undefined,
          textUnderlineOffset: style === "UNDERLINE" ? "4px" : undefined,
          textDecorationSkipInk: style === "UNDERLINE" ? "none" : undefined,
          boxDecorationBreak: "clone",
          cursor: annotation.note?.trim() ? "pointer" : undefined,
        }}
      >
        {paragraph.slice(start, end)}
      </Box>,
    );
    cursor = end;
  });
  if (cursor < paragraph.length) pieces.push(paragraph.slice(cursor));
  return pieces;
}
