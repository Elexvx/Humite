package com.elexvx.humite.filemanagement;

import java.util.List;

/** Read-only port for querying paginated upload task history entries. */
public interface UploadTaskHistoryPort<E extends UploadHistoryEntryView> {
    List<E> page(int limit, long offset);
    long count();
}
