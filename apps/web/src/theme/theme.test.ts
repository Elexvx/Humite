// 验证阅读主题映射到整站语义 token，避免颜色模式只影响阅读正文。
// Checks reader themes map to whole-site semantic tokens rather than only reading content.
import { tokens } from "./tokens";
import { createAntdTheme, createHumiteTheme, getHumiteThemeOptions, getThemeLabel, humiteThemeOptions } from "./theme";

describe("createHumiteTheme", () => {
  it("maps the reader's three visual themes onto the whole-site palette", () => {
    const paper = createHumiteTheme("PAPER");
    const white = createHumiteTheme("WHITE");
    const night = createHumiteTheme("NIGHT");

    expect(paper.palette.background.default).toBe(tokens.color.semantic.canvas);
    expect(white.palette.background.default).toBe(tokens.color.primitive.white);
    expect(night.palette.mode).toBe("dark");
    expect(night.palette.background.default).toBe(tokens.color.semantic.surfaceDark);
    expect(night.palette.background.paper).toBe(tokens.color.semantic.surfaceDarkRaised);
    expect(night.palette.text.primary).toBe(tokens.color.semantic.textOnDark);
  });

  it("preserves static Chinese theme options and provides localized labels for zh-CN and en", () => {
    expect(humiteThemeOptions.PAPER.label).toBe("纸张");
    expect(humiteThemeOptions.WHITE.label).toBe("明亮");
    expect(humiteThemeOptions.NIGHT.label).toBe("夜间");

    expect(getThemeLabel("PAPER", "zh-CN")).toBe("纸张");
    expect(getThemeLabel("PAPER", "en")).toBe("Paper");
    expect(getThemeLabel("WHITE", "en")).toBe("Bright");
    expect(getThemeLabel("NIGHT", "en")).toBe("Night");

    const enOptions = getHumiteThemeOptions("en");
    expect(enOptions.PAPER.label).toBe("Paper");
    expect(enOptions.WHITE.label).toBe("Bright");
    expect(enOptions.NIGHT.label).toBe("Night");
    expect(enOptions.NIGHT.colors).toEqual(humiteThemeOptions.NIGHT.colors);
  });

  it("aligns Ant Design button label font sizes across all sizes with the Select body baseline", () => {
    expect(tokens.typography.fontSize.button).toBe(tokens.typography.fontSize.body);

    for (const mode of ["PAPER", "WHITE", "NIGHT"] as const) {
      const antd = createAntdTheme(mode);
      const selectFontSize = antd.components.Select.fontSize;
      expect(antd.components.Button.contentFontSize).toBe(selectFontSize);
      expect(antd.components.Button.contentFontSizeSM).toBe(selectFontSize);
      expect(antd.components.Button.contentFontSizeLG).toBe(selectFontSize);
      expect(antd.components.Button.onlyIconSize).toBe(tokens.layout.iconSize);
      expect(antd.components.Button.onlyIconSizeSM).toBe(tokens.layout.iconSize);
      expect(antd.components.Button.onlyIconSizeLG).toBe(tokens.layout.iconSize);
      expect(antd.components.Button.controlHeight).toBe(tokens.layout.controlHeight);
      expect(antd.components.Button.controlHeightSM).toBe(tokens.layout.controlHeight);
      expect(antd.components.Button.controlHeightLG).toBe(tokens.layout.controlHeight);
      expect(antd.components.Button.paddingInline).toBe(tokens.spacing[5]);
      expect(antd.components.Button.paddingInlineSM).toBe(tokens.spacing[5]);
      expect(antd.components.Button.paddingInlineLG).toBe(tokens.spacing[5]);
      expect(antd.components.Select.fontSizeSM).toBe(selectFontSize);
      expect(antd.components.Select.fontSizeLG).toBe(selectFontSize);
    }
  });

  it("uses ascending translucent fill levels in NIGHT mode so Ant Design illustrations keep proper contrast", () => {
    const night = createAntdTheme("NIGHT");
    expect(night.token.colorBgContainer).toBe(tokens.color.semantic.surfaceDarkRaised);
    expect(night.token.colorFillTertiary).not.toBe(tokens.color.semantic.surfaceDarkSoft);
    expect(night.token.colorTextQuaternary).not.toBe(tokens.color.primitive.ink300);
  });
});
