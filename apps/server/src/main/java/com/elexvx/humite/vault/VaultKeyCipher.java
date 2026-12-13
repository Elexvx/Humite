package com.elexvx.humite.vault;

import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.common.Digests;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Domain-separated instance key; ciphertext is bound to both user and canonical envelope. */
@Component
public class VaultKeyCipher {
    private static final String DOMAIN = "humite:vault:content-key:v1";
    private static final String LEGACY_DOMAIN = "silvae:vault:content-key:v1";
    private static final String KEY_ALGORITHM = "AES";
    private static final String CIPHER_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int MASTER_KEY_BYTES = 32;

    private final SecretKeySpec key;
    private final SecretKeySpec legacyKey;
    private final SecureRandom random = new SecureRandom();

    public VaultKeyCipher(@Value("${humite.two-factor-encryption-key:}") String configured) {
        key = derive(configured, DOMAIN);
        legacyKey = derive(configured, LEGACY_DOMAIN);
    }

    private static SecretKeySpec derive(String configured, String domain) {
        if (configured == null || configured.isBlank()) {
            return null;
        }
        return new SecretKeySpec(Digests.sha256Bytes(domain + "\0" + configured), KEY_ALGORITHM);
    }

    private byte[] aad(String domain, UUID user, String envelope) {
        return (domain + ":" + user + ":" + envelope).getBytes(StandardCharsets.UTF_8);
    }

    private void requireKey() {
        if (key == null) {
            throw ApiException.localizedConflict("VAULT_KEY_UNAVAILABLE", "error.vault.key_unavailable");
        }
    }

    public String encrypt(UUID user, String envelope, byte[] master) {
        requireKey();
        try {
            byte[] iv = new byte[GCM_IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(aad(DOMAIN, user, envelope));
            return Base64.getEncoder().encodeToString(iv)
                    + "."
                    + Base64.getEncoder().encodeToString(cipher.doFinal(master));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public byte[] decrypt(UUID user, String envelope, String encrypted) {
        requireKey();
        try {
            return decryptWith(key, DOMAIN, user, envelope, encrypted);
        } catch (GeneralSecurityException | IllegalArgumentException | IndexOutOfBoundsException first) {
            try {
                // Existing unversioned records derive their key and AAD from the released domain.
                return decryptWith(legacyKey, LEGACY_DOMAIN, user, envelope, encrypted);
            } catch (GeneralSecurityException | IllegalArgumentException | IndexOutOfBoundsException exception) {
                throw ApiException.localizedConflict("VAULT_KEY_UNAVAILABLE", "error.vault.key_decrypt_failed");
            }
        }
    }

    private byte[] decryptWith(SecretKeySpec selectedKey, String domain, UUID user, String envelope, String encrypted)
            throws GeneralSecurityException {
        if (encrypted == null) {
            throw new IllegalArgumentException("Missing ciphertext");
        }
        String[] parts = encrypted.split("\\.", 2);
        Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, selectedKey, new GCMParameterSpec(GCM_TAG_BITS, Base64.getDecoder().decode(parts[0])));
        cipher.updateAAD(aad(domain, user, envelope));
        byte[] master = cipher.doFinal(Base64.getDecoder().decode(parts[1]));
        if (master.length != MASTER_KEY_BYTES) {
            Arrays.fill(master, (byte) 0);
            throw new GeneralSecurityException();
        }
        return master;
    }
}
