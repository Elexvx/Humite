package com.elexvx.humite.users;

import java.security.Principal;

/** Outbound port for querying effective permission grants from the users domain. */
public interface RolePermissionPort {
    HasPermissionGrants snapshot(Principal principal);
}
