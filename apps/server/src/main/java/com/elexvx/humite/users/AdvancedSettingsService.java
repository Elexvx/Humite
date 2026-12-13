package com.elexvx.humite.users;

import com.elexvx.humite.audit.AuditService;
import com.elexvx.humite.auth.RolePermissionService;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.config.HumiteProperties;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Duration;
import org.jooq.DSLContext;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
// 持久化运行时高级参数，未显式覆盖的字段回退到部署默认值并同步虚拟书库开关。
// Persists runtime advanced parameters, falling back to deployment defaults and syncing the virtual-library flag.
public class AdvancedSettingsService {
    public static final long MIN_FILE_SIZE_BYTES = 1024L * 1024L;
    public static final long MAX_UPLOAD_FILE_SIZE_BYTES = 100L * 1024L * 1024L * 1024L;
    public static final long MAX_COVER_SIZE_BYTES = 100L * 1024L * 1024L;
    public static final long MAX_FONT_FILE_SIZE_BYTES = 200L * 1024L * 1024L;

    public record Settings(
            @NotNull Boolean virtualLibraryEnabled,
            @NotNull @Min(MIN_FILE_SIZE_BYTES) @Max(MAX_UPLOAD_FILE_SIZE_BYTES) Long uploadMaxFileSizeBytes,
            @NotNull @Min(1) @Max(500) Integer uploadMaxBatchFiles,
            @NotNull @Min(1) @Max(720) Integer uploadRetentionHours,
            @NotNull @Min(MIN_FILE_SIZE_BYTES) @Max(MAX_COVER_SIZE_BYTES) Long uploadMaxCoverSizeBytes,
            @NotNull @Min(MIN_FILE_SIZE_BYTES) @Max(MAX_FONT_FILE_SIZE_BYTES) Long fontMaxFileSizeBytes,
            @NotNull @Min(1) @Max(3650) Integer recycleBinRetentionDays,
            @NotNull @Min(1) @Max(3650) Integer fileVersionsRetentionDays,
            @NotNull @Size(max = 500) String updatesManifestUrl) {}

    private record StoredSettings(
            Long uploadMaxFileSizeBytes,
            Integer uploadMaxBatchFiles,
            Integer uploadRetentionHours,
            Long uploadMaxCoverSizeBytes,
            Long fontMaxFileSizeBytes,
            Integer recycleBinRetentionDays,
            Integer fileVersionsRetentionDays,
            String updatesManifestUrl) {}

    private final DSLContext db;
    private final ObjectMapper json;
    private final UserRepository users;
    private final AuditService audit;
    private final RolePermissionService permissions;
    private final SiteSettingsService siteSettings;
    private final HumiteProperties properties;

    public AdvancedSettingsService(
            DSLContext db,
            ObjectMapper json,
            UserRepository users,
            AuditService audit,
            SiteSettingsService siteSettings,
            HumiteProperties properties) {
        this(db, json, users, audit, (RolePermissionService) null, siteSettings, properties);
    }

    @Autowired
    public AdvancedSettingsService(
            DSLContext db,
            ObjectMapper json,
            UserRepository users,
            AuditService audit,
            ObjectProvider<RolePermissionService> permissions,
            SiteSettingsService siteSettings,
            HumiteProperties properties) {
        this(db, json, users, audit, permissions == null ? null : permissions.getIfAvailable(), siteSettings, properties);
    }

    private AdvancedSettingsService(
            DSLContext db,
            ObjectMapper json,
            UserRepository users,
            AuditService audit,
            RolePermissionService permissions,
            SiteSettingsService siteSettings,
            HumiteProperties properties) {
        this.db = db;
        this.json = json;
        this.users = users;
        this.audit = audit;
        this.permissions = permissions;
        this.siteSettings = siteSettings;
        this.properties = properties;
    }

    public Settings current() {
        StoredSettings stored = readStored();
        boolean virtualEnabled = siteSettings != null
                ? Boolean.TRUE.equals(siteSettings.current().virtualLibraryEnabled())
                : true;
        return mergeWithDefaults(stored, virtualEnabled);
    }

