import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { api, DEFAULT_ADVANCED_SETTINGS, DEFAULT_SITE_SETTINGS } from "../api/client";
import { defaultGrants } from "../auth/permissions";
import { AppShell } from "../components/AppShell";
import { TestProviders } from "../test/TestProviders";
import { AdvancedSettingsPage } from "./AdvancedSettingsPage";

afterEach(() => {
  sessionStorage.clear();
  vi.restoreAllMocks();
});

it("auto-saves advanced settings, converts MB fields to bytes, and syncs site 3D library visibility", async () => {
  sessionStorage.setItem("humite-demo-session", JSON.stringify({
    id: "owner", username: "owner", displayName: "站点所有者", role: "OWNER", mustChangePassword: false,
  }));
  vi.spyOn(api, "siteSettings").mockResolvedValue({ ...DEFAULT_SITE_SETTINGS, virtualLibraryEnabled: true });
  vi.spyOn(api, "advancedSettings").mockResolvedValue({ ...DEFAULT_ADVANCED_SETTINGS });
  const save = vi.spyOn(api, "saveAdvancedSettings").mockImplementation(async (input) => ({ ...input }));

  render(
    <TestProviders initialPath="/settings#advanced">
      <AppShell>
        <AdvancedSettingsPage />
      </AppShell>
    </TestProviders>,
  );

  const toggle = await screen.findByRole("switch", { name: "启用 3D 虚拟书库" });
  expect(toggle).toBeChecked();
  expect(screen.getByRole("spinbutton", { name: "单文件最大上传大小（MB）" })).toHaveValue(2048);

  fireEvent.click(toggle);
  await waitFor(() =>
    expect(save).toHaveBeenCalledWith(expect.objectContaining({
      virtualLibraryEnabled: false,
    })),
  );
  expect(await screen.findByRole("status")).toHaveTextContent("已自动保存");
  expect(toggle).not.toBeChecked();

  const maxUploadField = screen.getByRole("spinbutton", { name: "单文件最大上传大小（MB）" });
  fireEvent.change(maxUploadField, { target: { value: "4096" } });
  fireEvent.blur(maxUploadField);

  await waitFor(() =>
    expect(save).toHaveBeenLastCalledWith(expect.objectContaining({
      virtualLibraryEnabled: false,
      uploadMaxFileSizeBytes: 4096 * 1024 * 1024,
    })),
  );
});

it("validates invalid numeric ranges and manifest URL before saving", async () => {
  sessionStorage.setItem("humite-demo-session", JSON.stringify({
    id: "owner", username: "owner", displayName: "站点所有者", role: "OWNER", mustChangePassword: false,
  }));
  vi.spyOn(api, "advancedSettings").mockResolvedValue({ ...DEFAULT_ADVANCED_SETTINGS });
  const save = vi.spyOn(api, "saveAdvancedSettings").mockImplementation(async (input) => ({ ...input }));

  render(<TestProviders><AdvancedSettingsPage /></TestProviders>);

  const batchField = await screen.findByRole("spinbutton", { name: "单次批量上传文件数上限" });
  fireEvent.change(batchField, { target: { value: "0" } });
  fireEvent.blur(batchField);
  expect(await screen.findByRole("alert")).toHaveTextContent("单次批量上传文件数上限须为 1 – 500 之间的整数。");
  expect(save).not.toHaveBeenCalled();

  fireEvent.change(batchField, { target: { value: "30" } });
  const manifestField = screen.getByRole("textbox", { name: "自定义更新清单地址（可选）" });
  fireEvent.change(manifestField, { target: { value: "ftp://invalid.example.com/updates.json" } });
  fireEvent.blur(manifestField);
  expect(await screen.findByRole("alert")).toHaveTextContent("更新清单地址须为有效的 HTTP/HTTPS URL");
  expect(save).not.toHaveBeenCalled();

  fireEvent.change(manifestField, { target: { value: "https://mirror.example.com/updates.json" } });
  fireEvent.blur(manifestField);
  await waitFor(() =>
    expect(save).toHaveBeenCalledWith(expect.objectContaining({
      uploadMaxBatchFiles: 30,
      updatesManifestUrl: "https://mirror.example.com/updates.json",
    })),
  );
});

it("disables controls for view-only members", async () => {
  sessionStorage.setItem("humite-demo-session", JSON.stringify({
    id: "member", username: "member", displayName: "成员", role: "MEMBER", mustChangePassword: false,
  }));
  sessionStorage.setItem("humite-demo-role-permissions", JSON.stringify({
    revision: 1,
    grants: { MEMBER: [...defaultGrants("MEMBER"), "settings.advanced.view"], GUEST: defaultGrants("GUEST") },
  }));
  vi.spyOn(api, "advancedSettings").mockResolvedValue({ ...DEFAULT_ADVANCED_SETTINGS });

  render(<TestProviders><AdvancedSettingsPage /></TestProviders>);
  expect(await screen.findByRole("switch", { name: "启用 3D 虚拟书库" })).toBeDisabled();
  expect(screen.getByRole("spinbutton", { name: "单文件最大上传大小（MB）" })).toBeDisabled();
});
