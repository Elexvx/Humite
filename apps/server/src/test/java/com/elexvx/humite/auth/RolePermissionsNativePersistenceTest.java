package com.elexvx.humite.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;
import com.elexvx.humite.audit.AuditService;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.users.*;
import com.elexvx.humite.filemanagement.*;
import com.elexvx.humite.catalog.BookRepository;
import com.elexvx.humite.ingestion.LibraryRootRepository;
import java.sql.*;
import java.util.*;
import java.security.Principal;
import org.flywaydb.core.Flyway;
import org.jooq.impl.DSL;
import org.jooq.SQLDialect;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

@EnabledIfEnvironmentVariable(named="HUMITE_NATIVE_TEST_URL", matches=".+")
class RolePermissionsNativePersistenceTest {
    Connection connection; org.jooq.DSLContext db; String schema;
    UserRepository users; RolePermissionService permissions; UserRoleService roles;
    UUID ownerId, adminId, memberId;
    Principal owner = () -> "owner", admin = () -> "admin", member = () -> "member";
    @BeforeEach void setup() throws Exception {
        String url=System.getenv("HUMITE_NATIVE_TEST_URL"), user=System.getenv("HUMITE_NATIVE_TEST_USER"), password=System.getenv("HUMITE_NATIVE_TEST_PASSWORD");
        connection=DriverManager.getConnection(url,user,password); schema="humite_rbac_"+UUID.randomUUID().toString().replace("-", "");
        connection.createStatement().execute("create schema "+schema);
        Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).load().migrate();
        connection.createStatement().execute("set search_path to "+schema+",public"); db=DSL.using(connection,SQLDialect.POSTGRES);
        users=new UserRepository(db); var audit=new AuditService(db); permissions=new RolePermissionService(db,users,audit); roles=new UserRoleService(users,audit);
        ownerId=users.create("owner","站点所有者","test",UserRole.OWNER,false).id(); adminId=users.create("admin","管理员","test",UserRole.ADMIN,false).id(); memberId=users.create("member","成员","test",UserRole.MEMBER,false).id();
    }
    @AfterEach void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        if (connection != null) { connection.createStatement().execute("set search_path to public"); connection.createStatement().execute("drop schema "+schema+" cascade"); connection.close(); }
    }
    RolePermissionService.Policy without(UserRole role, String code) {
        var current=permissions.policy(); var grants=new EnumMap<UserRole,Set<String>>(UserRole.class);
        for(var r:List.of(UserRole.MEMBER,UserRole.GUEST)) grants.put(r,new HashSet<>(current.grants().get(r)));
        removeRecursively(grants.get(role), code);
        return new RolePermissionService.Policy(current.revision(),grants);
    }
    private void removeRecursively(Set<String> target, String code) {
        if (target.remove(code)) {
            boolean changed;
            do {
                changed = false;
                for (var def : permissions.definitions()) {
                    if (target.contains(def.code()) && !target.containsAll(def.requires())) {
                        target.remove(def.code());
                        changed = true;
                    }
                }
            } while (changed);
        }
    }
    RolePermissionService.Policy with(UserRole role, String code) {
        var current=permissions.policy(); var grants=new EnumMap<UserRole,Set<String>>(UserRole.class);
        for(var r:List.of(UserRole.MEMBER,UserRole.GUEST)) grants.put(r,new HashSet<>(current.grants().get(r)));
        grants.get(role).add(code);
        return new RolePermissionService.Policy(current.revision(),grants);
    }
    @Test void defaultsPersistRevocationsConflictAndAudit() {
        assertThat(permissions.snapshot(null).role()).isEqualTo(UserRole.GUEST);
        assertThat(permissions.snapshot(null).grants()).contains("library.view","library.query","library.details.view","library.search.view","reader.read","virtual.view","booklists.view","booklists.details.view").doesNotContain("library.download","articles.view");
        assertThat(permissions.snapshot(member).grants()).contains("reader.read","notes.edit","library.upload").doesNotContain("library.edit","roles.manage");
        assertThat(permissions.snapshot(admin).grants()).containsAll(permissions.defaults(UserRole.OWNER));
        var input=without(UserRole.MEMBER,"articles.edit"); var next=without(UserRole.MEMBER,"notes.view");
        assertThat(next.grants().get(UserRole.MEMBER)).doesNotContain("notes.books.view","notes.articles.view","notes.posts.view","notes.edit");
        var saved=permissions.update(next,owner);
        assertThat(saved.revision()).isEqualTo(1);
        assertThat(db.fetchOne("select grants->>'_permissionModelVersion' as version from role_permission_policy where id = 1")
            .get("version", String.class)).isEqualTo("8");
        assertThat(new RolePermissionService(db,users,new AuditService(db)).snapshot(member).grants()).doesNotContain("notes.view","notes.books.view","notes.articles.view","notes.posts.view");
        assertThat(assertThrows(ApiException.class,()->permissions.update(input,owner)).code()).isEqualTo("ROLE_POLICY_CONFLICT");
        assertThat(db.fetchCount(db.selectFrom("audit_events").where("event_type = 'ROLE_PERMISSIONS_UPDATED'"))).isEqualTo(1);
        assertThat(permissions.snapshot(owner).grants()).contains("roles.manage","settings.recycle.purge");
    }
    @Test void legacyPolicyDefaultsNewQueryAndDownloadCodesButVersionedPolicyKeepsExplicitRevocations() {
        db.execute("update role_permission_policy set grants = ?::jsonb where id = 1",
            "{\"ADMIN\":[\"library.view\",\"reader.read\"],\"MEMBER\":[\"library.view\",\"reader.read\"]}");
        assertThat(permissions.snapshot(admin).grants()).containsAll(permissions.defaults(UserRole.OWNER));
        assertThat(permissions.snapshot(member).grants()).contains("library.query", "library.download").doesNotContain("library.files");

        db.execute("update role_permission_policy set grants = ?::jsonb where id = 1",
            "{\"_permissionModelVersion\":2,\"grants\":{\"ADMIN\":[\"library.view\",\"reader.read\"],\"MEMBER\":[\"library.view\",\"reader.read\"]}}");
        assertThat(permissions.snapshot(admin).grants()).containsAll(permissions.defaults(UserRole.OWNER));
        assertThat(permissions.snapshot(member).grants()).doesNotContain("library.query", "library.download").doesNotContain("library.files");
    }
    @Test void adminCanConfigureRolesAndUncappedGrantsAndDependenciesWork() {
        assertThat(assertThrows(ApiException.class,()->permissions.update(without(UserRole.MEMBER,"notes.edit"),member)).code()).isEqualTo("OWNER_REQUIRED");
        var dependency=without(UserRole.MEMBER,"library.view"); dependency.grants().get(UserRole.MEMBER).add("library.edit");
        assertThat(assertThrows(ApiException.class,()->permissions.update(dependency,owner)).code()).isEqualTo("PERMISSION_DEPENDENCY");
        var uncapped=without(UserRole.MEMBER,"notes.edit");
        uncapped.grants().get(UserRole.MEMBER).add("library.files");
        uncapped.grants().get(UserRole.GUEST).add("library.download");
        var updated=permissions.update(uncapped,admin);
        assertThat(updated.grants().get(UserRole.MEMBER)).contains("library.files");
        assertThat(updated.grants().get(UserRole.ADMIN)).contains("roles.manage","settings.recycle.purge");
        assertThat(updated.grants().get(UserRole.GUEST)).contains("library.download");
        assertThat(assertThrows(ApiException.class,()->users.create("guest","访客","pw",UserRole.GUEST,false)).code()).isEqualTo("INVALID_USER_ROLE");
    }
    @Test void assignmentsProtectOwnerAndAllowAdminRoleManagementWithoutLostUpdates() {
        assertThat(assertThrows(ApiException.class,()->roles.change(memberId,UserRole.MEMBER,UserRole.ADMIN,member)).code()).isEqualTo("OWNER_REQUIRED");
        assertThat(assertThrows(ApiException.class,()->roles.change(ownerId,UserRole.OWNER,UserRole.MEMBER,owner)).code()).isEqualTo("OWNER_ROLE_FIXED");
        assertThat(assertThrows(ApiException.class,()->roles.change(memberId,UserRole.MEMBER,UserRole.OWNER,owner)).code()).isEqualTo("OWNER_ROLE_FIXED");
        assertThat(roles.change(memberId,UserRole.MEMBER,UserRole.ADMIN,owner).role()).isEqualTo(UserRole.ADMIN);
        assertThat(assertThrows(ApiException.class,()->roles.change(memberId,UserRole.MEMBER,UserRole.ADMIN,owner)).code()).isEqualTo("USER_ROLE_CONFLICT");
    }
    MockHttpServletResponse request(String name, String uri) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(name,null,List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        var response=new MockHttpServletResponse();
        new RolePermissionFilter(users,permissions).doFilter(new MockHttpServletRequest("GET",uri),response,(req,res)->res.getWriter().write("allowed")); return response;
    }
    @Test void directApiAndHistoricalSessionsUseCurrentRoleAndGrantsWithoutRelogin() throws Exception {
        assertThat(request("admin","/api/v1/users").getStatus()).isEqualTo(200);
        assertThat(assertThrows(ApiException.class,()->permissions.update(with(UserRole.MEMBER,"settings.users.view"),admin)).code()).isEqualTo("INVALID_ROLE_POLICY");
        assertThat(request("member","/api/v1/users").getStatus()).isEqualTo(403);
        permissions.update(without(UserRole.MEMBER,"library.upload"),owner);
        assertThat(request("member","/api/v1/book-uploads").getStatus()).isEqualTo(403);
        roles.change(adminId,UserRole.ADMIN,UserRole.MEMBER,owner);
        assertThat(request("admin","/api/v1/role-permissions").getStatus()).isEqualTo(403);
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream().map(a -> a.getAuthority()).toList()).containsExactly("ROLE_MEMBER");
        users.toggleStatus(memberId);
        assertThat(request("member","/api/v1/books").getStatus()).isEqualTo(401);
    }
    @Test void downloadGrantDoesNotAuthorizeReaderStreamAndSignedInQueryCannotUsePublicListAsFallback() throws Exception {
        permissions.update(without(UserRole.MEMBER, "reader.read"), owner);
        assertThat(request("member", "/api/v1/books/00000000-0000-0000-0000-000000000001/download").getStatus()).isEqualTo(200);
        assertThat(request("member", "/api/v1/books/00000000-0000-0000-0000-000000000001/content").getStatus()).isEqualTo(403);

        permissions.update(without(UserRole.MEMBER, "library.query"), owner);
        assertThat(request("member", "/api/v1/display-books").getStatus()).isEqualTo(403);
        SecurityContextHolder.getContext().setAuthentication(new org.springframework.security.authentication.AnonymousAuthenticationToken(
            "anonymous-test", "anonymous", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));
        var response = new MockHttpServletResponse();
        new RolePermissionFilter(users, permissions).doFilter(new MockHttpServletRequest("GET", "/api/v1/display-books"), response,
            (req, res) -> res.getWriter().write("allowed"));
        assertThat(response.getStatus()).isEqualTo(200);
    }
    @Test void savedFilePreviewsCannotBypassRevokedActionOrMemberCeiling() {
        var operations=mock(FileOperationRepository.class);
        var service=new FileOperationService(mock(BookRepository.class),mock(LibraryRootRepository.class),users,operations,mock(PathPolicy.class),mock(FileFingerprints.class),mock(FileLeaseRepository.class),mock(RecycleBinRepository.class),mock(FileVersionRepository.class),permissions);
        var token=UUID.randomUUID(); var preview=new FileOperationRepository.PreviewRecord(token,memberId,FileOperationType.TRASH,UUID.randomUUID(),null,null,null,null,"book.epub",null,"fingerprint",0,"[]","[]",java.time.OffsetDateTime.now().plusMinutes(1));
        when(operations.findIdempotency(any(),any())).thenReturn(Optional.empty()); when(operations.findPreview(token)).thenReturn(Optional.of(preview));
        permissions.update(with(UserRole.MEMBER,"library.trash"),owner);
        permissions.update(without(UserRole.MEMBER,"library.trash"),owner);
        assertThat(assertThrows(ApiException.class,()->service.execute(new FileOperationModels.ExecuteRequest(token,"fingerprint"),"rbac-test",member)).code()).isEqualTo("PERMISSION_DENIED");
        assertThat(assertThrows(ApiException.class,()->service.preview(new FileOperationModels.PreviewRequest(null,FileOperationType.MOVE,null,null,"fp",null,null),member)).code()).isEqualTo("PERMISSION_DENIED");
        verify(operations,never()).create(any(),any(),any());
    }
    @Test void operationHistoryPagesReachBeyondTheOldRecentLimitWithStableTieOrdering() {
        var history = new FileOperationRepository(db, new com.elexvx.humite.config.HumiteProperties(null,null,null,null,null,null,null,null,null,null,null));
        for (int i=0;i<121;i++) db.execute("insert into file_operations(id,idempotency_key,requested_by,operation_type,status,source_path,expected_fingerprint,created_at) values (?,?,?,'RENAME','SUCCEEDED',?,'test',timestamp with time zone '2026-10-22 00:00:00+00')",
            new UUID(0,i+1),"page-fixture-"+i,ownerId,"test-"+i+".epub");
        assertThat(history.count()).isEqualTo(121);
        var seen=new HashSet<UUID>();
        for (int page=0;page<13;page++) for (var row:history.page(page,10)) assertThat(seen.add(row.id())).isTrue();
        assertThat(seen).hasSize(121);
        assertThat(history.page(0,10).getFirst().id()).isEqualTo(new UUID(0,121));
        assertThat(history.page(12,10)).hasSize(1);
        assertThat(history.page(13,10)).isEmpty();
    }

}
