package com.elexvx.humite.catalog;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Read-only lookup port for configured library storage roots. */
public interface LibraryRootLookupPort<R extends LibraryRootView> {
    List<R> findAll();
    Optional<R> findById(UUID id);
    Optional<R> findByName(String name);
}
