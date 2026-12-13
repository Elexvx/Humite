// 站点所有者配置运行时高级参数，自动保存并同步 3D 虚拟书库开关与上传限制缓存。
// Owner edits persisted runtime advanced settings, auto-saving and syncing virtual-library and upload-limit caches.
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { api, type AdvancedSettings, type SiteSettings } from "../api/client";
import { usePermissions } from "../auth/permissions";
import { SectionHeader } from "../components/PageHeader";
import { AutoSaveError, useAutoSaveForm } from "../hooks/useAutoSaveForm";
import { useI18n } from "../i18n/I18nContext";
import type { MessageKey } from "../i18n/messages";
import type { TranslationParams } from "../i18n/types";
import { Skeleton } from "../ui/antd";
import { Alert } from "../ui/feedback";
import { Switch, TextField } from "../ui/forms";
import { Stack, Typography } from "../ui/primitives";
import "./settings-page.css";

const BYTES_PER_MB = 1024 * 1024;

interface AdvancedSettingsFormState {
  virtualLibraryEnabled: boolean;
  uploadMaxFileSizeMb: string;
  uploadMaxBatchFiles: string;
  uploadRetentionHours: string;
  uploadMaxCoverSizeMb: string;
  fontMaxFileSizeMb: string;
  recycleBinRetentionDays: string;
  fileVersionsRetentionDays: string;
  updatesManifestUrl: string;
}

function toFormState(data: AdvancedSettings): AdvancedSettingsFormState {
  return {
    virtualLibraryEnabled: data.virtualLibraryEnabled,
    uploadMaxFileSizeMb: String(Math.max(1, Math.round(data.uploadMaxFileSizeBytes / BYTES_PER_MB))),
    uploadMaxBatchFiles: String(data.uploadMaxBatchFiles),
    uploadRetentionHours: String(data.uploadRetentionHours),
    uploadMaxCoverSizeMb: String(Math.max(1, Math.round(data.uploadMaxCoverSizeBytes / BYTES_PER_MB))),
    fontMaxFileSizeMb: String(Math.max(1, Math.round(data.fontMaxFileSizeBytes / BYTES_PER_MB))),
    recycleBinRetentionDays: String(data.recycleBinRetentionDays),
    fileVersionsRetentionDays: String(data.fileVersionsRetentionDays),
    updatesManifestUrl: data.updatesManifestUrl,
  };
}

function parseIntInRange(raw: string, min: number, max: number): number | null {
  const trimmed = raw.trim();
  if (!/^\d+$/.test(trimmed)) return null;
  const value = Number(trimmed);
  if (!Number.isSafeInteger(value) || value < min || value > max) return null;
  return value;
}

function validateAdvancedForm(
  form: AdvancedSettingsFormState,
  t: (key: MessageKey, params?: TranslationParams) => string,
): string {
  if (parseIntInRange(form.uploadMaxFileSizeMb, 1, 102400) === null) {
    return t("settings.advanced.validation.uploadMaxFileSizeMb");
  }
  if (parseIntInRange(form.uploadMaxBatchFiles, 1, 500) === null) {
    return t("settings.advanced.validation.uploadMaxBatchFiles");
  }
  if (parseIntInRange(form.uploadRetentionHours, 1, 720) === null) {
    return t("settings.advanced.validation.uploadRetentionHours");
  }
  if (parseIntInRange(form.uploadMaxCoverSizeMb, 1, 100) === null) {
    return t("settings.advanced.validation.uploadMaxCoverSizeMb");
  }
  if (parseIntInRange(form.fontMaxFileSizeMb, 1, 200) === null) {
    return t("settings.advanced.validation.fontMaxFileSizeMb");
  }
  if (parseIntInRange(form.recycleBinRetentionDays, 1, 3650) === null) {
    return t("settings.advanced.validation.recycleBinRetentionDays");
  }
  if (parseIntInRange(form.fileVersionsRetentionDays, 1, 3650) === null) {
    return t("settings.advanced.validation.fileVersionsRetentionDays");
  }
  const url = form.updatesManifestUrl.trim();
  if (url) {
    try {
      const parsed = new URL(url);
      const validScheme = parsed.protocol === "https:" || parsed.protocol === "http:";
      if (!validScheme || parsed.username || parsed.password) {
        return t("settings.advanced.validation.updatesManifestUrl");
      }
    } catch {
      return t("settings.advanced.validation.updatesManifestUrl");
    }
  }
  return "";
}

function toPayload(form: AdvancedSettingsFormState): AdvancedSettings {
  return {
    virtualLibraryEnabled: form.virtualLibraryEnabled,
    uploadMaxFileSizeBytes: Number(form.uploadMaxFileSizeMb.trim()) * BYTES_PER_MB,
    uploadMaxBatchFiles: Number(form.uploadMaxBatchFiles.trim()),
    uploadRetentionHours: Number(form.uploadRetentionHours.trim()),
    uploadMaxCoverSizeBytes: Number(form.uploadMaxCoverSizeMb.trim()) * BYTES_PER_MB,
    fontMaxFileSizeBytes: Number(form.fontMaxFileSizeMb.trim()) * BYTES_PER_MB,
    recycleBinRetentionDays: Number(form.recycleBinRetentionDays.trim()),
    fileVersionsRetentionDays: Number(form.fileVersionsRetentionDays.trim()),
    updatesManifestUrl: form.updatesManifestUrl.trim(),
  };
}

