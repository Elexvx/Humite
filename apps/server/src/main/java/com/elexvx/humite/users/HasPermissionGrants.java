package com.elexvx.humite.users;

import java.util.Set;

/** Permission snapshot view exposed to users-module services without depending on auth. */
public interface HasPermissionGrants {
    Set<String> grants();
}
