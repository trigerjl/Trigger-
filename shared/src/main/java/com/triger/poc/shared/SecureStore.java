package com.triger.poc.shared;

/**
 * Абстракция защищённого хранилища секретов.
 * Android: Keystore/EncryptedSharedPreferences. iOS: Keychain/Secure Enclave.
 */
public interface SecureStore {

    String getSecret(String key);

    void putSecret(String key, String value);

    void removeSecret(String key);
}
