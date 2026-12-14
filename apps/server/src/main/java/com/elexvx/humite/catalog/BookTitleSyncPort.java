package com.elexvx.humite.catalog;

import java.security.Principal;
import java.util.UUID;

/** Outbound port for synchronizing physical book filenames with updated bibliography titles. */
public interface BookTitleSyncPort {
    void synchronize(UUID bookId, String title, Principal principal);
    void synchronize(UUID bookId, String title, Principal principal, boolean skipRenameOnConflict);
}
