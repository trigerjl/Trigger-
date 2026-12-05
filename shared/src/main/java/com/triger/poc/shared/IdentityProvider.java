package com.triger.poc.shared;

/**
 * Абстракция идентичности устройства и подписи.
 * Android: DeviceIdentity (EC P-256 в Keystore). iOS: Keychain + CryptoKit.
 */
public interface IdentityProvider {

    /** Адрес кошелька устройства. */
    String getAddress();

    /** Стабильный идентификатор устройства. */
    String getDeviceId();

    /** Подписывает байты приватным ключом устройства. */
    byte[] sign(byte[] payload);
}
