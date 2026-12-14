package com.elexvx.humite.users;

/** Outbound port for requesting graceful session revocation for a username. */
public interface SessionRevocationPort {
    void requestRevocation(String username);
}
