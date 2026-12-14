package com.elexvx.humite.updates;

import static org.assertj.core.api.Assertions.assertThat;

import com.elexvx.humite.auth.LoginRateLimiter;
import com.elexvx.humite.auth.RolePermissionService;
import com.elexvx.humite.catalog.BookRepository;
import com.elexvx.humite.catalog.CatalogBookTextPort;
import com.elexvx.humite.catalog.knowledge.KnowledgeAiPort;
import com.elexvx.humite.catalog.knowledge.KnowledgeController;
import com.elexvx.humite.catalog.knowledge.KnowledgeRepository;
import com.elexvx.humite.catalog.knowledge.KnowledgeService;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.ingestion.CatalogIngestionRepository;
import com.elexvx.humite.ingestion.LibraryRootRepository;
import com.elexvx.humite.ingestion.LibraryScanCoordinator;
import com.elexvx.humite.users.UserRole;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jooq.ConnectionCallable;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.ObjectProvider;

class AuditRemediationRegressionTest {

    @Test
    void loginRateLimiterProtectsRealAccountAndIpBucketsAgainstRandomUsernameEvictionFlood() {
        LoginRateLimiter limiter = new LoginRateLimiter();
        String attackerIp = "203.0.113.42";
        UUID realAccountId = UUID.randomUUID();

        // Attacker probes real account 11 times from rotating IPs, then floods 12,000 random usernames
        for (int i = 0; i < 11; i++) {
            String ip = "198.51.100." + i;
            limiter.failure(ip + ":owner");
            limiter.failureIp(ip);
            limiter.failureAccount(realAccountId);
        }
        for (int i = 0; i < 12_000; i++) {
            String ip = "192.0.2." + (i % 250);
            limiter.failure(ip + ":nonexistent_probe_" + i);
        }
        // The 12th failure on the existing account MUST trigger the account bucket despite 12,000 random probes
        limiter.failureAccount(realAccountId);
        assertThat(org.junit.jupiter.api.Assertions.assertThrows(
                ApiException.class,
                () -> limiter.checkAccount(realAccountId)).code()).isEqualTo("LOGIN_RATE_LIMITED");

        // Attacker sends 24 failures from the same IP across distinct random usernames -> IP bucket blocks on 24th
        for (int i = 0; i < 24; i++) {
            limiter.failure(attackerIp + ":random_user_" + i);
            limiter.failureIp(attackerIp);
        }
        assertThat(org.junit.jupiter.api.Assertions.assertThrows(
                ApiException.class,
                () -> limiter.checkIp(attackerIp)).code()).isEqualTo("LOGIN_RATE_LIMITED");
    }

    @Test
    void libraryScanCoordinatorSkipsScanWithoutTouchingRootsWhenSiblingProcessHoldsAdvisoryLock() throws Exception {
        LibraryRootRepository roots = Mockito.mock(LibraryRootRepository.class);
        CatalogIngestionRepository catalog = Mockito.mock(CatalogIngestionRepository.class);
        DSLContext dsl = Mockito.mock(DSLContext.class);
        Connection conn = Mockito.mock(Connection.class);
        PreparedStatement stmt = Mockito.mock(PreparedStatement.class);
        ResultSet rs = Mockito.mock(ResultSet.class);

        Mockito.when(conn.prepareStatement("select pg_try_advisory_lock(?)")).thenReturn(stmt);
        Mockito.when(stmt.executeQuery()).thenReturn(rs);
        Mockito.when(rs.next()).thenReturn(true);
        Mockito.when(rs.getBoolean(1)).thenReturn(false);
        Mockito.when(dsl.connectionResult(Mockito.<ConnectionCallable<LibraryScanCoordinator.ScanSummary>>any()))
                .thenAnswer(inv -> {
                    ConnectionCallable<LibraryScanCoordinator.ScanSummary> callable = inv.getArgument(0);
                    return callable.run(conn);
                });

        Constructor<LibraryScanCoordinator> ctor = LibraryScanCoordinator.class.getDeclaredConstructor(
                LibraryRootRepository.class,
                CatalogIngestionRepository.class,
                com.elexvx.humite.filemanagement.FileFingerprints.class,
                com.elexvx.humite.filemanagement.FileInspector.class,
                com.elexvx.humite.ingestion.BookMetadataExtractor.class,
                com.elexvx.humite.config.HumiteProperties.class,
                com.elexvx.humite.filemanagement.infrastructure.PrivateContentStore.class,
                com.elexvx.humite.common.HumiteMessages.class,
                DSLContext.class);
        ctor.setAccessible(true);
        LibraryScanCoordinator coordinator = ctor.newInstance(
                roots, catalog, null, null, null, null, null, null, dsl);

        LibraryScanCoordinator.ScanSummary summary = coordinator.scanAll();
        assertThat(summary).isEqualTo(new LibraryScanCoordinator.ScanSummary(0, 0, 0));
        Mockito.verifyNoInteractions(roots, catalog);
    }

