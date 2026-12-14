package com.elexvx.humite.common;

import java.util.UUID;

/** Domain event emitted after a user account is deleted so storage modules clean up private directories. */
public record UserStorageCleanupEvent(
        UUID deletedUserId,
        UUID replacementOwnerId,
        boolean moveArticleAssets) {}
