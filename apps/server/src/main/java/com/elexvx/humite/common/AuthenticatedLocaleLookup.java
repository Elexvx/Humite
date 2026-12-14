package com.elexvx.humite.common;

import java.util.Optional;

/** Port for resolving an authenticated user's preferred language without coupling common to users. */
public interface AuthenticatedLocaleLookup {
    Optional<? extends HasPreferredLanguage> findByUsername(String username);
}