    @Test
    void knowledgeControllerFiltersReturnedItemsByCallerGrantsAfterGenerate() {
        BookRepository books = Mockito.mock(BookRepository.class);
        KnowledgeRepository repo = Mockito.mock(KnowledgeRepository.class);
        CatalogBookTextPort text = Mockito.mock(CatalogBookTextPort.class);
        KnowledgeAiPort ai = Mockito.mock(KnowledgeAiPort.class);
        RolePermissionService perms = Mockito.mock(RolePermissionService.class);

        Principal limitedUser = () -> "curator";
        Mockito.when(perms.snapshot(limitedUser)).thenReturn(new RolePermissionService.Snapshot(
                UserRole.MEMBER, 1L, Set.of("knowledge.view", "knowledge.generate")));

        UUID privateBookId = UUID.randomUUID();
        Mockito.when(repo.isPublicBook(privateBookId)).thenReturn(false);

        @SuppressWarnings("unchecked")
        ObjectProvider<RolePermissionService> provider = Mockito.mock(ObjectProvider.class);
        Mockito.when(provider.getIfAvailable()).thenReturn(perms);

        KnowledgeService service = new KnowledgeService(books, repo, text, ai, null, provider);
        KnowledgeController controller = new KnowledgeController(service);

        // 1. Generating knowledge on a non-public book without library.view is rejected with 404
        ApiException denied = org.junit.jupiter.api.Assertions.assertThrows(
                ApiException.class,
                () -> controller.generate(privateBookId, limitedUser));
        assertThat(denied.status().value()).isEqualTo(404);

        // 2. Listing knowledge without library.view returns only public items
        UUID publicBookId = UUID.randomUUID();
        var publicEntry = new KnowledgeRepository.KnowledgeBook(
                publicBookId, "READY", "local", 1, 2, OffsetDateTime.now(), List.of());
        Mockito.when(repo.listPublic()).thenReturn(List.of(publicEntry));
        assertThat(controller.list(limitedUser).items()).containsExactly(publicEntry);
        Mockito.verify(repo, Mockito.never()).list();
    }

    @Test
    void dockerHelperScriptExtractsFirstHexContainerIdEvenWhenWarningsMentionId() throws Exception {
        String sampleCreateResponse = """
                {"Id":"0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef","Warnings":["Deprecated label \\"Id\\":\\"not-a-container-id\\" ignored"]}
                """;
        Process process = new ProcessBuilder(
                "sh", "-c",
                "CREATE_RESP=$(cat); printf '%s' \"$CREATE_RESP\" | grep -oE '\"Id\"[[:space:]]*:[[:space:]]*\"[0-9a-fA-F]{12,64}\"' | head -n 1 | sed -E 's/.*\"([0-9a-fA-F]{12,64})\"$/\\1/'")
                .start();
        process.getOutputStream().write(sampleCreateResponse.getBytes(StandardCharsets.UTF_8));
        process.getOutputStream().close();
        String extracted = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        assertThat(process.waitFor()).isZero();
        assertThat(extracted).isEqualTo("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef");
    }
}
