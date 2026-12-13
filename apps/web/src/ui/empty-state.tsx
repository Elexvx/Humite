import Empty from "antd/es/empty";
import { ConfigProvider } from "./antd";
import { statusTitle } from "./status-title";
import type { ReactNode } from "react";
import { Stack, Typography } from "./primitives";
import { tokens } from "../theme/tokens";

// RecentReadingPanel 等反白卡片固定使用 secondary.dark（#5DB8A6 与黑 78:22 混色 = #499081）。
const inverseEmptyTheme = {
  inherit: true,
  token: {
    colorBgContainer: "#499081",
    colorFill: "rgba(250, 249, 245, 0.40)",
    colorFillSecondary: "rgba(20, 20, 19, 0.22)",
    colorFillTertiary: "rgba(250, 249, 245, 0.22)",
    colorTextQuaternary: "rgba(250, 249, 245, 0.56)",
  },
};

// 空集合共用知识图谱采用的 Ant Design 空态插图。
/** Reuse the knowledge graph's Ant Design illustration across empty collections. */
export function EmptyStateIllustration({
  compact = false,
  height,
  inverse = false,
}: {
  compact?: boolean;
  height?: number;
  inverse?: boolean;
}) {
  const empty = <Empty image={Empty.PRESENTED_IMAGE_DEFAULT} description={false} style={{ margin: 0 }}
    styles={{ image: { height: height ?? (compact ? tokens.spacing[10] : tokens.spacing[24]), marginBottom: 0 } }} />;
  return inverse ? <ConfigProvider theme={inverseEmptyTheme}>{empty}</ConfigProvider> : empty;
}

export function EmptyState({ title, action, compact = false, padded = true }: {
  title: ReactNode;
  action?: ReactNode;
  compact?: boolean;
  padded?: boolean;
}) {
  return <Stack sx={{ alignItems: "center", textAlign: "center", gap: `${tokens.spacing[3]}px`,
    py: padded ? `${compact ? tokens.spacing[4] : tokens.spacing[8]}px` : 0 }}>
    <EmptyStateIllustration compact={compact} />
    <Typography variant={compact ? "body2" : "h4"} color={compact ? "text.secondary" : "text.primary"}
      sx={compact ? undefined : { fontSize: { xs: tokens.typography.fontSize.title, sm: tokens.typography.fontSize.headingSm } }}>{statusTitle(title)}</Typography>
    {action}
  </Stack>;
}
