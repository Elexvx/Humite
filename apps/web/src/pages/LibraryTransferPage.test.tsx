import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { TestProviders } from "../test/TestProviders";
import { LibraryTransferPage } from "./LibraryTransferPage";
import { api } from "../api/client";

vi.mock("../api/client", () => ({
  api: {
    isDemo: true,
    getTransferSummary: vi.fn().mockResolvedValue({
      totalBooks: 12,
      byFormat: { EPUB: 8, MOBI: 3, PDF: 1 },
      byCategory: { 小说: 9, 历史与考古: 3 },
    }),
    listLiveLibraryRoots: vi.fn().mockResolvedValue([
      { id: "root-1", name: "主书库", configuredPath: "/library/main", status: "ONLINE", canRead: true, canWrite: true, freeBytes: 5000000000 },
    ]),
    listTransferJobs: vi.fn().mockResolvedValue([
      {
        id: "job-1",
        kind: "EXPORT",
        status: "SUCCEEDED",
        sourceName: "humite-library-books.zip",
        totalItems: 12,
        importedCount: 12,
        duplicateCount: 0,
        failedCount: 0,
        items: [],
        createdAt: "2026-12-08T01:00:00Z",
      },
    ]),
    exportLibraryArchiveUrl: vi.fn().mockReturnValue("/api/v1/library-transfer/export?layout=CATEGORY_TITLE&includeManifest=true"),
    importLibraryArchive: vi.fn().mockResolvedValue({
      id: "job-2",
      kind: "IMPORT",
      status: "SUCCEEDED",
      sourceName: "calibre-export.zip",
      totalItems: 2,
      importedCount: 1,
      duplicateCount: 1,
      failedCount: 0,
      items: [
        { entryName: "小说/三体 - 刘慈欣.mobi", status: "IMPORTED", title: "三体", author: "刘慈欣", format: "MOBI", targetPath: "小说/MOBI/三体 - 刘慈欣.mobi" },
        { entryName: "呐喊.epub", status: "DUPLICATE", title: "呐喊", format: "EPUB" },
      ],
      createdAt: "2026-12-08T01:05:00Z",
    }),
    triggerNasScan: vi.fn().mockResolvedValue({ seen: 12, changed: 2, failed: 0 }),
  },
}));

describe("LibraryTransferPage", () => {
  afterEach(() => {
    sessionStorage.clear();
  });

  it("displays export summary and imports ZIP archives into categorized catalog", async () => {
    sessionStorage.setItem("humite-demo-session", JSON.stringify({
      id: "admin", username: "admin", displayName: "管理员", role: "ADMIN", mustChangePassword: false,
    }));

    render(<TestProviders><LibraryTransferPage /></TestProviders>);

    expect(await screen.findByText("当前可导出 12 本藏书")).toBeVisible();
    expect(screen.getByRole("heading", { level: 3, name: "批量导出藏书" })).toHaveClass("bk-typography-h5");
    expect(screen.getByRole("heading", { level: 3, name: "批量导入压缩包" })).toHaveClass("bk-typography-h5");
    expect(screen.getByRole("heading", { level: 3, name: "NAS 文件夹自动入库" })).toHaveClass("bk-typography-h5");
    expect(screen.getByRole("heading", { level: 4, name: "最近导入导出记录" })).toHaveClass("bk-typography-subtitle1");
    expect(screen.getByText("EPUB · 8")).toBeVisible();
    expect(screen.getByText("MOBI · 3")).toBeVisible();

    const fileInput = document.querySelector('input[type="file"]') as HTMLInputElement;
    fireEvent.change(fileInput, {
      target: { files: [new File(["zip-bytes"], "calibre-export.zip", { type: "application/zip" })] },
    });

    await waitFor(() => expect(api.importLibraryArchive).toHaveBeenCalledTimes(1));
    expect(await screen.findByText(/成功入库 1 本/)).toBeVisible();
    expect(screen.getByText("小说/MOBI/三体 - 刘慈欣.mobi")).toBeVisible();

    fireEvent.click(screen.getByRole("button", { name: "立即扫描书库目录" }));
    await waitFor(() => expect(api.triggerNasScan).toHaveBeenCalledTimes(1));
    expect(await screen.findByText(/新增或更新 2 本/)).toBeVisible();
  });
});
