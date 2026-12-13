import { getActiveLocale } from "../i18n/active-locale";
import type {
  AppLocale,
  Book,
  ReadingPosition,
  RecommendationFeed,
  RecommendationItem,
  RecommendationShelf,
  SessionUser,
} from "../domain/types";
import { ApiRequestError } from "./errors";

interface DemoArticleSeed {
  id: string;
  titleZh: string;
  titleEn: string;
  authorZh: string;
  authorEn: string;
  excerptZh: string;
  excerptEn: string;
  tagsZh: string[];
  tagsEn: string[];
  addedAt: string;
}

const DEMO_ARTICLES: readonly DemoArticleSeed[] = [
  {
    id: "demo-article-1",
    titleZh: "慢读笔记：如何在碎片时代保留整块阅读时间",
    titleEn: "Notes on Slow Reading: Reclaiming Unbroken Hours",
    authorZh: "陈默",
    authorEn: "Chen Mo",
    excerptZh: "从书桌灯光、纸笔批注到每周一次的专题重读，整理一套长期可持续的私人阅读节奏。",
    excerptEn: "From warm desk light to marginalia and weekly topic reviews, shaping a sustainable reading rhythm.",
    tagsZh: ["随笔", "阅读"],
    tagsEn: ["Essays", "Reading"],
    addedAt: "2026-08-20T09:00:00Z",
  },
  {
    id: "demo-article-2",
    titleZh: "北方海岸的灯塔观测手记",
    titleEn: "Field Notes from Northern Coastal Lighthouses",
    authorZh: "沈知行",
    authorEn: "Shen Zhixing",
    excerptZh: "沿着潮汐时刻表走访六座老灯塔，记录海雾、风声与守护者留下的航海日志。",
    excerptEn: "Following tide tables across six historic lighthouses, collecting fog, wind, and keepers' logbooks.",
    tagsZh: ["文学", "旅行"],
    tagsEn: ["Literature", "Travel"],
    addedAt: "2026-08-19T14:30:00Z",
  },
];

const DEMO_BOOK_SUBJECTS: Record<string, string[]> = {
  "book-1": ["FBA"],
  "book-2": ["WT"],
  "book-3": ["PS"],
  "book-4": ["DN"],
  "book-5": ["FM"],
  "book-6": ["PS"],
  "book-7": ["FBA"],
  "book-8": ["DN"],
  "book-9": ["NH"],
  "book-10": ["DN"],
  "book-11": ["DN"],
  "book-12": ["RG"],
};

let demoAiShelvesCache: { userId: string; locale: AppLocale; shelves: RecommendationShelf[] } | null = null;

function demoBookToItem(book: Book, reason: string, progressOverride?: number): RecommendationItem {
  const progress = progressOverride ?? book.progress ?? 0;
  return {
    id: book.id,
    kind: "BOOK",
    title: book.title,
    author: book.author,
    description: book.description,
    coverUrl: book.coverUrl,
    format: book.format,
    available: book.status === "AVAILABLE",
    reason,
    tags: book.tags ?? [],
    subjectCodes: book.subjectCodes?.length ? book.subjectCodes : (DEMO_BOOK_SUBJECTS[book.id] ?? []),
    progress: progress > 0 ? progress : null,
    rating: book.id === "book-1" || book.id === "book-3" ? 5 : book.id === "book-7" ? 4 : null,
    addedAt: book.addedAt,
  };
}

function demoArticleToItem(article: DemoArticleSeed, locale: AppLocale, reason: string): RecommendationItem {
  const isEn = locale === "en";
  return {
    id: article.id,
    kind: "ARTICLE",
    title: isEn ? article.titleEn : article.titleZh,
    author: isEn ? article.authorEn : article.authorZh,
    description: isEn ? article.excerptEn : article.excerptZh,
    coverUrl: null,
    format: null,
    available: true,
    reason,
    tags: isEn ? article.tagsEn : article.tagsZh,
    subjectCodes: [],
    progress: null,
    rating: null,
    addedAt: article.addedAt,
  };
}

function makeShelf(
  id: string,
  title: string,
  subtitle: string,
  category: RecommendationShelf["category"],
  badgeLabel: string,
  sourceMode: "RULE" | "AI",
  items: RecommendationItem[],
  subjectCode?: string,
): RecommendationShelf {
  return {
    id,
    title,
    subtitle,
    category,
    badgeLabel,
    subjectCode: subjectCode ?? null,
    sourceMode,
    bookCount: items.filter((item) => item.kind === "BOOK").length,
    articleCount: items.filter((item) => item.kind === "ARTICLE").length,
    items,
  };
}