    public long uploadMaxFileSizeBytes() {
        return current().uploadMaxFileSizeBytes();
    }

    public int uploadMaxBatchFiles() {
        return current().uploadMaxBatchFiles();
    }

    public Duration uploadRetention() {
        return Duration.ofHours(current().uploadRetentionHours());
    }

    public long uploadMaxCoverSizeBytes() {
        return current().uploadMaxCoverSizeBytes();
    }

    public long fontMaxFileSizeBytes() {
        return current().fontMaxFileSizeBytes();
    }

    public Duration recycleBinRetention() {
        return Duration.ofDays(current().recycleBinRetentionDays());
    }

    public Duration fileVersionsRetention() {
        return Duration.ofDays(current().fileVersionsRetentionDays());
    }

    public String updatesManifestUrl() {
        return current().updatesManifestUrl();
    }

    @Transactional
    public Settings save(String username, Settings input) {
        var actor = users.findByUsername(username).orElseThrow();
        boolean allowed = permissions != null
                ? permissions.snapshot(() -> username).grants().contains("settings.advanced.edit")
                : actor.role() == UserRole.OWNER;
        if (!allowed) {
            throw ApiException.localizedForbidden("OWNER_REQUIRED", "error.advanced.owner_required");
        }
        Settings clean = normalize(input);
        StoredSettings toStore = new StoredSettings(
                clean.uploadMaxFileSizeBytes(),
                clean.uploadMaxBatchFiles(),
                clean.uploadRetentionHours(),
                clean.uploadMaxCoverSizeBytes(),
                clean.fontMaxFileSizeBytes(),
                clean.recycleBinRetentionDays(),
                clean.fileVersionsRetentionDays(),
                clean.updatesManifestUrl());
        if (siteSettings != null) {
            siteSettings.updateVirtualLibraryEnabled(clean.virtualLibraryEnabled());
        }
        db.execute(
                "insert into advanced_settings(id, settings, updated_at) values (1, ?::jsonb, now()) "
                        + "on conflict (id) do update set settings = excluded.settings, updated_at = now()",
                json.writeValueAsString(toStore));
        audit.record(actor.id(), "ADVANCED_SETTINGS_CHANGED", "SITE", "advanced-settings", null, null, null, null,
                "SUCCEEDED", "{}");
        return clean;
    }

    private StoredSettings readStored() {
        try {
            var row = db.fetchOne("select settings::text from advanced_settings where id = 1");
            if (row == null) {
                return new StoredSettings(null, null, null, null, null, null, null, null);
            }
            String raw = row.get(0, String.class);
            if (raw == null || raw.isBlank()) {
                return new StoredSettings(null, null, null, null, null, null, null, null);
            }
            return json.readValue(raw, StoredSettings.class);
        } catch (Exception ignored) {
            return new StoredSettings(null, null, null, null, null, null, null, null);
        }
    }

    private Settings mergeWithDefaults(StoredSettings stored, boolean virtualLibraryEnabled) {
        long uploadMaxFileSize = clampOrDefault(
                stored.uploadMaxFileSizeBytes(),
                properties.upload().maxFileSize(),
                MIN_FILE_SIZE_BYTES,
                MAX_UPLOAD_FILE_SIZE_BYTES);
        int uploadMaxBatch = (int) clampOrDefault(
                stored.uploadMaxBatchFiles(),
                properties.upload().maxBatchFiles(),
                1,
                500);
        int uploadRetentionHours = (int) clampOrDefault(
                stored.uploadRetentionHours(),
                Math.max(1L, properties.upload().retention().toHours()),
                1,
                720);
        long maxCoverSize = clampOrDefault(
                stored.uploadMaxCoverSizeBytes(),
                properties.upload().maxCoverSize(),
                MIN_FILE_SIZE_BYTES,
                MAX_COVER_SIZE_BYTES);
        long maxFontSize = clampOrDefault(
                stored.fontMaxFileSizeBytes(),
                properties.fonts().maxFileSize(),
                MIN_FILE_SIZE_BYTES,
                MAX_FONT_FILE_SIZE_BYTES);
        int recycleDays = (int) clampOrDefault(
                stored.recycleBinRetentionDays(),
                Math.max(1L, properties.retention().recycleBin().toDays()),
                1,
                3650);
        int versionDays = (int) clampOrDefault(
                stored.fileVersionsRetentionDays(),
                Math.max(1L, properties.retention().fileVersions().toDays()),
                1,
                3650);
        String manifestUrl = stored.updatesManifestUrl() != null
                ? stored.updatesManifestUrl().strip()
                : properties.updates().manifestUrl();
        return new Settings(
                virtualLibraryEnabled,
                uploadMaxFileSize,
                uploadMaxBatch,
                uploadRetentionHours,
                maxCoverSize,
                maxFontSize,
                recycleDays,
                versionDays,
                manifestUrl);
    }

