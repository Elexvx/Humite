package com.elexvx.humite.users;

import com.elexvx.humite.audit.AuditService;
import com.elexvx.humite.common.ApiException;
import java.security.Principal;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class UserRoleService {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final UserRepository users;
    private final AuditService audit;
    private final RolePermissionPort permissions;

    public UserRoleService(UserRepository users, AuditService audit) {
        this(users, audit, (RolePermissionPort) null);
    }

    @Autowired
    public UserRoleService(
            UserRepository users,
            AuditService audit,
            ObjectProvider<RolePermissionPort> permissionsProvider) {
        this(users, audit, permissionsProvider == null ? null : permissionsProvider.getIfAvailable());
    }

    UserRoleService(UserRepository users, AuditService audit, RolePermissionPort permissions) {
        this.users = users;
        this.audit = audit;
        this.permissions = permissions;
    }

    @Transactional(rollbackFor = Exception.class)
    public HumiteUser change(UUID id, UserRole expectedRole, UserRole role, Principal principal) {
        var actor = users.findByUsername(principal.getName()).orElseThrow();
        var target = users.findById(id)
                .orElseThrow(() -> ApiException.localizedNotFound("USER_NOT_FOUND", "error.user.not_found"));
        boolean permitted = actor.status() == UserStatus.ACTIVE
                && (actor.role() == UserRole.OWNER
                        || (permissions != null && permissions.snapshot(principal).grants().contains("roles.manage")));
        if (!permitted) {
            throw ApiException.localizedForbidden("OWNER_REQUIRED", "error.user.owner_required_role_change");
        }
        if (target.role() == UserRole.OWNER || role == UserRole.OWNER || actor.id().equals(id)) {
            throw ApiException.localizedForbidden("OWNER_ROLE_FIXED", "error.user.owner_role_fixed_entry");
        }
        if (role == UserRole.GUEST || expectedRole == UserRole.GUEST) {
            throw ApiException.localizedBadRequest("INVALID_USER_ROLE", "error.user.guest_role_not_assignable");
        }
        var updated = users.changeRole(id, expectedRole, role);
        audit.record(
                actor.id(),
                "USER_ROLE_CHANGED",
                "USER",
                id.toString(),
                null,
                null,
                null,
                null,
                "SUCCEEDED",
                JSON.writeValueAsString(Map.of("from", expectedRole.name(), "to", role.name())));
        return updated;
    }
}
