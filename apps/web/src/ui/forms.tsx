// 将旧表单调用约定适配至 Ant Design，保留输入值和事件由调用方控制。
// Adapts legacy form contracts to Ant Design while callers retain control of values and events.
import AntCheckbox from "antd/es/checkbox";
import AntInput from "antd/es/input";
import AntRadio from "antd/es/radio";
import AntRate from "antd/es/rate";
import AntSelect from "antd/es/select";
import AntSlider from "antd/es/slider";
import AntSwitch from "antd/es/switch";
import AntSpaceCompact from "antd/es/space/Compact";
import type { ChangeEvent, ComponentProps, ReactNode } from "react";
import { Children, isValidElement, useId } from "react";
import { mergeClassNames, sxClassName, useTheme, type BoxProps, type SxProps } from "./primitives";

/** Joins a field and its contextual action through Ant Design's compact control context. */
export function InputActionGroup({ children }: { children: ReactNode }) {
  return <AntSpaceCompact block className="bk-input-action-group" style={{ width: "100%", alignItems: "flex-start" }}>{children}</AntSpaceCompact>;
}

export function TextField({ label, helperText, error, multiline, resizable = true, minRows, maxRows, type, value, defaultValue, onChange, sx, className, slotProps, InputProps, placeholder, fullWidth, size: _size, variant: _variant, startAdornment: _startAdornment, ...props }: Omit<BoxProps, "onChange" | "size"> & {
  label?: ReactNode;
  helperText?: ReactNode;
  error?: boolean;
  multiline?: boolean;
  resizable?: boolean;
  minRows?: number;
  maxRows?: number;
  size?: string;
  variant?: string;
  startAdornment?: ReactNode;
  sx?: SxProps;
  fullWidth?: boolean;
  slotProps?: { input?: Record<string, unknown>; htmlInput?: Record<string, unknown> };
  InputProps?: Record<string, unknown>;
  onChange?: (event: ChangeEvent<HTMLInputElement & HTMLTextAreaElement>) => void;
}) {
  const generatedId = useId();
  const slotInput = (slotProps?.input ?? {}) as { startAdornment?: ReactNode; endAdornment?: ReactNode; readOnly?: boolean } & Record<string, unknown>;
  const { startAdornment: slotStartAdornment, endAdornment: slotEndAdornment, ...slotInputProps } = slotInput;
  const inputProps = { ...(slotProps?.htmlInput ?? {}), ...slotInputProps };
  const id = (typeof inputProps.id === "string" && inputProps.id) || (typeof props.id === "string" && props.id) || generatedId;
  const helperId = helperText ? `${id}-helper` : undefined;
  const existingDescribedBy = (inputProps["aria-describedby"] ?? props["aria-describedby"]) as string | undefined;
  const describedBy = [existingDescribedBy, helperId].filter(Boolean).join(" ") || undefined;
  const prefix = slotStartAdornment ?? (InputProps as { startAdornment?: ReactNode } | undefined)?.startAdornment;
  const suffix = slotEndAdornment ?? (InputProps as { endAdornment?: ReactNode } | undefined)?.endAdornment;
  const common = {
    ...props,
    id,
    value,
    defaultValue,
    onChange,
    type,
    placeholder,
    required: props.required,
    autoFocus: props.autoFocus,
    autoComplete: props.autoComplete,
    disabled: props.disabled,
    readOnly: Boolean(slotInput.readOnly),
    "aria-label": props["aria-label"] ?? (typeof label === "string" ? label : undefined),
    "aria-invalid": Boolean(error),
    ...inputProps,
    ...(describedBy ? { "aria-describedby": describedBy } : {}),
    prefix,
    suffix,
    className: "bk-field-control",
    size: "middle",
  };
  const canAutoSize = !resizable;
  const control = multiline
    ? <AntInput.TextArea {...(common as unknown as ComponentProps<typeof AntInput.TextArea>)} autoSize={canAutoSize ? { minRows, maxRows } : false}
        rows={canAutoSize ? undefined : minRows} style={resizable ? { resize: props.disabled ? "none" : "vertical", height: minRows === 1 ? "var(--layout-control-height)" : undefined, maxWidth: "100%" } : { resize: "none", maxWidth: "100%" }} />
    : type === "password"
      ? <AntInput.Password {...(common as unknown as ComponentProps<typeof AntInput.Password>)} visibilityToggle={suffix ? false : undefined} />
      : <AntInput {...(common as unknown as ComponentProps<typeof AntInput>)} />;
  const fieldClassName = mergeClassNames("bk-field", fullWidth && "bk-field-full", error && "bk-field-error", sxClassName(sx, useTheme()), className);
  return <div className={fieldClassName}>{label && <label htmlFor={id} className="bk-field-label">{label}{props.required ? " *" : ""}</label>}{control}{helperText && <span id={helperId} className="bk-field-helper">{helperText}</span>}</div>;
}


