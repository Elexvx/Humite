package com.elexvx.humite.users;

import java.io.IOException;
import java.util.UUID;

/** Outbound port for cleaning up or transferring private storage directories after user deletion. */
public interface PrivateStorageCleanupPort {
    void deleteOwnerDirectory(String area, UUID owner) throws IOException;

    void moveOwnerDirectory(String area, UUID fromOwner, UUID toOwner) throws IOException;
}