    private static Settings normalize(Settings input) {
        if (input == null
                || input.virtualLibraryEnabled() == null
                || input.uploadMaxFileSizeBytes() == null
                || input.uploadMaxBatchFiles() == null
                || input.uploadRetentionHours() == null
                || input.uploadMaxCoverSizeBytes() == null
                || input.fontMaxFileSizeBytes() == null
                || input.recycleBinRetentionDays() == null
                || input.fileVersionsRetentionDays() == null
                || input.updatesManifestUrl() == null) {
            throw ApiException.localizedBadRequest("INVALID_ADVANCED_SETTINGS", "error.advanced.invalid_settings");
        }
        if (input.uploadMaxFileSizeBytes() < MIN_FILE_SIZE_BYTES
                || input.uploadMaxFileSizeBytes() > MAX_UPLOAD_FILE_SIZE_BYTES
                || input.uploadMaxBatchFiles() < 1
                || input.uploadMaxBatchFiles() > 500
                || input.uploadRetentionHours() < 1
                || input.uploadRetentionHours() > 720
                || input.uploadMaxCoverSizeBytes() < MIN_FILE_SIZE_BYTES
                || input.uploadMaxCoverSizeBytes() > MAX_COVER_SIZE_BYTES
                || input.fontMaxFileSizeBytes() < MIN_FILE_SIZE_BYTES
                || input.fontMaxFileSizeBytes() > MAX_FONT_FILE_SIZE_BYTES
                || input.recycleBinRetentionDays() < 1
                || input.recycleBinRetentionDays() > 3650
                || input.fileVersionsRetentionDays() < 1
                || input.fileVersionsRetentionDays() > 3650) {
            throw ApiException.localizedBadRequest("INVALID_ADVANCED_SETTINGS", "error.advanced.invalid_settings");
        }
        String manifestUrl = input.updatesManifestUrl().strip();
        if (!manifestUrl.isEmpty()) {
            try {
                URI uri = URI.create(manifestUrl);
                String scheme = uri.getScheme();
                if ((!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme))
                        || uri.getHost() == null || uri.getHost().isBlank() || uri.getUserInfo() != null) {
                    throw new IllegalArgumentException();
                }
            } catch (IllegalArgumentException ex) {
                throw ApiException.localizedBadRequest("INVALID_MANIFEST_URL", "error.advanced.invalid_manifest_url");
            }
        }
        return new Settings(
                input.virtualLibraryEnabled(),
                input.uploadMaxFileSizeBytes(),
                input.uploadMaxBatchFiles(),
                input.uploadRetentionHours(),
                input.uploadMaxCoverSizeBytes(),
                input.fontMaxFileSizeBytes(),
                input.recycleBinRetentionDays(),
                input.fileVersionsRetentionDays(),
                manifestUrl);
    }

    private static long clampOrDefault(Number candidate, long fallback, long min, long max) {
        long value = candidate != null ? candidate.longValue() : fallback;
        if (value < min || value > max) {
            return Math.max(min, Math.min(max, fallback));
        }
        return value;
    }
}
