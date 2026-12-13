package com.elexvx.humite.auth;

import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.common.Digests;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Instance key stays outside the database; each encrypted secret is bound to its user. */
@Component
public class TwoFactorCrypto {
    private static final String KEY_ALGORITHM = "AES";
    private static final String CIPHER_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public TwoFactorCrypto(@Value("${humite.two-factor-encryption-key:}") String configured) {
        if (configured == null || configured.isBlank()) {
            this.key = null;
            return;
        }
        this.key = new SecretKeySpec(Digests.sha256Bytes(configured), KEY_ALGORITHM);
    }

    public boolean configured() {
        return key != null;
    }

    public String encrypt(UUID user, String secret) {
        if (key == null) {
            throw ApiException.localizedConflict("TWO_FACTOR_UNCONFIGURED", "error.two_factor.encryption_key_missing");
        }
        try {
            byte[] iv = new byte[GCM_IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(user.toString().getBytes(StandardCharsets.UTF_8));
            byte[] ciphertext = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(iv)
                    + "."
                    + Base64.getEncoder().encodeToString(ciphertext);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public String decrypt(UUID user, String encrypted) {
        if (key == null) {
            throw ApiException.localizedConflict("TWO_FACTOR_UNCONFIGURED", "error.two_factor.unconfigured");
        }
        try {
            String[] parts = encrypted.split("\\.", 2);
            Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, Base64.getDecoder().decode(parts[0])));
            cipher.updateAAD(user.toString().getBytes(StandardCharsets.UTF_8));
            byte[] plaintext = cipher.doFinal(Base64.getDecoder().decode(parts[1]));
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException | IndexOutOfBoundsException exception) {
            throw ApiException.localizedConflict("TWO_FACTOR_KEY_UNAVAILABLE", "error.two_factor.key_unavailable");
        }
    }
}
