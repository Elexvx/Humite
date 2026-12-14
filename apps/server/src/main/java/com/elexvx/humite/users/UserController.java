package com.elexvx.humite.users;

import com.elexvx.humite.audit.AuditService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("api")
@RequestMapping("/api/v1/users")
@PreAuthorize("isAuthenticated()")
// 薄控制器层仅负责 HTTP 绑定、入参校验与 DTO 映射，业务规则委托至 UserService。
// Thin HTTP controller handling request binding, validation, and DTO mapping while delegating domain rules to UserService.
public class UserController {
    private final UserService service;

    public UserController(UserService service) {
        this.service = service;
    }

    @Autowired
    public UserController(
            ObjectProvider<UserService> serviceProvider,
            ObjectProvider<UserRepository> usersProvider,
            ObjectProvider<PasswordEncoder> passwordsProvider,
            ObjectProvider<AuditService> auditProvider,
            ObjectProvider<TemporaryPasswordPort> passwordPolicyProvider,
            ObjectProvider<SessionRevocationPort> sessionsProvider,
            ObjectProvider<RolePermissionPort> permissionsProvider,
            ObjectProvider<UserRoleService> rolesProvider) {
        UserService existing = serviceProvider == null ? null : serviceProvider.getIfAvailable();
        if (existing != null) {
            this.service = existing;
            return;
        }
        UserRepository users = usersProvider.getObject();
        AuditService audit = auditProvider.getObject();
        RolePermissionPort resolvedPermissions = permissionsProvider == null ? null : permissionsProvider.getIfAvailable();
        UserRoleService resolvedRoles = rolesProvider == null ? null : rolesProvider.getIfAvailable();
        if (resolvedRoles == null) {
            resolvedRoles = new UserRoleService(users, audit, resolvedPermissions);
        }
        this.service = new UserService(
                users,
                passwordsProvider.getObject(),
                audit,
                passwordPolicyProvider.getObject(),
                sessionsProvider.getObject(),
                resolvedPermissions,
                resolvedRoles);
    }

    public UserController(
            UserRepository users,
            PasswordEncoder passwords,
            AuditService audit,
            TemporaryPasswordPort passwordPolicy,
            SessionRevocationPort sessions) {
        this(
                new UserService(
                        users,
                        passwords,
                        audit,
                        passwordPolicy,
                        sessions,
                        null,
                        new UserRoleService(users, audit)));
    }

    public UserController(
            UserRepository users,
            PasswordEncoder passwords,
            AuditService audit,
            TemporaryPasswordPort passwordPolicy,
            SessionRevocationPort sessions,
            ObjectProvider<? extends RolePermissionPort> permissionsProvider) {
        this(
                users,
                passwords,
                audit,
                passwordPolicy,
                sessions,
                permissionsProvider,
                null);
    }

    public UserController(
            UserRepository users,
            PasswordEncoder passwords,
            AuditService audit,
            TemporaryPasswordPort passwordPolicy,
            SessionRevocationPort sessions,
            ObjectProvider<? extends RolePermissionPort> permissionsProvider,
            ObjectProvider<UserRoleService> rolesProvider) {
        RolePermissionPort resolvedPermissions = permissionsProvider == null ? null : permissionsProvider.getIfAvailable();
        UserRoleService resolvedRoles = rolesProvider == null ? null : rolesProvider.getIfAvailable();
        if (resolvedRoles == null) {
            resolvedRoles = new UserRoleService(users, audit, resolvedPermissions);
        }
        this.service = new UserService(
                users,
                passwords,
                audit,
                passwordPolicy,
                sessions,
                resolvedPermissions,
                resolvedRoles);
    }

    @GetMapping
    UserList list() {
        return new UserList(service.list().stream().map(ManagedUser::from).toList());
    }

    @PostMapping
    CreatedUser create(@Valid @RequestBody CreateUser input, Principal principal) {
        var created = service.create(input.username(), input.displayName(), input.role(), principal);
        return new CreatedUser(ManagedUser.from(created.user()), created.temporaryPassword());
    }

    @PatchMapping("/{id}/status")
    ManagedUser toggle(@PathVariable UUID id, Principal principal) {
        return ManagedUser.from(service.toggleStatus(id, principal));
    }

    @PostMapping("/{id}/temporary-password")
    TemporaryPassword resetTemporaryPassword(@PathVariable UUID id, Principal principal) {
        var issued = service.resetTemporaryPassword(id, principal);
        return new TemporaryPassword(issued.username(), issued.temporaryPassword());
    }

    @PostMapping("/{id}/sessions/revoke")
    void revokeSessions(@PathVariable UUID id, Principal principal) {
        service.revokeSessions(id, principal);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id, Principal principal) {
        service.delete(id, principal);
    }

    @PatchMapping("/{id}/role")
    ManagedUser changeRole(@PathVariable UUID id, @Valid @RequestBody RoleChange input, Principal principal) {
        return ManagedUser.from(service.changeRole(id, input.expectedRole(), input.role(), principal));
    }

    public record RoleChange(@NotNull UserRole expectedRole, @NotNull UserRole role) {}

    public record CreateUser(
            @NotBlank @Pattern(regexp = "[a-z0-9._-]{3,80}") String username,
            @NotBlank @Size(max = 120) String displayName,
            @NotNull UserRole role) {}

    public record CreatedUser(ManagedUser user, String temporaryPassword) {}

    public record TemporaryPassword(String username, String temporaryPassword) {}

    public record UserList(List<ManagedUser> items) {}

    public record ManagedUser(
            String id,
            String username,
            String displayName,
            UserRole role,
            UserStatus status,
            boolean mustChangePassword,
            OffsetDateTime createdAt,
            OffsetDateTime lastLoginAt) {
        static ManagedUser from(HumiteUser user) {
            return new ManagedUser(
                    user.id().toString(),
                    user.username(),
                    user.displayName(),
                    user.role(),
                    user.status(),
                    user.mustChangePassword(),
                    user.createdAt(),
                    user.lastLoginAt());
        }
    }
}
