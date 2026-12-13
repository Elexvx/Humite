package com.elexvx.humite.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elexvx.humite.audit.AuditService;
import com.elexvx.humite.auth.RolePermissionService;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.config.HumiteProperties;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.jooq.DSLContext;
import org.jooq.Record1;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class AdvancedSettingsServiceTest {

    @SuppressWarnings("unchecked")
    private static Fixture createFixture() {
        DSLContext db = mock(DSLContext.class);
        ObjectMapper json = new ObjectMapper();
        AtomicReference<String> storedAdvanced = new AtomicReference<>("{}");
        AtomicReference<String> storedSite = new AtomicReference<>("""
                {"name":"Humite","tagline":"电子图书馆","description":"说明","keywords":"","publicUrl":"",
                "allowIndexing":false,"virtualLibraryEnabled":true,"icpNumber":"","policeNumber":"",
                "copyright":"","contactEmail":"","defaultLanguage":"zh-CN"}
                """);

        Record1<Object> advRecord = mock(Record1.class);
        when(advRecord.get(0, String.class)).thenAnswer(inv -> storedAdvanced.get());
        when(db.fetchOne("select settings::text from advanced_settings where id = 1")).thenReturn(advRecord);
        when(db.execute(
                eq("insert into advanced_settings(id, settings, updated_at) values (1, ?::jsonb, now()) "
                        + "on conflict (id) do update set settings = excluded.settings, updated_at = now()"),
                any(Object[].class)))
                .thenAnswer(inv -> {
                    storedAdvanced.set((String) inv.getArgument(1));
                    return 1;
                });

        Record1<Object> siteRecord = mock(Record1.class);
        when(siteRecord.get(0, String.class)).thenAnswer(inv -> storedSite.get());
        when(db.fetchOne("select settings::text from site_settings where id=1")).thenReturn(siteRecord);
        when(db.execute(
                eq("update site_settings set settings=?::jsonb,updated_at=now() where id=1"),
                any(Object[].class)))
                .thenAnswer(inv -> {
                    storedSite.set((String) inv.getArgument(1));
                    return 1;
                });

        UserRepository users = mock(UserRepository.class);
        HumiteUser owner = new HumiteUser(UUID.randomUUID(), "owner", "Owner", "hash", UserRole.OWNER,
                UserStatus.ACTIVE, false, null, null);
        HumiteUser member = new HumiteUser(UUID.randomUUID(), "member", "Member", "hash", UserRole.MEMBER,
                UserStatus.ACTIVE, false, null, null);
        when(users.findByUsername("owner")).thenReturn(Optional.of(owner));
        when(users.findByUsername("member")).thenReturn(Optional.of(member));

        AuditService audit = mock(AuditService.class);
        RolePermissionService permissions = mock(RolePermissionService.class);
        when(permissions.snapshot(any())).thenAnswer(inv -> {
            java.security.Principal p = inv.getArgument(0);
            if (p != null && "owner".equals(p.getName())) {
                return new RolePermissionService.Snapshot(UserRole.OWNER, 0L, Set.of("settings.advanced.edit"));
            }
            return new RolePermissionService.Snapshot(UserRole.MEMBER, 0L, Set.of());
        });

        HumiteProperties properties = new HumiteProperties(
                "http://localhost:8080",
                Duration.ofMinutes(5),
                Duration.ofSeconds(30),
                new HumiteProperties.Retention(Duration.ofDays(30), Duration.ofDays(30)),
                new HumiteProperties.Scan(500, Duration.ofMinutes(5)),
                new HumiteProperties.Storage(List.of()),
                new HumiteProperties.Worker(Duration.ofSeconds(1)),
                new HumiteProperties.Upload(2147483648L, 20, Duration.ofHours(24), 20971520L),
                new HumiteProperties.Fonts("/var/lib/humite/fonts", 26214400L),
                new HumiteProperties.MetadataProviders(true),
                null,
                null);

        SiteSettingsService siteService = new SiteSettingsService(db, json, users, audit);
        AdvancedSettingsService service = new AdvancedSettingsService(
                db, json, users, audit, provider(permissions), siteService, properties);
        return new Fixture(service, siteService, audit);
    }

    private static <T> org.springframework.beans.factory.ObjectProvider<T> provider(T instance) {
        return new org.springframework.beans.factory.ObjectProvider<>() {
            @Override public T getObject() { return instance; }
            @Override public T getObject(Object... args) { return instance; }
            @Override public T getIfAvailable() { return instance; }
            @Override public T getIfUnique() { return instance; }
        };
    }

    private record Fixture(AdvancedSettingsService service, SiteSettingsService siteService, AuditService audit) {}

    @Test
    void returnsFallbackDefaultsAndSavesUpdatesWithSiteSync() {
        Fixture f = createFixture();
        AdvancedSettingsService.Settings initial = f.service().current();
        assertThat(initial.virtualLibraryEnabled()).isTrue();
        assertThat(initial.uploadMaxFileSizeBytes()).isEqualTo(2147483648L);
        assertThat(initial.uploadMaxBatchFiles()).isEqualTo(20);
        assertThat(initial.uploadRetentionHours()).isEqualTo(24);
        assertThat(initial.uploadMaxCoverSizeBytes()).isEqualTo(20971520L);
        assertThat(initial.fontMaxFileSizeBytes()).isEqualTo(26214400L);
        assertThat(initial.recycleBinRetentionDays()).isEqualTo(30);
        assertThat(initial.fileVersionsRetentionDays()).isEqualTo(30);
        assertThat(initial.updatesManifestUrl()).isEmpty();

        AdvancedSettingsService.Settings updated = new AdvancedSettingsService.Settings(
                false,
                4294967296L,
                50,
                48,
                31457280L,
                52428800L,
                60,
                90,
                "https://mirror.example.com/updates.json");
        AdvancedSettingsService.Settings saved = f.service().save("owner", updated);
        assertThat(saved).isEqualTo(updated);
        assertThat(f.siteService().current().virtualLibraryEnabled()).isFalse();
        assertThat(f.service().uploadMaxFileSizeBytes()).isEqualTo(4294967296L);
        assertThat(f.service().updatesManifestUrl()).isEqualTo("https://mirror.example.com/updates.json");
        verify(f.audit()).record(any(), eq("ADVANCED_SETTINGS_CHANGED"), eq("SITE"), eq("advanced-settings"),
                any(), any(), any(), any(), eq("SUCCEEDED"), eq("{}"));
    }

    @Test
    void rejectsUnauthorizedMemberAndInvalidValues() {
        Fixture f = createFixture();
        AdvancedSettingsService.Settings valid = f.service().current();
        assertThrows(ApiException.class, () -> f.service().save("member", valid));

        AdvancedSettingsService.Settings badManifest = new AdvancedSettingsService.Settings(
                true, valid.uploadMaxFileSizeBytes(), 20, 24,
                valid.uploadMaxCoverSizeBytes(), valid.fontMaxFileSizeBytes(),
                30, 30, "ftp://user:pass@example.com/updates.json");
        ApiException ex = assertThrows(ApiException.class, () -> f.service().save("owner", badManifest));
        assertThat(ex.code()).isEqualTo("INVALID_MANIFEST_URL");
    }
}