export function AdvancedSettingsPage() {
  const { can } = usePermissions();
  const { t } = useI18n();
  const client = useQueryClient();
  const query = useQuery({
    queryKey: ["advanced-settings"],
    queryFn: ({ signal }) => api.advancedSettings(signal),
  });

  if (query.isPending) return <Skeleton active />;
  if (query.isError || !query.data) return <Alert severity="error">{t("settings.advanced.loadError")}</Alert>;

  return (
    <AdvancedSettingsForm
      initial={toFormState(query.data)}
      canEdit={can("settings.advanced.edit")}
      onSaved={(saved) => {
        client.setQueryData(["advanced-settings"], saved);
        client.setQueryData<SiteSettings>(["site-settings"], (prev) =>
          prev ? { ...prev, virtualLibraryEnabled: saved.virtualLibraryEnabled } : prev,
        );
        void client.invalidateQueries({ queryKey: ["book-upload-limits"] });
      }}
    />
  );
}

function AdvancedSettingsForm({
  initial,
  canEdit,
  onSaved,
}: {
  initial: AdvancedSettingsFormState;
  canEdit: boolean;
  onSaved: (result: AdvancedSettings) => void;
}) {
  const { t } = useI18n();
  const { form, error, statusNode, update, handleBlur } = useAutoSaveForm<AdvancedSettingsFormState, AdvancedSettings>({
    initial,
    canEdit,
    validate: (current) => validateAdvancedForm(current, t),
    save: (current) => api.saveAdvancedSettings(toPayload(current)),
    mapSaved: (saved) => toFormState(saved),
    onSaved,
    errorFallback: t("settings.advanced.saveError"),
  });

  const numberField = (
    key: Exclude<keyof AdvancedSettingsFormState, "virtualLibraryEnabled" | "updatesManifestUrl">,
    label: string,
    helper: string,
    min: number,
    max: number,
  ) => {
    const valid = parseIntInRange(form[key], min, max) !== null;
    return (
      <TextField
        type="number"
        label={label}
        value={form[key]}
        disabled={!canEdit}
        error={!valid}
        onChange={(e) => update((prev) => ({ ...prev, [key]: e.target.value }))}
        onBlur={handleBlur}
        helperText={helper}
        slotProps={{ htmlInput: { min, max, step: 1 } }}
      />
    );
  };

  return (
    <Stack className="bk-settings-stack">
      <AutoSaveError error={error} />
      <Stack className="bk-settings-card" spacing={2}>
        <SectionHeader title={t("settings.advanced.featuresTitle")} action={statusNode} />
        <div className="bk-settings-toggle-list">
          <div className="bk-settings-toggle-row">
            <Stack spacing={0.25} sx={{ minWidth: 0 }}>
              <Typography sx={{ minWidth: 0 }}>{t("settings.advanced.virtualLibraryEnabled")}</Typography>
              <Typography variant="caption" color="text.secondary">
                {t("settings.advanced.virtualLibraryHelper")}
              </Typography>
            </Stack>
            <Switch
              checked={form.virtualLibraryEnabled}
              disabled={!canEdit}
              sx={{ flexShrink: 0 }}
              slotProps={{ input: { "aria-label": t("settings.advanced.virtualLibraryEnabled") } }}
              onChange={(_, checked) => update((prev) => ({ ...prev, virtualLibraryEnabled: checked }), { immediate: true })}
            />
          </div>
        </div>
      </Stack>

      <Stack className="bk-settings-card" spacing={2}>
        <SectionHeader title={t("settings.advanced.uploadTitle")} />
        <div className="bk-settings-field-grid">
          {numberField(
            "uploadMaxFileSizeMb",
            t("settings.advanced.uploadMaxFileSizeMb"),
            t("settings.advanced.uploadMaxFileSizeMbHelper"),
            1,
            102400,
          )}
          {numberField(
            "uploadMaxBatchFiles",
            t("settings.advanced.uploadMaxBatchFiles"),
            t("settings.advanced.uploadMaxBatchFilesHelper"),
            1,
            500,
          )}
          {numberField(
            "uploadRetentionHours",
            t("settings.advanced.uploadRetentionHours"),
            t("settings.advanced.uploadRetentionHoursHelper"),
            1,
            720,
          )}
          {numberField(
            "uploadMaxCoverSizeMb",
            t("settings.advanced.uploadMaxCoverSizeMb"),
            t("settings.advanced.uploadMaxCoverSizeMbHelper"),
            1,
            100,
          )}
          {numberField(
            "fontMaxFileSizeMb",
            t("settings.advanced.fontMaxFileSizeMb"),
            t("settings.advanced.fontMaxFileSizeMbHelper"),
            1,
            200,
          )}
        </div>
      </Stack>

      <Stack className="bk-settings-card" spacing={2}>
        <SectionHeader title={t("settings.advanced.retentionAndUpdateTitle")} />
        <div className="bk-settings-field-grid">
          {numberField(
            "recycleBinRetentionDays",
            t("settings.advanced.recycleBinRetentionDays"),
            t("settings.advanced.recycleBinRetentionDaysHelper"),
            1,
            3650,
          )}
          {numberField(
            "fileVersionsRetentionDays",
            t("settings.advanced.fileVersionsRetentionDays"),
            t("settings.advanced.fileVersionsRetentionDaysHelper"),
            1,
            3650,
          )}
          <TextField
            className="bk-settings-field-full"
            label={t("settings.advanced.updatesManifestUrl")}
            value={form.updatesManifestUrl}
            disabled={!canEdit}
            onChange={(e) => update((prev) => ({ ...prev, updatesManifestUrl: e.target.value }))}
            onBlur={handleBlur}
            helperText={t("settings.advanced.updatesManifestUrlHelper")}
            slotProps={{ htmlInput: { maxLength: 500 } }}
          />
        </div>
      </Stack>
    </Stack>
  );
}
