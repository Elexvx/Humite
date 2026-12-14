package com.elexvx.humite.common;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Reusable AES-256-GCM settings secret cipher backed by an instance master key.
 * Uses a fresh 96-bit random IV on every encryption and never falls back to plaintext.
 */
public final class MasterKeyTextCipher implements SettingsTextCipher {
    private static final String PREFIX = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();
    private final HumiteMessages messages;
    private final String missingKeyMessageKey;
    private final String encryptFailedMessageKey;
    private final String invalidFormatMessageKey;
    private final String decryptFailedMessageKey;

    public MasterKeyTextCipher(
            String configuredSecret,
            HumiteMessages messages,
            String missingKeyMessageKey,
            String encryptFailedMessageKey,
            String invalidFormatMessageKey,
            String decryptFailedMessageKey) {
        this.key = (configuredSecret == null || configuredSecret.isBlank())
                ? null
                : new SecretKeySpec(Digests.sha256Bytes(configuredSecret), "AES");
        this.messages = messages == null ? HumiteMessages.defaultInstance() : messages;
        this.missingKeyMessageKey = missingKeyMessageKey;
        this.encryptFailedMessageKey = encryptFailedMessageKey;
        this.invalidFormatMessageKey = invalidFormatMessageKey;
        this.decryptFailedMessageKey = decryptFailedMessageKey;
    }

    @Override
    public boolean isConfigured() {
        return key != null;
    }

    @Override
    public String encrypt(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, requireKey(), new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return PREFIX
                    + Base64.getUrlEncoder().withoutPadding().encodeToString(iv)
                    + "."
                    + Base64.getUrlEncoder().withoutPadding().encodeToString(encrypted);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(messages.get(encryptFailedMessageKey), exception);
        }
    }

    @Override
    public String decrypt(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        if (!value.startsWith(PREFIX)) {
            throw new IllegalArgumentException(messages.get(invalidFormatMessageKey));
        }
        try {
            String[] parts = value.substring(PREFIX.length()).split("\\.", 2);
            if (parts.length != 2) {
                throw new IllegalArgumentException(messages.get(invalidFormatMessageKey));
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    requireKey(),
                    new GCMParameterSpec(TAG_BITS, Base64.getUrlDecoder().decode(parts[0])));
            return new String(
                    cipher.doFinal(Base64.getUrlDecoder().decode(parts[1])),
                    StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw new IllegalArgumentException(messages.get(decryptFailedMessageKey), exception);
        }
    }

    private SecretKeySpec requireKey() {
        if (key == null) {
            throw new IllegalStateException(messages.get(missingKeyMessageKey));
        }
        return key;
    }
}