export function Select({ value, defaultValue, onChange, label, children, sx, className, startAdornment, labelId, size: _size, ...props }: Omit<BoxProps, "onChange" | "size"> & {
  label?: ReactNode;
  startAdornment?: ReactNode;
  size?: string;
  onChange?: (event: { target: { value: string } }) => void;
  labelId?: string;
}) {
  const options = Children.toArray(children).flatMap((child) => {
    if (!isValidElement(child)) return [];
    const item = child.props as { value?: string; children?: ReactNode; disabled?: boolean };
    return item.value === undefined ? [] : [{ value: item.value, label: item.children, disabled: item.disabled }];
  });
  const selectRest = props as unknown as Omit<ComponentProps<typeof AntSelect>, "value" | "defaultValue" | "options" | "onChange" | "size">;
  return <AntSelect {...selectRest} size="middle" value={value} defaultValue={defaultValue} aria-labelledby={(props["aria-labelledby"] as string | undefined) ?? labelId} aria-label={(props["aria-label"] as string | undefined) ?? (typeof label === "string" ? label : undefined)} options={options} prefix={startAdornment} className={mergeClassNames("bk-select", sxClassName(sx, useTheme()), className)} onChange={(nextValue) => onChange?.({ target: { value: String(nextValue ?? "") } })} />;
}

export function Checkbox({ checked, defaultChecked, indeterminate, onChange, sx, className, slotProps, ...props }: Omit<BoxProps, "onChange"> & {
  indeterminate?: boolean;
  slotProps?: { input?: Record<string, unknown> };
  onChange?: (event: ChangeEvent<HTMLInputElement> & import("antd/es/checkbox").CheckboxChangeEvent) => void;
}) {
  const checkboxRest = props as unknown as Omit<ComponentProps<typeof AntCheckbox>, "checked" | "defaultChecked" | "indeterminate" | "onChange">;
  return <AntCheckbox {...checkboxRest} checked={checked} defaultChecked={defaultChecked} indeterminate={indeterminate} onChange={onChange as ComponentProps<typeof AntCheckbox>["onChange"]} {...(slotProps?.input ?? {})} className={mergeClassNames("bk-checkbox", sxClassName(sx, useTheme()), className)} />;
}

export function Radio({ checked, value, sx, className, slotProps, ...props }: Omit<BoxProps, "onChange"> & {
  slotProps?: { input?: Record<string, unknown> };
  onChange?: ComponentProps<typeof AntRadio>["onChange"];
}) {
  const radioRest = props as unknown as Omit<ComponentProps<typeof AntRadio>, "checked" | "value">;
  return <AntRadio {...radioRest} value={value} checked={checked} {...(slotProps?.input ?? {})} className={mergeClassNames("bk-radio", sxClassName(sx, useTheme()), className)} />;
}


export function Switch({ checked, defaultChecked, onChange, sx, className, slotProps, ...props }: Omit<BoxProps, "onChange"> & {
  slotProps?: { input?: Record<string, unknown> };
  onChange?: (event: ChangeEvent<HTMLInputElement>, checked: boolean) => void;
}) {
  const switchRest = props as unknown as Omit<ComponentProps<typeof AntSwitch>, "checked" | "defaultChecked" | "onChange">;
  return <AntSwitch {...switchRest} checked={checked} defaultChecked={defaultChecked} onChange={(next: boolean, event) => {
    const evtRecord = (event as unknown as { target?: Record<string, unknown> } | undefined) ?? {};
    const synthetic = { ...evtRecord, target: { ...(evtRecord.target ?? {}), checked: next } } as unknown as ChangeEvent<HTMLInputElement>;
    onChange?.(synthetic, next);
  }} {...(slotProps?.input ?? {})} className={mergeClassNames("bk-switch", sxClassName(sx, useTheme()), className)} />;
}

export function Slider({ value, defaultValue, onChange, valueLabelDisplay: _valueLabelDisplay, sx, className, ...props }: Omit<BoxProps, "value" | "defaultValue" | "onChange"> & {
  value?: number | number[];
  defaultValue?: number | number[];
  min?: number;
  max?: number;
  step?: number | null;
  valueLabelDisplay?: string;
  marks?: ComponentProps<typeof AntSlider>["marks"];
  onChange?: (event: unknown, value: number | number[]) => void;
}) {
  const sliderClass = mergeClassNames("bk-slider", sxClassName(sx, useTheme()), className);
  if (Array.isArray(value) || Array.isArray(defaultValue)) {
    const rangeRest = props as unknown as Omit<import("antd/es/slider").SliderRangeProps, "range" | "value" | "defaultValue" | "onChange">;
    return <AntSlider {...rangeRest} range value={value as [number, number] | undefined} defaultValue={defaultValue as [number, number] | undefined} onChange={(nextValue) => onChange?.(undefined, nextValue)} className={sliderClass} />;
  }
  const singleRest = props as unknown as Omit<import("antd/es/slider").SliderSingleProps, "range" | "value" | "defaultValue" | "onChange">;
  return <AntSlider {...singleRest} value={value} defaultValue={defaultValue} onChange={(nextValue) => onChange?.(undefined, nextValue)} className={sliderClass} />;
}

export function Rate({ value, defaultValue, onChange, disabled, allowClear = true, count = 5, sx, className, ...props }: Omit<BoxProps, "value" | "defaultValue" | "onChange"> & {
  value?: number;
  defaultValue?: number;
  onChange?: (value: number) => void;
  disabled?: boolean;
  allowClear?: boolean;
  count?: number;
}) {
  const rateRest = props as unknown as Omit<ComponentProps<typeof AntRate>, "value" | "defaultValue" | "onChange">;
  return <AntRate {...rateRest} value={value} defaultValue={defaultValue} onChange={onChange} disabled={disabled} allowClear={allowClear} count={count} className={mergeClassNames("bk-rate", sxClassName(sx, useTheme()), className)} />;
}
