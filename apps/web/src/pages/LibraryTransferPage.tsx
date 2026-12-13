import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useRef, useState, type ChangeEvent, type DragEvent } from "react";
import { api } from "../api/client";
import { usePermissions } from "../auth/permissions";
import { PageContainer, SectionHeader } from "../components/PageHeader";
import { ALL_BOOK_FORMATS, type BookFormat, type LibraryTransferJob } from "../domain/types";
import { formatDateTime } from "../i18n/format";
import { useI18n } from "../i18n/I18nContext";
import { tokens } from "../theme/tokens";
import { Button } from "@/ui/buttons";
import { Card } from "@/ui/cards";
import { Alert, Chip, CircularProgress, Divider, LinearProgress } from "@/ui/feedback";
import { Checkbox, Select } from "@/ui/forms";
import { CloudUploadOutlined, SyncRounded } from "@/ui/icons";
import { Box, FormControl, FormControlLabel, InputLabel, MenuItem, Stack, Typography } from "@/ui/primitives";

type TransferLayout = "CATEGORY_TITLE" | "CATEGORY_FORMAT_TITLE" | "AUTHOR_TITLE";

export function LibraryTransferPage() {
  const { locale, t } = useI18n();
  const { can } = usePermissions();
  const queryClient = useQueryClient();
  const importInputRef = useRef<HTMLInputElement>(null);

  const [layout, setLayout] = useState<TransferLayout>("CATEGORY_TITLE");
  const [formatFilter, setFormatFilter] = useState<"ALL" | BookFormat>("ALL");
  const [includeManifest, setIncludeManifest] = useState(true);
  const [publishToDisplay, setPublishToDisplay] = useState(true);
  const [selectedRootId, setSelectedRootId] = useState("");
  const [uploadProgress, setUploadProgress] = useState<number | null>(null);
  const [busyAction, setBusyAction] = useState<"EXPORT" | "IMPORT" | "SCAN" | null>(null);
  const [latestImportJob, setLatestImportJob] = useState<LibraryTransferJob | null>(null);
  const [notice, setNotice] = useState<{ severity: "success" | "info" | "warning" | "error"; text: string } | null>(null);

  const canManage = can("settings.roots.edit");

  const summaryQuery = useQuery({
    queryKey: ["library-transfer-summary", formatFilter],
    queryFn: () => api.getTransferSummary({ format: formatFilter === "ALL" ? undefined : formatFilter }),
  });

  const rootsQuery = useQuery({
    queryKey: ["library-roots", locale],
    queryFn: api.listLiveLibraryRoots,
  });

  const jobsQuery = useQuery({
    queryKey: ["library-transfer-jobs", locale],
    queryFn: api.listTransferJobs,
  });

  const writableRoots = (rootsQuery.data ?? []).filter(root => root.canWrite && root.status !== "OFFLINE");
  const activeRootId = selectedRootId || writableRoots[0]?.id || "";
  const summary = summaryQuery.data;

  const handleExport = () => {
    setBusyAction("EXPORT");
    setNotice(null);
    const url = api.exportLibraryArchiveUrl({
      layout,
      includeManifest,
      format: formatFilter === "ALL" ? undefined : formatFilter,
    });
    const anchor = document.createElement("a");
    anchor.href = url;
    anchor.download = "humite-library-books.zip";
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
    window.setTimeout(() => {
      setBusyAction(null);
      void queryClient.invalidateQueries({ queryKey: ["library-transfer-jobs"] });
    }, 800);
  };

  const handleImportFile = async (file: File) => {
    if (!canManage || busyAction) return;
    setBusyAction("IMPORT");
    setUploadProgress(0);
    setNotice(null);
    try {
      const job = await api.importLibraryArchive(file, {
        libraryRootId: activeRootId || undefined,
        publishToDisplay,
        onProgress: (progress) => setUploadProgress(progress),
      });
      setLatestImportJob(job);
      setNotice({
        severity: job.failedCount > 0 ? "warning" : "success",
        text: t("settings.transfer.importSuccess", {
          imported: job.importedCount,
          duplicates: job.duplicateCount,
          failed: job.failedCount,
        }),
      });
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["library-transfer-summary"] }),
        queryClient.invalidateQueries({ queryKey: ["library-transfer-jobs"] }),
        queryClient.invalidateQueries({ queryKey: ["books"] }),
        queryClient.invalidateQueries({ queryKey: ["display-books"] }),
      ]);
    } catch (reason) {
      setNotice({
        severity: "error",
        text: reason instanceof Error && reason.message ? reason.message : t("settings.roots.actionFailed"),
      });
    } finally {
      setBusyAction(null);
      setUploadProgress(null);
    }
  };

  const handleScanNow = async () => {
    if (!canManage || busyAction) return;
    setBusyAction("SCAN");
    setNotice(null);
    try {
      const result = await api.triggerNasScan();
      setNotice({
        severity: result.failed > 0 ? "warning" : "success",
        text: t("settings.transfer.scanSuccess", {
          seen: result.seen,
          changed: result.changed,
          failed: result.failed,
        }),
      });
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["library-transfer-summary"] }),
        queryClient.invalidateQueries({ queryKey: ["library-roots"] }),
        queryClient.invalidateQueries({ queryKey: ["books"] }),
      ]);
    } catch (reason) {
      setNotice({
        severity: "error",
        text: reason instanceof Error && reason.message ? reason.message : t("settings.roots.actionFailed"),
      });
    } finally {
      setBusyAction(null);
    }
  };

  return (
    <PageContainer>
      <Stack spacing={3}>
        {notice && <Alert severity={notice.severity}>{notice.text}</Alert>}

        <Card>
          <Stack spacing={2.5} sx={{ p: `${tokens.spacing[5]}px` }}>
            <SectionHeader
              title={t("settings.transfer.exportHeading")}
              description={t("settings.transfer.exportDescription")}
              action={(
                <Chip
                  color="primary"
                  variant="outlined"
                  label={t("settings.transfer.exportCount", { count: summary?.totalBooks ?? 0 })}
                />
              )}
            />

            {summary && Object.keys(summary.byFormat).length > 0 && (
              <Stack direction="row" sx={{ flexWrap: "wrap", gap: 1 }}>
                {Object.entries(summary.byFormat).map(([fmt, count]) => (
                  <Chip key={fmt} size="small" variant="outlined" label={`${fmt} · ${count}`} />
                ))}
              </Stack>
            )}

            <Stack direction={{ xs: "column", sm: "row" }} sx={{ gap: 2 }}>
              <FormControl fullWidth size="small">
                <InputLabel id="transfer-export-layout-label">{t("settings.transfer.exportLayoutLabel")}</InputLabel>
                <Select
                  labelId="transfer-export-layout-label"
                  label={t("settings.transfer.exportLayoutLabel")}
                  value={layout}
                  onChange={(event: { target: { value: string } }) => setLayout(event.target.value as TransferLayout)}
                >
                  <MenuItem value="CATEGORY_TITLE">{t("settings.transfer.layoutCategoryTitle")}</MenuItem>
                  <MenuItem value="CATEGORY_FORMAT_TITLE">{t("settings.transfer.layoutCategoryFormatTitle")}</MenuItem>
                  <MenuItem value="AUTHOR_TITLE">{t("settings.transfer.layoutAuthorTitle")}</MenuItem>
                </Select>
              </FormControl>

              <FormControl fullWidth size="small">
                <InputLabel id="transfer-export-format-label">{t("settings.transfer.formatFilterLabel")}</InputLabel>
                <Select
                  labelId="transfer-export-format-label"
                  label={t("settings.transfer.formatFilterLabel")}
                  value={formatFilter}
                  onChange={(event: { target: { value: string } }) => setFormatFilter(event.target.value as "ALL" | BookFormat)}
                >
                  <MenuItem value="ALL">{t("settings.transfer.allFormats")}</MenuItem>
                  {ALL_BOOK_FORMATS.map((fmt) => (
                    <MenuItem key={fmt} value={fmt}>{fmt}</MenuItem>
                  ))}
                </Select>
              </FormControl>
            </Stack>

            <FormControlLabel
              control={<Checkbox checked={includeManifest} onChange={(event: ChangeEvent<HTMLInputElement>) => setIncludeManifest(event.target.checked)} />}
              label={t("settings.transfer.includeManifestLabel")}
            />

            <Stack direction="row" sx={{ justifyContent: "flex-end" }}>
              <Button
                variant="contained"
                disabled={busyAction !== null || (summary?.totalBooks ?? 0) === 0}
                onClick={handleExport}
              >
                {busyAction === "EXPORT" ? t("settings.transfer.exporting") : t("settings.transfer.exportButton")}
              </Button>
            </Stack>
          </Stack>
        </Card>

        <Card>
          <Stack spacing={2.5} sx={{ p: `${tokens.spacing[5]}px` }}>
            <SectionHeader
              title={t("settings.transfer.importHeading")}
              description={t("settings.transfer.importDescription")}
            />

            <Box
              role="button"
              tabIndex={canManage && !busyAction ? 0 : -1}
              aria-label={t("settings.transfer.importDropPrompt")}
              onClick={() => {
                if (canManage && !busyAction) importInputRef.current?.click();
              }}
              onDragOver={(event: DragEvent<HTMLDivElement>) => event.preventDefault()}
              onDrop={(event: DragEvent<HTMLDivElement>) => {
                event.preventDefault();
                const dropped = event.dataTransfer.files?.[0];
                if (dropped) void handleImportFile(dropped);
              }}
              sx={{
                border: "1.5px dashed",
                borderColor: "divider",
                borderRadius: `${tokens.radius.md}px`,
                p: `${tokens.spacing[5]}px`,
                textAlign: "center",
                cursor: canManage && !busyAction ? "pointer" : "default",
                bgcolor: "background.default",
              }}
            >
              <CloudUploadOutlined color="primary" sx={{ fontSize: 36 }} />
              <Typography variant="subtitle2" sx={{ mt: 1 }}>{t("settings.transfer.importDropPrompt")}</Typography>
              <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
                {t("settings.transfer.importSupportedHint")}
              </Typography>
              <input
                ref={importInputRef}
                hidden
                type="file"
                accept=".zip,application/zip,application/x-zip-compressed"
                onClick={(event) => event.stopPropagation()}
                onChange={(event: ChangeEvent<HTMLInputElement>) => {
                  const file = event.target.files?.[0];
                  if (file) void handleImportFile(file);
                  event.target.value = "";
                }}
              />
            </Box>

            {uploadProgress !== null && (
              <Stack spacing={0.75}>
                <LinearProgress variant="determinate" value={uploadProgress} />
                <Typography variant="caption" color="text.secondary">
                  {t("settings.transfer.importing")} ({uploadProgress}%)
                </Typography>
              </Stack>
            )}

            <Stack direction={{ xs: "column", sm: "row" }} sx={{ gap: 2, alignItems: { sm: "center" }, justifyContent: "space-between" }}>
              {writableRoots.length > 1 && (
                <FormControl size="small" sx={{ minWidth: 220 }}>
                  <InputLabel id="transfer-target-root-label">{t("settings.transfer.targetRootLabel")}</InputLabel>
                  <Select
                    labelId="transfer-target-root-label"
                    label={t("settings.transfer.targetRootLabel")}
                    value={activeRootId}
                    onChange={(event: { target: { value: string } }) => setSelectedRootId(event.target.value)}
                  >
                    {writableRoots.map(root => (
                      <MenuItem key={root.id} value={root.id}>{root.name}</MenuItem>
                    ))}
                  </Select>
                </FormControl>
              )}

              <FormControlLabel
                control={<Checkbox checked={publishToDisplay} onChange={(event: ChangeEvent<HTMLInputElement>) => setPublishToDisplay(event.target.checked)} />}
                label={t("settings.transfer.publishLabel")}
              />

              <Button
                variant="contained"
                startIcon={busyAction === "IMPORT" ? <CircularProgress size={16} /> : <CloudUploadOutlined />}
                disabled={!canManage || busyAction !== null || writableRoots.length === 0}
                onClick={() => importInputRef.current?.click()}
              >
                {busyAction === "IMPORT" ? t("settings.transfer.importing") : t("settings.transfer.importButton")}
              </Button>
            </Stack>

            {latestImportJob && latestImportJob.items.length > 0 && (
              <Stack spacing={1} sx={{ pt: 1 }}>
                <Divider sx={{ my: 0 }} />
                {latestImportJob.items.slice(0, 30).map((item, idx) => (
                  <Stack
                    key={`${item.entryName}-${idx}`}
                    direction={{ xs: "column", sm: "row" }}
                    sx={{ justifyContent: "space-between", alignItems: { sm: "center" }, gap: 1, py: 0.5 }}
                  >
                    <Box sx={{ minWidth: 0 }}>
                      <Typography variant="body2" noWrap>
                        {item.title || item.entryName}
                        {item.author ? ` · ${item.author}` : ""}
                      </Typography>
                      <Typography variant="caption" color="text.secondary" noWrap>
                        {item.targetPath || item.detail || item.entryName}
                      </Typography>
                    </Box>
                    <Chip
                      size="small"
                      color={item.status === "IMPORTED" ? "success" : item.status === "DUPLICATE" ? "default" : "error"}
                      label={t(`settings.transfer.itemStatuses.${item.status}`)}
                    />
                  </Stack>
                ))}
              </Stack>
            )}
          </Stack>
        </Card>

        <Card>
          <Stack spacing={2.5} sx={{ p: `${tokens.spacing[5]}px` }}>
            <SectionHeader
              title={t("settings.transfer.scanHeading")}
              action={(
                <Button
                  variant="outlined"
                  startIcon={busyAction === "SCAN" ? <CircularProgress size={16} /> : <SyncRounded />}
                  disabled={!canManage || busyAction !== null}
                  onClick={() => void handleScanNow()}
                >
                  {busyAction === "SCAN" ? t("settings.transfer.scanning") : t("settings.transfer.scanNowButton")}
                </Button>
              )}
            />

            <Divider sx={{ my: 0 }} />
            <Typography component="h4" variant="subtitle1">{t("settings.transfer.historyHeading")}</Typography>
            {jobsQuery.isPending ? (
              <CircularProgress size={20} />
            ) : (jobsQuery.data ?? []).length === 0 ? (
              <Typography variant="body2" color="text.secondary">{t("settings.transfer.emptyHistory")}</Typography>
            ) : (
              <Stack spacing={1.25}>
                {(jobsQuery.data ?? []).slice(0, 10).map((job) => (
                  <Stack
                    key={job.id}
                    direction={{ xs: "column", sm: "row" }}
                    sx={{ justifyContent: "space-between", alignItems: { sm: "center" }, gap: 1 }}
                  >
                    <Box sx={{ minWidth: 0 }}>
                      <Typography variant="body2" noWrap>
                        {t(`settings.transfer.jobKinds.${job.kind}`)} · {job.sourceName}
                      </Typography>
                      <Typography variant="caption" color="text.secondary">
                        {formatDateTime(job.createdAt, locale, { dateStyle: "short", timeStyle: "short" })}
                        {" · "}
                        {job.kind === "IMPORT"
                          ? `${job.importedCount}/${job.totalItems}`
                          : `${job.importedCount}/${job.totalItems}`}
                      </Typography>
                    </Box>
                    <Chip
                      size="small"
                      color={job.status === "SUCCEEDED" ? "success" : job.status === "FAILED" ? "error" : "warning"}
                      label={t(`settings.transfer.jobStatuses.${job.status}`)}
                    />
                  </Stack>
                ))}
              </Stack>
            )}
          </Stack>
        </Card>
      </Stack>
    </PageContainer>
  );
}
