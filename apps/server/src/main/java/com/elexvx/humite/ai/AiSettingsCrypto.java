package com.elexvx.humite.ai;

import com.elexvx.humite.common.HumiteMessages;
import com.elexvx.humite.common.MasterKeyTextCipher;
import com.elexvx.humite.common.SettingsTextCipher;
import com.elexvx.humite.config.HumiteProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

// 实例配置密钥派生 AES 密钥，每次保存使用新 IV；未配置密钥时不降级明文保存。
// Derives the AES key from instance configuration and uses a fresh IV per save; missing keys never fall back to plaintext storage.
@Service
public class AiSettingsCrypto implements SettingsTextCipher {
    private final MasterKeyTextCipher delegate;

    public AiSettingsCrypto(HumiteProperties properties) {
        this(properties, (HumiteMessages) null);
    }

    @Autowired
    public AiSettingsCrypto(HumiteProperties properties, ObjectProvider<HumiteMessages> messagesProvider) {
        this(properties, messagesProvider == null ? null : messagesProvider.getIfAvailable());
    }

    private AiSettingsCrypto(HumiteProperties properties, HumiteMessages messages) {
        this.delegate = new MasterKeyTextCipher(
                properties.ai().settingsEncryptionKey(),
                messages,
                "error.ai.crypto.missing_key",
                "error.ai.crypto.encrypt_failed",
                "error.ai.crypto.invalid_format",
                "error.ai.crypto.decrypt_failed");
    }

    @Override
    public String encrypt(String value) {
        return delegate.encrypt(value);
    }

    @Override
    public String decrypt(String value) {
        return delegate.decrypt(value);
    }

    @Override
    public boolean isConfigured() {
        return delegate.isConfigured();
    }
}
