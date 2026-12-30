package com.elexvx.humite.users;

import com.elexvx.humite.audit.AuditService;
import com.elexvx.humite.common.ApiException;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Application service encapsulating user lifecycle administration, role-hierarchy checks,
 * replacement-owner calculation, and structured JSON audit recording.
 */
@Service
@Profile("api")
public class UserService {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final AuditService audit;
    private final TemporaryPasswordPort passwordPolicy;
    private final SessionRevocationPort sessions;
    private final RolePermissionPort permissions;
    private final UserRoleService roles;

    @Autowired
    public UserService(
            UserRepository users,
            PasswordEncoder passwords,
            AuditService audit,
            TemporaryPasswordPort passwordPolicy,
            SessionRevocationPort sessions,
            ObjectProvider<RolePermissionPort> permissionsProvider,
            ObjectProvider<UserRoleService> rolesProvider) {
        this(
                users,
                passwords,
                audit,
                passwordPolicy,
                sessions,
                permissionsProvider == null ? null : permissionsProvider.getIfAvailable(),
                rolesProvider == null ? null : rolesProvider.getIfAvailable());
    }

    public UserService(
            UserRepository users,
            PasswordEncoder passwords,
            AuditService audit,
            TemporaryPasswordPort passwordPolicy,
            SessionRevocationPort sessions,
            RolePermissionPort permissions,
            UserRoleService roles) {
        this.users = users;
        this.passwords = passwords;
        this.audit = audit;
        this.passwordPolicy = passwordPolicy;
        this.sessions = sessions;
        this.permissions = permissions;
        this.roles = roles;
    }

    public record CreatedAccount(HumiteUser user, String temporaryPassword) {}

    public record IssuedTemporaryPassword(String username, String temporaryPassword) {}

    public List<HumiteUser> list() {
        return users.findAll();
    }

    @Transactional(rollbackFor = Exception.class)
    public CreatedAccount create(String username, String displayName, UserRole role, Principal principal) {
        var actor = actor(principal);
        if (role == UserRole.OWNER) {
            throw ApiException.localizedForbidden("OWNER_CREATION_FORBIDDEN", "error.user.owner_creation_forbidden");
        }
        if (role == UserRole.GUEST) {
            throw ApiException.localizedBadRequest("INVALID_USER_ROLE", "error.user.guest_role_not_assignable");
        }
        if (role == UserRole.ADMIN && actor.role() != UserRole.OWNER && !hasGrant(principal, "roles.manage")) {
            throw ApiException.localizedForbidden("OWNER_REQUIRED", "error.user.owner_required_create_admin");
        }
        if (users.findByUsername(username).isPresent()) {
            throw ApiException.localizedConflict("USERNAME_EXISTS", "error.user.username_exists");
        }
        String temporaryPassword = passwordPolicy.temporaryPassword();
        var user = users.create(username, displayName, passwords.encode(temporaryPassword), role, true);
        audit.record(actor.id(), "USER_CREATED", "USER", user.id().toString(), null, null, null, null, "SUCCEEDED", "{}");
        return new CreatedAccount(user, temporaryPassword);
    }

    @Transactional(rollbackFor = Exception.class)
    public HumiteUser toggleStatus(UUID id, Principal principal) {
        var actor = actor(principal);
        var target = users.findById(id)
                .orElseThrow(() -> ApiException.localizedNotFound("USER_NOT_FOUND", "error.user.not_found"));
        ensureCanManage(actor, target, principal);
        if (target.role() == UserRole.OWNER) {
            throw ApiException.localizedForbidden("OWNER_DISABLE_FORBIDDEN", "error.user.owner_disable_forbidden");
        }
        if (target.id().equals(actor.id())) {
            throw ApiException.localizedConflict("SELF_DISABLE_FORBIDDEN", "error.user.self_disable_forbidden");
        }
        var updated = users.toggleStatus(id);
        audit.record(
                actor.id(),
                "USER_STATUS_CHANGED",
                "USER",
                target.id().toString(),
                null,
                null,
                null,
                null,
                "SUCCEEDED",
                JSON.writeValueAsString(Map.of("status", updated.status().name())));
        return updated;
    }

