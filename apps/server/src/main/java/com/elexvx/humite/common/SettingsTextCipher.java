package com.elexvx.humite.common;

/** Symmetric secret encryption port for persisted external service credentials (AI, SMTP). */
public interface SettingsTextCipher {
    boolean isConfigured();

    String encrypt(String value);

    String decrypt(String value);
}
