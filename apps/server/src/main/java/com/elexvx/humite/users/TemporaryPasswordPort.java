package com.elexvx.humite.users;

/** Outbound port for generating policy-compliant temporary passwords when creating or resetting users. */
public interface TemporaryPasswordPort {
    String temporaryPassword();
}