export function buildDemoRecommendations(input: {
  books: Book[];
  visibleIds: Set<string>;
  readingPositions: Map<string, ReadingPosition>;
  user: SessionUser | null;
  aiAvailable: boolean;
}): RecommendationFeed {
  const locale = getActiveLocale();
  const isEn = locale === "en";
  const visibleBooks = input.books
    .filter((book) => input.visibleIds.has(book.id) && book.status === "AVAILABLE");
  const visibleArticles = input.user ? DEMO_ARTICLES : [];
  const shelves: RecommendationShelf[] = [];

  if (input.user) {
    const personalItems: RecommendationItem[] = [];
    for (const book of visibleBooks) {
      const progress = input.readingPositions.get(book.id)?.progress ?? book.progress ?? 0;
      if (progress > 0 && progress < 98) {
        const pct = Math.round(progress);
        personalItems.push(
          demoBookToItem(book, isEn ? `Reading · ${pct}%` : `在读 · ${pct}%`, progress),
        );
      }
    }
    const seenPersonal = new Set(personalItems.map((item) => item.id));
    for (const book of visibleBooks) {
      if (personalItems.length >= 6) break;
      if (!seenPersonal.has(book.id) && (book.tags.includes(isEn ? "Literature" : "文学") || book.id === "book-3")) {
        personalItems.push(demoBookToItem(book, isEn ? "Matches your interests" : "匹配你的阅读兴趣"));
      }
    }
    if (personalItems.length) {
      shelves.push(makeShelf(
        "personal-for-you",
        isEn ? "Picked for You & Continue Reading" : "猜你喜欢与继续阅读",
        isEn
          ? "Automatically organized from your reading progress, preferred subjects, and recurring tags."
          : "根据你最近的阅读进度、偏好学科与常看标签自动为你整理。",
        "PERSONAL",
        isEn ? "For You" : "为你推荐",
        "RULE",
        personalItems,
      ));
    }
  }

  const freshItems: RecommendationItem[] = [
    ...visibleBooks.slice(0, 6).map((book) => demoBookToItem(book, isEn ? "Recently added" : "近期新入库")),
    ...visibleArticles.map((article) => demoArticleToItem(article, locale, isEn ? "Recent article" : "新收录文章")),
  ].sort((a, b) => b.addedAt.localeCompare(a.addedAt));
  if (freshItems.length) {
    shelves.push(makeShelf(
      "recent-arrivals",
      isEn ? "Recent Additions" : "近期新藏与热读",
      isEn
        ? "Freshly added books and articles organized in chronological order."
        : "汇总最近收录的书籍与文章，快速跟进馆藏更新。",
      "FRESH",
      isEn ? "Fresh" : "新近收录",
      "RULE",
      freshItems,
    ));
  }

  const byRoot = new Map<string, Book[]>();
  for (const book of visibleBooks) {
    const codes = book.subjectCodes?.length ? book.subjectCodes : (DEMO_BOOK_SUBJECTS[book.id] ?? []);
    const root = codes[0]?.[0];
    if (!root) continue;
    const list = byRoot.get(root) ?? [];
    list.push(book);
    byRoot.set(root, list);
  }
  for (const [root, rootBooks] of [...byRoot.entries()].sort((a, b) => b[1].length - a[1].length).slice(0, 4)) {
    shelves.push(makeShelf(
      `subject-${root}`,
      root,
      isEn
        ? `Automatically categorized by Thema subject taxonomy (${rootBooks.length} items).`
        : `按 Thema 国际学科目录自动归类，共收录 ${rootBooks.length} 项。`,
      "SUBJECT",
      root,
      "RULE",
      rootBooks.map((book) => demoBookToItem(book, isEn ? `Subject · ${root}` : `学科归类 · ${root}`)),
      root,
    ));
  }

  const tagMap = new Map<string, RecommendationItem[]>();
  for (const book of visibleBooks) {
    for (const tag of book.tags) {
      const list = tagMap.get(tag) ?? [];
      list.push(demoBookToItem(book, isEn ? `Tag · ${tag}` : `标签聚合 · ${tag}`));
      tagMap.set(tag, list);
    }
  }
  for (const article of visibleArticles) {
    const tags = isEn ? article.tagsEn : article.tagsZh;
    for (const tag of tags) {
      const list = tagMap.get(tag) ?? [];
      list.push(demoArticleToItem(article, locale, isEn ? `Tag · ${tag}` : `标签聚合 · ${tag}`));
      tagMap.set(tag, list);
    }
  }
  for (const [tag, items] of [...tagMap.entries()].filter(([, list]) => list.length >= 2).slice(0, 3)) {
    const bookCount = items.filter((item) => item.kind === "BOOK").length;
    const articleCount = items.filter((item) => item.kind === "ARTICLE").length;
    shelves.push(makeShelf(
      `tag-${encodeURIComponent(tag)}`,
      isEn ? `Topic · ${tag}` : `专题 · ${tag}`,
      isEn
        ? `Auto-clustered around "${tag}": ${bookCount} books and ${articleCount} articles.`
        : `围绕「${tag}」标签自动聚合：${bookCount} 本书籍、${articleCount} 篇文章。`,
      "TAG",
      tag,
      "RULE",
      items,
    ));
  }

  const seriesBooks = visibleBooks.filter((book) => Boolean(book.series));
  if (seriesBooks.length >= 2) {
    const seriesName = seriesBooks[0].series!;
    shelves.push(makeShelf(
      "series-lantern",
      seriesName,
      isEn
        ? `Series reading order automatically grouped by sequence (${seriesBooks.length} books).`
        : `同系列连读精选，按卷次自动排序（共 ${seriesBooks.length} 册）。`,
      "SERIES",
      isEn ? "Series" : "系列连读",
      "RULE",
      seriesBooks.map((book, idx) => demoBookToItem(book, isEn ? `Book #${idx + 1} in series` : `系列第 ${idx + 1} 册`)),
    ));
  }

  if (visibleArticles.length) {
    shelves.push(makeShelf(
      "articles-featured",
      isEn ? "Featured Articles" : "精选文章速览",
      isEn
        ? `Recent articles organized automatically from your collection (${visibleArticles.length} articles).`
        : `从你的文章馆藏中自动整理的近期阅读专题（共 ${visibleArticles.length} 篇）。`,
      "ARTICLE",
      isEn ? "Articles" : "文章专题",
      "RULE",
      visibleArticles.map((article) => demoArticleToItem(article, locale, isEn ? "Recent article" : "新收录文章")),
    ));
  }

  const aiShelves = input.user && demoAiShelvesCache && demoAiShelvesCache.userId === input.user.id && demoAiShelvesCache.locale === locale
    ? demoAiShelvesCache.shelves
    : [];
  const merged = [...aiShelves, ...shelves];
  return {
    mode: aiShelves.length ? "AI" : "RULE",
    generatedAt: new Date().toISOString(),
    aiAvailable: Boolean(input.user && input.aiAvailable),
    totalShelves: merged.length,
    totalBooks: visibleBooks.length,
    totalArticles: visibleArticles.length,
    shelves: merged,
  };
}

