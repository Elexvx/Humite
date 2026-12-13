// 统一抽屉与对话框结构及视口边界，关闭回调不等同于业务提交。
// Unifies drawer/dialog structure and viewport bounds; closing is not a business commit.
import AntDrawer from "antd/es/drawer";
import AntModal from "antd/es/modal";
import { NoCompactStyle } from "antd/es/space/Compact";
import type { ComponentProps, CSSProperties, ReactNode } from "react";
import { createContext, useContext, useId, useLayoutEffect, useRef } from "react";
import { Box, flattenSx, mergeClassNames, Stack, Typography, useTheme, sxClassName, type BoxProps, type SxProps } from "./primitives";

type OverlayProps = Omit<ComponentProps<typeof AntDrawer>, "open" | "onClose" | "placement" | "title" | "children"> & {
  open?: boolean;
  onClose?: () => void;
  title?: ReactNode;
  closeLabel?: string;
  children?: ReactNode;
  sx?: SxProps;
  [dataAttr: `data-${string}`]: unknown;
};

export function Drawer({ open, onClose, anchor = "left", children, slotProps, title, closeLabel, closable, className, ...props }: OverlayProps & { anchor?: "left" | "right" | "top" | "bottom"; slotProps?: { paper?: { sx?: SxProps } } }) {
  const theme = useTheme();
  const { width, height, ...paperStyle } = flattenSx(slotProps?.paper?.sx, theme);
  const dimension = anchor === "left" || anchor === "right" ? width : height;
  const length = (value: unknown): string | undefined => typeof value === "number" ? `${value}px` : typeof value === "string" ? value : undefined;
  const responsiveSize = dimension && typeof dimension === "object"
    ? Object.fromEntries(Object.entries(dimension).map(([key, value]) => [key, length(value)]))
    : length(dimension);
  const drawerProps = props as ComponentProps<typeof AntDrawer>;
  return <AntDrawer {...drawerProps} open={open} onClose={onClose} placement={anchor}
    title={typeof title === "string" ? <span role="heading" aria-level={2}>{title}</span> : title}
    closable={closable ?? (title ? { placement: "end", disabled: !onClose, ...(closeLabel ? { "aria-label": closeLabel } : {}) } : false)}
    className={mergeClassNames("bk-drawer", className)}
    size={(dimension === undefined ? drawerProps.size : "var(--bk-drawer-size)") as ComponentProps<typeof AntDrawer>["size"]}
    classNames={{
      wrapper: sxClassName({ "--bk-drawer-size": responsiveSize, maxWidth: "var(--app-viewport-width, 100vw)", maxHeight: "var(--app-viewport-height, 100dvh)" }, theme),
      section: sxClassName({ bgcolor: "var(--color-surface)", ...paperStyle }, theme),
    }} styles={{ body: { padding: 0 } }}>{children}</AntDrawer>;
}

const DialogContext = createContext<{ titleId: string }>({ titleId: "" });

function observeDialogAttribute(dialog: Element, attribute: string, expectedValue: string) {
  if (dialog.getAttribute(attribute) !== expectedValue) {
    dialog.setAttribute(attribute, expectedValue);
  }
  if (typeof MutationObserver === "undefined") {
    return () => {
      if (dialog.getAttribute(attribute) === expectedValue) dialog.removeAttribute(attribute);
    };
  }
  const observer = new MutationObserver(() => {
    if (dialog.getAttribute(attribute) !== expectedValue) {
      dialog.setAttribute(attribute, expectedValue);
    }
  });
  observer.observe(dialog, { attributes: true, attributeFilter: [attribute] });
  return () => {
    observer.disconnect();
    if (dialog.getAttribute(attribute) === expectedValue) dialog.removeAttribute(attribute);
  };
}

