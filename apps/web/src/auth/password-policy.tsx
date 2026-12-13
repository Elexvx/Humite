// 把服务端密码规则转为即时提示；客户端通过不替代提交时服务端校验。
// Turns server password policy into immediate feedback; client validation does not replace server checks.
import { useQuery } from "@tanstack/react-query";
import type { FormInstance } from "antd/es/form";
import { useEffect, useState } from "react";
import { api, type PasswordPolicy } from "../api/client";
import { useI18n } from "../i18n/I18nContext";
import { translate } from "../i18n/messages";
import { DEFAULT_LOCALE, type AppLocale } from "../i18n/types";
import { Form, Input } from "../ui/antd";
import { Stack, Typography } from "../ui/primitives";
import { Button } from "../ui/buttons";
export const MAX_PASSWORD_LENGTH = 64;

export function passwordRequirements(policy: PasswordPolicy, value: string, locale: AppLocale = DEFAULT_LOCALE) {
 return [
  {label:translate(locale,"auth.passwordPolicy.rules.minLength",{min:policy.minLength,max:MAX_PASSWORD_LENGTH}),met:value.length>=policy.minLength && value.length<=MAX_PASSWORD_LENGTH},
  {label:translate(locale,"auth.passwordPolicy.rules.notBlankOnly"),met:value.trim().length>0},
  ...(policy.requireUppercase?[{label:translate(locale,"auth.passwordPolicy.rules.uppercase"),met:/[A-Z]/.test(value)}]:[]),
  ...(policy.requireLowercase?[{label:translate(locale,"auth.passwordPolicy.rules.lowercase"),met:/[a-z]/.test(value)}]:[]),
  ...(policy.requireDigit?[{label:translate(locale,"auth.passwordPolicy.rules.digit"),met:/[0-9]/.test(value)}]:[]),
  ...(policy.requireSpecial?[{label:translate(locale,"auth.passwordPolicy.rules.special"),met:/[\x21-\x2f\x3a-\x40\x5b-\x60\x7b-\x7e]/.test(value)}]:[]),
 ];
}
export function usePasswordPolicy() {
 return useQuery({queryKey:["password-policy"],queryFn:api.passwordPolicy,staleTime:0,refetchOnWindowFocus:true});
}
export function PasswordRequirements({policy,value,inline=false}:{policy:ReturnType<typeof usePasswordPolicy>;value:string;inline?:boolean}) {
 const { locale, t } = useI18n();
 if(policy.isPending) return <Typography role="status" variant="body2">{t("auth.passwordPolicy.loading")}</Typography>;
 if(policy.isError) return <Stack spacing={1}><Typography color="error.main">{t("auth.passwordPolicy.loadError")}</Typography><Button onClick={()=>policy.refetch()}>{t("common.retry")}</Button></Stack>;
 return <Stack direction={inline ? "row" : "column"} spacing={1} sx={inline ? { flexWrap: "wrap" } : undefined} role="status" aria-label={t("auth.passwordPolicy.ariaLabel")}>{passwordRequirements(policy.data,value,locale).map(rule=><Typography key={rule.label} variant="body2" color={value ? rule.met?"success.main":"error.main":"text.secondary"}>{value ? rule.met?"✓ ":t("auth.passwordPolicy.unmetPrefix"):""}{rule.label}</Typography>)}</Stack>;
}

/** Re-validates currently errored Ant Form fields when the active UI locale changes. */
export function useRevalidateErroredFields(form: FormInstance, locale: AppLocale) {
  useEffect(() => {
    const errored = form
      .getFieldsError()
      .filter((field) => field.errors.length > 0)
      .map((field) => field.name);
    if (errored.length > 0) {
      void form.validateFields(errored).catch(() => undefined);
    }
  }, [locale, form]);
}

export interface PasswordCreationFieldsProps {
  policy: ReturnType<typeof usePasswordPolicy>;
  passwordName?: string;
  confirmName?: string;
  passwordLabel: string;
  confirmLabel: string;
  emptyPasswordMessage: string;
  unmetPasswordMessage: string;
  confirmRequiredMessage: string;
  mismatchMessage: string;
  separateRequiredRule?: boolean;
}

/** Shared password + live policy requirements + confirmation field group for Ant forms. */
export function PasswordCreationFields({
  policy,
  passwordName = "password",
  confirmName = "confirmPassword",
  passwordLabel,
  confirmLabel,
  emptyPasswordMessage,
  unmetPasswordMessage,
  confirmRequiredMessage,
  mismatchMessage,
  separateRequiredRule = false,
}: PasswordCreationFieldsProps) {
  const { locale } = useI18n();
  const [passwordValue, setPasswordValue] = useState("");
  const policySatisfied = (value: string) =>
    Boolean(
      policy.data &&
      !policy.isError &&
      passwordRequirements(policy.data, value, locale).every((rule) => rule.met),
    );

  const passwordRules = separateRequiredRule
    ? [
        { required: true, message: emptyPasswordMessage },
        {
          validator: (_: unknown, value: string) =>
            !value || policySatisfied(value)
              ? Promise.resolve()
              : Promise.reject(new Error(unmetPasswordMessage)),
        },
      ]
    : [
        {
          validator: (_: unknown, value: string) => {
            if (!value) return Promise.reject(new Error(emptyPasswordMessage));
            return policySatisfied(value)
              ? Promise.resolve()
              : Promise.reject(new Error(unmetPasswordMessage));
          },
        },
      ];

  return (
    <>
      <Form.Item
        label={passwordLabel}
        name={passwordName}
        required={!separateRequiredRule}
        rules={passwordRules}
      >
        <Input.Password autoComplete="new-password" onChange={(event) => setPasswordValue(event.target.value)} />
      </Form.Item>
      <PasswordRequirements policy={policy} value={passwordValue} />
      <Form.Item
        label={confirmLabel}
        name={confirmName}
        style={{ marginTop: 16 }}
        dependencies={[passwordName]}
        rules={[
          { required: true, message: confirmRequiredMessage },
          ({ getFieldValue }) => ({
            validator(_, value) {
              return !value || getFieldValue(passwordName) === value
                ? Promise.resolve()
                : Promise.reject(new Error(mismatchMessage));
            },
          }),
        ]}
      >
        <Input.Password autoComplete="new-password" />
      </Form.Item>
    </>
  );
}
