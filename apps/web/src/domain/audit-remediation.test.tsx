import { render, screen } from "@testing-library/react";
import JSZip from "jszip";
import { describe, expect, it, vi } from "vitest";
import { api } from "../api/client";
import { articles } from "../features/content/api";
import { articleMarkdownToHtml } from "../features/content/article-markdown";
import { importArticle } from "../features/content/import";
import { reviewMarkdownToHtml } from "../features/content/review-markdown";
import { PostCard } from "../features/notes/ReadingPosts";
import type { ReadingPost } from "../features/notes/posts-api";
import { TestProviders } from "../test/TestProviders";
import { Box, keyframes } from "../ui/primitives";
import { stripBookFormatExtension } from "./book-formats";
import { ALL_BOOK_FORMATS } from "./types";

describe("frontend audit remediation regressions", () => {
  it("strips extensions for all 10 canonical book formats case-insensitively", () => {
    expect(ALL_BOOK_FORMATS).toHaveLength(10);
    for (const format of ALL_BOOK_FORMATS) {
      expect(stripBookFormatExtension(`北方的河.${format.toLowerCase()}`)).toBe("北方的河");
      expect(stripBookFormatExtension(`Author.Name.${format}`)).toBe("Author.Name");
    }
    expect(stripBookFormatExtension("保留非书籍后缀.unknown")).toBe("保留非书籍后缀.unknown");
  });

  it("reuses a single shared style element for sx rules and deduplicates keyframes", () => {
    document.head.innerHTML = "";
    render(
      <TestProviders>
        <Box sx={{ p: 2, color: "text.primary" }}>A</Box>
        <Box sx={{ p: 3, bgcolor: "background.paper" }}>B</Box>
        <Box sx={{ m: 1, borderRadius: 2 }}>C</Box>
      </TestProviders>,
    );
    const sxTags = document.head.querySelectorAll("style[data-humite-sx]");
    expect(sxTags).toHaveLength(1);

    const anim1 = keyframes({ from: { opacity: 0 }, to: { opacity: 1 } });
    const anim2 = keyframes({ from: { opacity: 0 }, to: { opacity: 1 } });
    const anim3 = keyframes({ from: { transform: "scale(0.95)" }, to: { transform: "scale(1)" } });
    expect(anim1).toBe(anim2);
    expect(anim3).not.toBe(anim1);
    expect(document.head.querySelectorAll("style[data-humite-keyframes]")).toHaveLength(1);
  });

  it("emits locale-agnostic data-task-state markers in article and review markdown", () => {
    const articleHtml = articleMarkdownToHtml("- [x] Done\n- [ ] Todo", "en");
    expect(articleHtml).toContain('data-task-state="done"');
    expect(articleHtml).toContain('data-task-state="todo"');

    const reviewHtml = reviewMarkdownToHtml("- [x] Finished\n- [ ] Pending", "en");
    expect(reviewHtml).toContain('data-task-state="done"');
    expect(reviewHtml).toContain('data-task-state="todo"');
  });

  it("validates actual decompressed byte length on ZIP import and blocks oversized payloads", async () => {
    const okZip = new JSZip();
    okZip.file("article.md", "# Safe Imported Heading\n\nBody paragraph.");
    const okBytes = await okZip.generateAsync({ type: "arraybuffer", compression: "DEFLATE" });
    const okFile = new File([okBytes], "bundle.zip", { type: "application/zip" });
    const html = await importArticle(okFile, "en");
    expect(html).toContain("Safe Imported Heading");

    const bombZip = new JSZip();
    bombZip.file("article.md", "A".repeat(26 * 1024 * 1024));
    const bombBytes = await bombZip.generateAsync({ type: "arraybuffer", compression: "DEFLATE" });
    expect(bombBytes.byteLength).toBeLessThan(25 * 1024 * 1024);
    const bombFile = new File([bombBytes], "bomb.zip", { type: "application/zip" });
    await expect(importArticle(bombFile, "en")).rejects.toThrow();
  });

  it("does not issue N+1 book or article catalog lookups in PostCard when sourceCoverUrl is embedded", () => {
    const getBookSpy = vi.spyOn(api, "getBook");
    const listArticlesSpy = vi.spyOn(articles, "list");
    const bookPost: ReadingPost = {
      id: "post-1",
      kind: "BOOK",
      sourceId: "book-1",
      sourceTitle: "灯下集",
      sourceCoverUrl: "/api/v1/books/book-1/cover",
      userId: "user-owner",
      authorName: "林",
      title: "秋夜读记",
      markdown: null,
      excerpt: "一段摘记",
      visibility: "PRIVATE",
      revision: 1,
      createdAt: "2026-12-14T00:00:00Z",
      updatedAt: "2026-12-14T00:00:00Z",
    };
    const articlePost: ReadingPost = {
      ...bookPost,
      id: "post-2",
      kind: "ARTICLE",
      sourceId: "article-1",
      sourceTitle: "海岸散记",
      sourceCoverUrl: null,
      title: "文章随笔",
    };

    render(
      <TestProviders>
        <PostCard post={bookPost} />
        <PostCard post={articlePost} />
      </TestProviders>,
    );

    expect(screen.getByText("秋夜读记")).toBeInTheDocument();
    expect(screen.getByText("文章随笔")).toBeInTheDocument();
    expect(getBookSpy).not.toHaveBeenCalled();
    expect(listArticlesSpy).not.toHaveBeenCalled();
    vi.restoreAllMocks();
  });
});
