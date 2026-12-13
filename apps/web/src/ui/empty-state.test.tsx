import { cleanup, render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { TestProviders } from "../test/TestProviders";
import { themePreferenceKey } from "../theme/HumiteThemeProvider";
import { tokens } from "../theme/tokens";
import { EmptyStateIllustration } from "./empty-state";

function relativeLuminance(hex: string) {
  const value = hex.replace("#", "");
  const channels = [0, 2, 4].map((offset) => {
    const srgb = parseInt(value.slice(offset, offset + 2), 16) / 255;
    return srgb <= 0.03928 ? srgb / 12.92 : ((srgb + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2];
}

function readIllustrationFills(container: HTMLElement) {
  const paths = Array.from(container.querySelectorAll("svg path"));
  const iconGroup = Array.from(container.querySelectorAll("svg g[fill]")).at(-1);
  // antd Empty SVG order: [0]=tray inner rim (borderColor), [1]=paper (panelBgColor), [2]=tray front/lines (detailColor), [3]=bubble
  return {
    borderColor: paths[0]?.getAttribute("fill") ?? "",
    panelBgColor: paths[1]?.getAttribute("fill") ?? "",
    detailColor: paths[2]?.getAttribute("fill") ?? "",
    iconColor: iconGroup?.getAttribute("fill") ?? "",
  };
}

describe("EmptyStateIllustration theme adaptation", () => {
  beforeEach(() => localStorage.clear());
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  it("elevates the paper layer above the dark card container in NIGHT mode without glaring borders", () => {
    localStorage.setItem(themePreferenceKey, "NIGHT");
    const { container } = render(
      <TestProviders>
        <EmptyStateIllustration compact height={tokens.spacing[16]} />
      </TestProviders>,
    );

    const fills = readIllustrationFills(container);
    const cardLum = relativeLuminance(tokens.color.semantic.surfaceDarkRaised);
    expect(fills.iconColor.toLowerCase()).toBe(tokens.color.semantic.surfaceDarkRaised.toLowerCase());
    expect(relativeLuminance(fills.panelBgColor)).toBeGreaterThan(cardLum);
    expect(relativeLuminance(fills.detailColor)).toBeGreaterThan(relativeLuminance(fills.panelBgColor));
    expect(relativeLuminance(fills.borderColor)).toBeGreaterThan(relativeLuminance(fills.detailColor));
    expect(relativeLuminance(fills.borderColor)).toBeLessThan(relativeLuminance(tokens.color.primitive.ink300));
  });

  it("adapts inverse empty illustrations to the dark teal card surface even in PAPER mode", () => {
    localStorage.setItem(themePreferenceKey, "PAPER");
    const { container } = render(
      <TestProviders>
        <EmptyStateIllustration compact height={tokens.spacing[16]} inverse />
      </TestProviders>,
    );

    const fills = readIllustrationFills(container);
    expect(fills.iconColor.toLowerCase()).toBe("#499081");
    expect(relativeLuminance(fills.panelBgColor)).toBeGreaterThan(relativeLuminance("#499081"));
    expect(relativeLuminance(fills.detailColor)).toBeGreaterThan(relativeLuminance(fills.panelBgColor));
  });
});