function DialogA11yBridge({ titleId, ariaLabel, ariaLabelledBy, children }: { titleId: string; ariaLabel?: string; ariaLabelledBy?: string; children: ReactNode }) {
  const surfaceRef = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => {
    const surface = surfaceRef.current;
    const dialog = surface?.closest('[role="dialog"]');
    if (!surface || !dialog) return;
    const hasTitle = Boolean(surface.querySelector("[data-bk-dialog-title]"));
    const resolvedLabelledBy = ariaLabelledBy ?? (hasTitle ? titleId : undefined);
    const cleanups: Array<() => void> = [];
    if (resolvedLabelledBy) cleanups.push(observeDialogAttribute(dialog, "aria-labelledby", resolvedLabelledBy));
    if (ariaLabel) cleanups.push(observeDialogAttribute(dialog, "aria-label", ariaLabel));
    return () => {
      cleanups.forEach((cleanup) => cleanup());
    };
  });
  return <div ref={surfaceRef} style={{ display: "contents" }}>{children}</div>;
}

export function Dialog({ open, onClose, children, fullWidth, maxWidth = "sm", fullScreen, slotProps, sx, ...props }: { open?: boolean; onClose?: () => void; children?: ReactNode; fullWidth?: boolean; maxWidth?: "xs" | "sm" | "md" | "lg" | "xl" | false; fullScreen?: boolean; slotProps?: { paper?: { sx?: SxProps } }; sx?: SxProps } & Record<string, unknown>) {
  const titleId = useId();
  const theme = useTheme();
  const ariaLabel = typeof props["aria-label"] === "string" ? props["aria-label"] : undefined;
  const ariaLabelledBy = typeof props["aria-labelledby"] === "string" ? props["aria-labelledby"] : undefined;
  const width = fullScreen ? "100vw" : maxWidth === "xs" ? 360 : maxWidth === "sm" ? 560 : maxWidth === "md" ? 760 : maxWidth === "lg" ? 1040 : 1280;
  return <DialogContext.Provider value={{ titleId }}><AntModal {...(props as ComponentProps<typeof AntModal>)} open={open} onCancel={onClose} destroyOnHidden footer={null} className="bk-dialog" width={fullWidth ? width : undefined} centered={!fullScreen} transitionName="" maskTransitionName="" modalRender={(node) => <NoCompactStyle><DialogA11yBridge titleId={titleId} ariaLabel={ariaLabel} ariaLabelledBy={ariaLabelledBy}>{node}</DialogA11yBridge></NoCompactStyle>} classNames={{ container: sxClassName({ bgcolor: "var(--color-surface)", ...flattenSx(sx, theme), ...flattenSx(slotProps?.paper?.sx, theme) }, theme) }} styles={{ container: { padding: 0, borderRadius: "var(--radius-xl)" }, body: { overflow: "auto", padding: 0 } } as Record<string, CSSProperties>}>{children}</AntModal></DialogContext.Provider>;
}

export function DialogTitle({ sx, className, children, ...props }: BoxProps) {
  const { titleId } = useContext(DialogContext);
  return <Typography component="h2" id={titleId} data-bk-dialog-title="true" variant="h5" sx={sx} className={mergeClassNames("bk-dialog-title", className)} {...props}>{children}</Typography>;
}

export function DialogContent({ sx, className, children, dividers, ...props }: BoxProps & { dividers?: boolean }) {
  return <Box {...props} data-dividers={dividers ? "true" : undefined} sx={{ ...(dividers ? { borderTop: "1px solid var(--color-border)", borderBottom: "1px solid var(--color-border)" } : {}), ...flattenSx(sx, useTheme()) }} className={mergeClassNames("bk-dialog-content", className)}>{children}</Box>;
}

export function DialogActions({ sx, className, children, ...props }: BoxProps) {
  return <Stack {...props} direction="row" sx={{ minWidth: 0, flexWrap: "wrap", justifyContent: "flex-end", alignItems: "center", gap: 1, ...flattenSx(sx, useTheme()) }} className={mergeClassNames("bk-dialog-actions", className)}>{children}</Stack>;
}
