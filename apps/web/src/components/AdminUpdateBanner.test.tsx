import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { Route, Routes, useLocation } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { api, resetDemoSystemUpdateState } from "../api/client";
import { defaultGrants } from "../auth/permissions";
import type { SystemUpdateStatusView } from "../domain/types";
import { TestProviders } from "../test/TestProviders";
import { AdminUpdateBanner } from "./AdminUpdateBanner";

const authState = vi.hoisted(() => ({
  signedIn: true,
  role: "OWNER" as "OWNER" | "ADMIN" | "MEMBER",
  id: "user-owner",
}));

vi.mock("../auth/AuthContext", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../auth/AuthContext")>();
  return {
    ...actual,
    useAuth: () => ({
      user: authState.signedIn
        ? {
          id: authState.id,
          username: authState.role.toLowerCase(),
          displayName: authState.role,
          role: authState.role,
          mustChangePassword: false,
        }
        : null,
      logout: vi.fn(),
      ready: true,
    }),
  };
});

function LocationProbe() {
  const location = useLocation();
  return <div data-testid="location">{location.pathname}{location.hash}</div>;
}

function makeAvailableStatus(overrides: Partial<SystemUpdateStatusView> = {}): SystemUpdateStatusView {
  return {
    currentVersion: "1.0.0",
    settings: { autoCheckEnabled: true, channel: "STABLE", checkIntervalHours: 24 },
    checkState: {
      status: "UPDATE_AVAILABLE",
      lastCheckedAt: "2026-11-23T10:00:00Z",
      errorCode: null,
      errorDetail: null,
      rateLimitResetAt: null,
    },
    updateAvailable: true,
    latestRelease: {
      tagName: "v1.2.0",
      version: "1.2.0",
      name: "Humite 1.2.0",
      body: "## Changes\n- Added update alerts\n<script>alert(1)</script>",
      htmlUrl: "https://github.com/johntao2004/Humite/releases/tag/v1.2.0",
      prerelease: false,
      publishedAt: "2026-11-23T09:00:00Z",
    },
    dismissedTag: null,
    upgradeCapability: {
      supported: true,
      mode: "SIMULATED",
      runtime: "LOCAL",
      reasonCode: null,
      reasonMessage: null,
      manualSteps: [],
    },
    activeUpgrade: null,
    latestUpgrade: null,
    ...overrides,
  };
}

function renderBanner(locale: "zh-CN" | "en" = "zh-CN") {
  return render(
    <TestProviders initialPath="/library" locale={locale}>
      <Routes>
        <Route path="*" element={<><AdminUpdateBanner /><LocationProbe /></>} />
      </Routes>
    </TestProviders>,
  );
}

