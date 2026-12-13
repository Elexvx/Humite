// 仅在服务端明确未初始化后显示创建表单；状态未知或失败时不尝试创建站点所有者。
// Shows owner creation only after explicit uninitialized status; unknown or failed checks do not trigger setup.
import { PasswordCreationFields, usePasswordPolicy, useRevalidateErroredFields } from "../auth/password-policy";
import { Alert } from "@/ui/feedback";
import { Button } from "@/ui/buttons";
import { CircularProgress } from "@/ui/feedback";
import { Stack } from "@/ui/primitives";
import { Form, Input } from "@/ui/antd";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Navigate, useNavigate } from "react-router-dom";
import { useAuth } from "../auth/AuthContext";
import { setupStatusQueryKey, setupStatusQueryOptions } from "../auth/setup-status";
import { AuthFrame } from "../components/AuthFrame";
import { useI18n } from "../i18n/I18nContext";
import type { MessageKey } from "../i18n/messages";
import { tokens } from "../theme/tokens";

type SetupError =
  | { kind: "key"; key: MessageKey }
  | { kind: "raw"; message: string }
  | null;

function SetupForm() {
  const { locale, t } = useI18n();
  const passwordPolicy = usePasswordPolicy();
  const { setupOwner } = useAuth();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [formInstance] = Form.useForm();
  const [error, setError] = useState<SetupError>(null);
  const [loading, setLoading] = useState(false);

  useRevalidateErroredFields(formInstance, locale);

  const submit = async (form: { username: string; displayName: string; password: string; confirmPassword: string }) => {
    setLoading(true);
    setError(null);
    try {
      await setupOwner({ username: form.username.trim(), displayName: form.displayName.trim(), password: form.password });
      queryClient.setQueryData(setupStatusQueryKey, { initialized: true });
      navigate("/library", { replace: true });
    } catch (reason) {
      setError(reason instanceof Error && reason.message ? { kind: "raw", message: reason.message } : { kind: "key", key: "auth.setup.failed" });
    } finally {
      setLoading(false);
    }
  };

  const errorMessage = !error ? "" : error.kind === "raw" ? error.message : t(error.key);

  return (
    <Form form={formInstance} name="setup" layout="vertical" autoComplete="off" noValidate onFinish={submit} requiredMark validateTrigger="onBlur">
      <Form.Item label={t("auth.setup.nickname")} name="displayName" rules={[{ required: true, whitespace: true, message: t("auth.setup.nicknameRequired") }]}>
        <Input autoComplete="off" />
      </Form.Item>
      <Form.Item label={t("auth.setup.username")} name="username" rules={[{ required: true, whitespace: true, message: t("auth.setup.usernameRequired") }]}>
        <Input autoComplete="off" />
      </Form.Item>
      <PasswordCreationFields
        policy={passwordPolicy}
        passwordLabel={t("auth.setup.password")}
        confirmLabel={t("auth.setup.confirmPassword")}
        emptyPasswordMessage={t("auth.setup.passwordRequiredAndPolicy")}
        unmetPasswordMessage={t("auth.setup.passwordRequirementsNotMet")}
        confirmRequiredMessage={t("auth.setup.confirmPasswordRequired")}
        mismatchMessage={t("auth.setup.passwordMismatch")}
      />
      <Stack spacing={2}>
        {errorMessage && <Alert severity="error">{errorMessage}</Alert>}
        <Button type="submit" variant="contained" size="large" disabled={loading} sx={{ width: { xs: "100%", sm: "auto" } }}>{loading ? t("auth.setup.submitting") : t("auth.setup.submit")}</Button>
      </Stack>
    </Form>
  );
}

export function SetupPage() {
  const { t } = useI18n();
  const { user } = useAuth();
  const setupStatus = useQuery(setupStatusQueryOptions);

  if (setupStatus.isPending) {
    return (
      <AuthFrame title={t("auth.setup.checkingTitle")} setupLocked>
        <Stack sx={{ alignItems: "center", py: 4 }}><CircularProgress size={tokens.spacing[8]} /></Stack>
      </AuthFrame>
    );
  }

  if (setupStatus.isError) {
    return (
      <AuthFrame title={t("auth.setup.statusErrorTitle")} setupLocked>
        <Alert severity="error">{t("auth.setup.statusErrorMessage")}</Alert>
        <Stack direction={{ xs: "column", sm: "row" }} spacing={2} sx={{ mt: 3 }}>
          <Button variant="contained" onClick={() => void setupStatus.refetch()} sx={{ width: { xs: "100%", sm: "auto" } }}>{t("common.retry")}</Button>
        </Stack>
      </AuthFrame>
    );
  }

  if (setupStatus.data.initialized) return <Navigate to={user ? "/library/all" : "/login"} replace />;

  return (
    <AuthFrame title={t("auth.setup.title")} setupLocked>
      <SetupForm />
    </AuthFrame>
  );
}
