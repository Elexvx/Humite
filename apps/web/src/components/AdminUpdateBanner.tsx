import { useNavigate } from "react-router-dom";
import {
  isSystemUpdateBannerVisible,
  useLocalDismissedUpdateTag,
  useSystemUpdateStatusQuery,
} from "../features/updates/useSystemUpdates";
import { useI18n } from "../i18n/I18nContext";
import { Button } from "../ui/buttons";
import { Chip } from "../ui/feedback";
import { FeedbackBubble } from "../ui/notifications";
import { Stack } from "../ui/primitives";

const UPDATE_BUBBLE_DURATION_SECONDS = 6;

export function AdminUpdateBanner() {
  const { t } = useI18n();
  const navigate = useNavigate();
  const statusQuery = useSystemUpdateStatusQuery();
  const { localDismissedTag, setLocalDismissedTag } = useLocalDismissedUpdateTag(statusQuery.user?.id);

  const status = statusQuery.data;
  const release = status?.latestRelease ?? null;
  const visible = isSystemUpdateBannerVisible(status, statusQuery.canView, localDismissedTag)
    && Boolean(status && release);

  if (!visible || !status || !release) {
    return null;
  }

  const versionLabel = release.version || release.tagName;
  const dismissForSession = () => setLocalDismissedTag(release.tagName);

  return (
    <FeedbackBubble
      key={release.tagName}
      severity="info"
      duration={UPDATE_BUBBLE_DURATION_SECONDS}
      onClose={dismissForSession}
      action={
        <Button
          size="small"
          variant="contained"
          onClick={() => {
            dismissForSession();
            navigate("/settings#system/updates");
          }}
        >
          {t("settings.updates.releaseNotes.goToSettings")}
        </Button>
      }
    >
      <Stack direction="row" spacing={1} sx={{ alignItems: "center", flexWrap: "wrap" }}>
        <span>
          {t("settings.updates.banner.available", {
            version: versionLabel,
            currentVersion: status.currentVersion,
          })}
        </span>
        {release.prerelease && (
          <Chip size="small" color="warning" label={t("settings.updates.banner.prereleaseTag")} />
        )}
      </Stack>
    </FeedbackBubble>
  );
}