    @Transactional(rollbackFor = Exception.class)
    public IssuedTemporaryPassword resetTemporaryPassword(UUID id, Principal principal) {
        var actor = actor(principal);
        var target = users.findById(id)
                .orElseThrow(() -> ApiException.localizedNotFound("USER_NOT_FOUND", "error.user.not_found"));
        ensureCanManage(actor, target, principal);
        if (target.id().equals(actor.id())) {
            throw ApiException.localizedConflict("SELF_RESET_FORBIDDEN", "error.user.self_reset_forbidden");
        }
        String temporaryPassword = passwordPolicy.temporaryPassword();
        users.setTemporaryPassword(id, passwords.encode(temporaryPassword));
        audit.record(
                actor.id(),
                "USER_TEMPORARY_PASSWORD_RESET",
                "USER",
                id.toString(),
                null,
                null,
                null,
                null,
                "SUCCEEDED",
                "{}");
        return new IssuedTemporaryPassword(target.username(), temporaryPassword);
    }

    @Transactional(rollbackFor = Exception.class)
    public void revokeSessions(UUID id, Principal principal) {
        var actor = actor(principal);
        var target = users.findById(id)
                .orElseThrow(() -> ApiException.localizedNotFound("USER_NOT_FOUND", "error.user.not_found"));
        ensureCanManage(actor, target, principal);
        if (target.id().equals(actor.id())) {
            throw ApiException.localizedConflict("SELF_REVOKE_FORBIDDEN", "error.user.self_revoke_forbidden");
        }
        sessions.requestRevocation(target.username());
        audit.record(
                actor.id(),
                "USER_SESSIONS_REVOKED",
                "USER",
                id.toString(),
                null,
                null,
                null,
                null,
                "SUCCEEDED",
                "{}");
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(UUID id, Principal principal) {
        var actor = actor(principal);
        var target = users.findById(id)
                .orElseThrow(() -> ApiException.localizedNotFound("USER_NOT_FOUND", "error.user.not_found"));
        ensureCanManage(actor, target, principal);
        if (target.role() == UserRole.OWNER) {
            throw ApiException.localizedForbidden("OWNER_DELETE_FORBIDDEN", "error.user.owner_delete_forbidden");
        }
        if (target.id().equals(actor.id())) {
            throw ApiException.localizedConflict("SELF_DELETE_FORBIDDEN", "error.user.self_delete_forbidden");
        }
        UUID replacementOwnerId = users.findOwner()
                .map(HumiteUser::id)
                .filter(ownerId -> !ownerId.equals(target.id()))
                .orElse(actor.id());
        users.deleteUser(target.id(), replacementOwnerId, target.username());
        audit.record(
                actor.id(),
                "USER_DELETED",
                "USER",
                target.id().toString(),
                null,
                null,
                null,
                null,
                "SUCCEEDED",
                JSON.writeValueAsString(Map.of("username", target.username() == null ? "" : target.username())));
    }

    @Transactional(rollbackFor = Exception.class)
    public HumiteUser changeRole(UUID id, UserRole expectedRole, UserRole role, Principal principal) {
        return roles.change(id, expectedRole, role, principal);
    }

    private HumiteUser actor(Principal principal) {
        return users.findByUsername(principal.getName()).orElseThrow();
    }

    private void ensureCanManage(HumiteUser actor, HumiteUser target, Principal principal) {
        if (actor.role() != UserRole.OWNER && !hasGrant(principal, "roles.manage") && target.role() != UserRole.MEMBER) {
            throw ApiException.localizedForbidden("OWNER_REQUIRED", "error.user.admin_only_members");
        }
    }

    private boolean hasGrant(Principal principal, String code) {
        return permissions != null && permissions.snapshot(principal).grants().contains(code);
    }
}
