// 共享卡片适配层把样式约定传给统一 UI，避免业务页面重复基础外观。
// Shared card adapter forwards styling conventions to unified UI instead of duplicating base appearance in pages.
import AntCard from "antd/es/card";
import type { ComponentProps } from "react";
import { mergeClassNames, sxClassName, useTheme, type BoxProps } from "./primitives";

export function Card({ sx, className, children, elevation: _elevation, variant, ...props }: Omit<BoxProps, "type"> & { elevation?: number; variant?: string; type?: ComponentProps<typeof AntCard>["type"] }) {
  const antVariant: ComponentProps<typeof AntCard>["variant"] = variant === "borderless" || variant === "outlined" ? variant : undefined;
  return <AntCard {...(props as ComponentProps<typeof AntCard>)} variant={antVariant} className={mergeClassNames("bk-card", sxClassName(sx, useTheme()), className)} styles={{ body: { padding: 0 } }}>{children}</AntCard>;
}
