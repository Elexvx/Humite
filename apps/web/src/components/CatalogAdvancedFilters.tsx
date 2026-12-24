import { lazy, Suspense } from "react";
const ThemaSubjectField = lazy(() => import("./ThemaSubjectField").then(module => ({ default: module.ThemaSubjectField })));
import { Skeleton } from "@/ui/antd";
import { Button } from "@/ui/buttons";
import { Select } from "@/ui/forms";
import { TuneRounded } from "@/ui/icons";
import { Box, InputLabel, MenuItem, Stack } from "@/ui/primitives";
import { useCatalogFilterParams } from "../hooks/useCatalogFilterParams";
import { useI18n } from "../i18n/I18nContext";
import { tokens } from "../theme/tokens";
import { LibraryScopeFilter } from "./LibraryPageHeader";

export interface CatalogSelectControl {
  id: string;
  label: string;
  value: string;
  options: { value: string; label: string }[];
  onChange: (value: string) => void;
}

export function CatalogSubjectFilterField() {
  const { subjectCode, updateParam } = useCatalogFilterParams();
  return (
    <Suspense fallback={<Skeleton active title={false} paragraph={{ rows: 1 }} />}>
      <ThemaSubjectField filter value={subjectCode ? [subjectCode] : []} onChange={codes => updateParam("subject", codes[0] ?? "")} />
    </Suspense>
  );
}

function CatalogSelectField({ control }: { control: CatalogSelectControl }) {
  return (
    <Stack spacing={1} sx={{ minWidth: 0 }}>
      <InputLabel htmlFor={control.id}>{control.label}</InputLabel>
      <Select
        id={control.id}
        label={control.label}
        value={control.value}
        sx={{ width: "100%" }}
        onChange={(event: { target: { value: string } }) => control.onChange(event.target.value)}
      >
        {control.options.map((option) => (
          <MenuItem key={option.value} value={option.value}>{option.label}</MenuItem>
        ))}
      </Select>
    </Stack>
  );
}

export function CatalogAdvancedFilterToggle({ badgeCount = 0 }: { badgeCount?: number }) {
  const { t } = useI18n();
  const { expanded, updateParam } = useCatalogFilterParams();
  return (
    <Button
      variant="outlined"
      startIcon={<TuneRounded fontSize="small" />}
      aria-expanded={expanded}
      aria-controls="catalog-advanced-filters"
      onClick={() => updateParam("advanced", expanded ? "0" : "1")}
      sx={{ whiteSpace: "nowrap" }}
    >
      {badgeCount > 0 ? t("catalog.filters.buttonWithCount", { count: badgeCount }) : t("catalog.filters.button")}
    </Button>
  );
}

export function CatalogAdvancedFilters({
  canQuery = true,
  showScope = false,
  filter,
  sort,
}: {
  canQuery?: boolean;
  showScope?: boolean;
  filter?: CatalogSelectControl;
  sort?: CatalogSelectControl;
}) {
  const { t } = useI18n();
  const { expanded, clearFilters, activeCount } = useCatalogFilterParams();
  const desktopColumns = canQuery ? Number(showScope) + Number(Boolean(filter)) + Number(Boolean(sort)) + 1 : 0;
  return (
    <Box id="catalog-advanced-filters" component="section" aria-label={t("catalog.filters.sheetTitle")} hidden={!expanded} sx={{ mb: `${tokens.spacing[4]}px` }}>
      {expanded && (
        <Box sx={{ border: 1, borderColor: "divider", borderRadius: `${tokens.radius.lg}px`, bgcolor: "background.paper", p: `${tokens.spacing[4]}px` }}>
          <Box
            sx={{
              display: "grid",
              gridTemplateColumns: {
                xs: "minmax(0, 1fr)",
                sm: "repeat(2, minmax(0, 1fr))",
                md: canQuery ? `repeat(${desktopColumns}, minmax(0, 1fr)) auto` : "minmax(0, 240px)",
              },
              alignItems: "end",
              gap: `${tokens.spacing[3]}px`,
            }}
          >
            {showScope && <LibraryScopeFilter showLabel fullWidth />}
            {canQuery && filter && <CatalogSelectField control={filter} />}
            {canQuery && sort && <CatalogSelectField control={sort} />}
            {canQuery && <CatalogSubjectFilterField />}
            {canQuery && (
              <Button
                disabled={!activeCount}
                onClick={clearFilters}
                sx={{ justifySelf: { xs: "start", sm: "end" }, gridColumn: { sm: "1 / -1", md: "auto" } }}
              >
                {t("catalog.filters.reset")}
              </Button>
            )}
          </Box>
        </Box>
      )}
    </Box>
  );
}
