import type { ReactNode } from "react";
import { useSearchParams } from "react-router-dom";
import { useAuth } from "../auth/AuthContext";
import { useI18n } from "../i18n/I18nContext";
import { FormControl, InputLabel, MenuItem, Stack } from "../ui/primitives";
import { Select } from "../ui/forms";
import { tokens } from "../theme/tokens";
import { PageHeader } from "./PageHeader";

// Public and signed-in catalogs share one entry and header without sharing private data.
export function LibraryPageHeader({ action }: { action?: ReactNode }) {
  const { t } = useI18n();
  return <PageHeader title={t("catalog.header.title")} action={action} />;
}

export function LibraryScopeFilter({ showLabel = false, fullWidth = false }: { showLabel?: boolean; fullWidth?: boolean }) {
  const { user } = useAuth();
  const { t } = useI18n();
  const [params, setParams] = useSearchParams();
  if (!user) return null;
  const select = (
    <Select
      id="catalog-scope"
      label={t("catalog.header.scopeLabel")}
      value={params.get("scope") === "public" ? "public" : "all"}
      sx={fullWidth ? { width: "100%" } : undefined}
      onChange={(event: { target: { value: string } }) => {
        setParams(previous => {
          const next = new URLSearchParams(previous);
          if (event.target.value === "public") next.set("scope", "public");
          else next.delete("scope");
          return next;
        });
      }}
    >
      <MenuItem value="all">{t("catalog.header.scopeAll")}</MenuItem>
      <MenuItem value="public">{t("catalog.header.scopePublic")}</MenuItem>
    </Select>
  );
  if (showLabel) {
    return (
      <Stack spacing={1} sx={{ minWidth: 0, width: fullWidth ? "100%" : undefined }}>
        <InputLabel htmlFor="catalog-scope">{t("catalog.header.scopeLabel")}</InputLabel>
        {select}
      </Stack>
    );
  }
  return <FormControl sx={{ minWidth: tokens.spacing[20] * 2, flex: { xs: "1 1 0", sm: "0 0 auto" }, width: fullWidth ? "100%" : undefined }}>
    {select}
  </FormControl>;
}