describe("AdminUpdateBanner", () => {
  beforeEach(() => {
    sessionStorage.clear();
    resetDemoSystemUpdateState();
    authState.signedIn = true;
    authState.role = "OWNER";
    authState.id = "user-owner";
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it("never queries system updates or renders banner for anonymous or MEMBER without view grant", async () => {
    const statusSpy = vi.spyOn(api, "getSystemUpdateStatus").mockResolvedValue(makeAvailableStatus());

    authState.signedIn = false;
    const anon = renderBanner();
    expect(statusSpy).not.toHaveBeenCalled();
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
    anon.unmount();

    authState.signedIn = true;
    authState.role = "MEMBER";
    authState.id = "user-member";
    const member = renderBanner();
    expect(statusSpy).not.toHaveBeenCalled();
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
    member.unmount();

    authState.role = "ADMIN";
    authState.id = "user-admin";
    sessionStorage.setItem(
      "humite-demo-role-permissions",
      JSON.stringify({
        revision: 1,
        grants: {
          MEMBER: defaultGrants("MEMBER"),
          GUEST: defaultGrants("GUEST"),
        },
      }),
    );
    renderBanner("zh-CN");
    expect(await screen.findByText("发现新版本 1.2.0（当前 1.0.0）")).toBeInTheDocument();
  });

function closeNotificationBubble(labelNode: HTMLElement) {
  const notice = labelNode.closest(".ant-notification-notice");
  const closeButton = notice?.querySelector<HTMLButtonElement>("button.ant-notification-notice-close, a.ant-notification-notice-close");
  if (!closeButton) {
    throw new Error("Notification close button not found");
  }
  fireEvent.click(closeButton);
}

  it("renders bubble with prerelease tag, omits view/dismiss action buttons, and navigates to settings", async () => {
    vi.spyOn(api, "getSystemUpdateStatus").mockResolvedValue(
      makeAvailableStatus({
        latestRelease: {
          tagName: "v1.3.0-rc.1",
          version: "1.3.0-rc.1",
          name: "Humite 1.3.0-rc.1",
          body: "## RC Notes\n- New feature\n<script>alert('xss')</script>",
          htmlUrl: "https://github.com/johntao2004/Humite/releases/tag/v1.3.0-rc.1",
          prerelease: true,
          publishedAt: "2026-11-23T09:00:00Z",
        },
      }),
    );

    renderBanner("zh-CN");

    expect(await screen.findByText("发现新版本 1.3.0-rc.1（当前 1.0.0）")).toBeInTheDocument();
    expect(screen.getByText("发现新版本 1.3.0-rc.1（当前 1.0.0）").closest(".ant-notification-notice")).not.toBeNull();
    expect(screen.getByText("预发布版")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "查看更新" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "忽略此版本" })).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "前往系统更新" }));
    await waitFor(() => {
      expect(screen.getByTestId("location")).toHaveTextContent("/settings#system/updates");
    });
    expect(screen.queryByText("发现新版本 1.3.0-rc.1（当前 1.0.0）")).not.toBeInTheDocument();
  });

  it("auto-dismisses the bubble after timeout without calling backend dismiss API", async () => {
    vi.useFakeTimers();
    vi.spyOn(api, "getSystemUpdateStatus").mockResolvedValue(makeAvailableStatus());
    const dismissSpy = vi.spyOn(api, "dismissSystemUpdate");

    renderBanner();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(100);
    });
    expect(screen.getByText("发现新版本 1.2.0（当前 1.0.0）")).toBeInTheDocument();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(6_500);
    });
    expect(screen.queryByText("发现新版本 1.2.0（当前 1.0.0）")).not.toBeInTheDocument();
    expect(dismissSpy).not.toHaveBeenCalled();
  });

  it("hides bubble when closed manually and re-surfaces when a newer tag arrives", async () => {
    const base = makeAvailableStatus();
    const getSpy = vi.spyOn(api, "getSystemUpdateStatus").mockResolvedValue(base);
    const dismissSpy = vi.spyOn(api, "dismissSystemUpdate");

    const first = renderBanner();
    const noticeText = await screen.findByText("发现新版本 1.2.0（当前 1.0.0）");

    closeNotificationBubble(noticeText);
    await waitFor(() => {
      expect(screen.queryByText("发现新版本 1.2.0（当前 1.0.0）")).not.toBeInTheDocument();
    });
    expect(dismissSpy).not.toHaveBeenCalled();
    first.unmount();

    getSpy.mockResolvedValue({
      ...base,
      latestRelease: { ...base.latestRelease!, tagName: "v1.4.0", version: "1.4.0" },
    });
    renderBanner();
    expect(await screen.findByText("发现新版本 1.4.0（当前 1.0.0）")).toBeInTheDocument();
  });

  it("suppresses bubble when backend already recorded dismissedTag for the same release", async () => {
    vi.spyOn(api, "getSystemUpdateStatus").mockResolvedValue(
      makeAvailableStatus({ dismissedTag: "v1.2.0" }),
    );

    renderBanner("en");
    await waitFor(() => expect(api.getSystemUpdateStatus).toHaveBeenCalled());
    expect(screen.queryByText("New version 1.2.0 available (current: 1.0.0)")).not.toBeInTheDocument();
  });
});