export function demoGenerateAiRecommendations(input: {
  books: Book[];
  visibleIds: Set<string>;
  readingPositions: Map<string, ReadingPosition>;
  user: SessionUser | null;
  aiAvailable: boolean;
  consent: boolean;
}): RecommendationFeed {
  const locale = getActiveLocale();
  const isEn = locale === "en";
  if (!input.consent) {
    throw new ApiRequestError(isEn ? "Explicit consent is required." : "请先确认授权。", 400, "AI_CONSENT_REQUIRED");
  }
  if (!input.user) {
    throw new ApiRequestError(isEn ? "Please sign in first." : "请先登录。", 403, "AUTH_REQUIRED");
  }
  if (!input.aiAvailable) {
    throw new ApiRequestError(isEn ? "AI provider is not enabled." : "AI 服务尚未配置或未启用。", 400, "AI_UNAVAILABLE");
  }

  const visibleBooks = input.books.filter((book) => input.visibleIds.has(book.id) && book.status === "AVAILABLE");
  const curatedItems: RecommendationItem[] = [
    ...visibleBooks.slice(0, 3).map((book) => demoBookToItem(book, isEn ? "AI curated pick" : "AI 专题推荐")),
    demoArticleToItem(DEMO_ARTICLES[1], locale, isEn ? "AI thematic match" : "AI 跨载体关联推荐"),
  ];
  const aiShelves = [
    makeShelf(
      "ai-shelf-1-lantern",
      isEn ? "Lanterns, Tides & Quiet Journeys" : "灯塔、潮汐与夜间远行",
      isEn
        ? "Curated by AI combining narrative fiction and coastal field notes around solitude and distance."
        : "由 AI 结合灯塔意象与旅行观察，跨书籍与文章整理的沉浸共读专题。",
      "AI",
      isEn ? "AI Curated" : "AI 策划",
      "AI",
      curatedItems,
    ),
  ];
  demoAiShelvesCache = { userId: input.user.id, locale, shelves: aiShelves };
  return buildDemoRecommendations(input);
}

export function clearDemoAiRecommendationsCache(): void {
  demoAiShelvesCache = null;
}
