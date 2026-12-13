import { describe, expect, it } from "vitest";
import {
  ArticleKeyError,
  articleTags,
  createBlankArticleDraft,
  isValidHttpsUrl,
  parseCaptureUrls,
  toArticleError,
} from "./article-import-helpers";

describe("article-import-helpers", () => {
  it("parses unique capture URLs and validates strict HTTPS URLs", () => {
    expect(parseCaptureUrls(" https://a.example/1 \n https://b.example/2 https://a.example/1 ")).toEqual([
      "https://a.example/1",
      "https://b.example/2",
    ]);
    expect(isValidHttpsUrl("https://example.com/article")).toBe(true);
    expect(isValidHttpsUrl("http://example.com/article")).toBe(false);
    expect(isValidHttpsUrl("not-a-url")).toBe(false);
  });

  it("splits multilingual tags and maps errors consistently", () => {
    expect(articleTags("文学，历史、随笔; notes\n")).toEqual(["文学", "历史", "随笔", "notes"]);
    expect(createBlankArticleDraft().visibility).toBe("PRIVATE");

    const keyErr = new ArticleKeyError("content.articles.errors.actionFailed");
    expect(toArticleError(keyErr, "content.articles.errors.saveFailed")).toEqual({
      kind: "key",
      key: "content.articles.errors.actionFailed",
    });
    expect(toArticleError(new Error("Network down"), "content.articles.errors.saveFailed")).toEqual({
      kind: "raw",
      message: "Network down",
    });
    expect(toArticleError("unknown", "content.articles.errors.saveFailed")).toEqual({
      kind: "key",
      key: "content.articles.errors.saveFailed",
    });
  });
});
