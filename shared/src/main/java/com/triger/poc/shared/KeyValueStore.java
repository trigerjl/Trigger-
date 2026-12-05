package com.triger.poc.shared;

/**
 * Абстракция простого хранилища "ключ-значение".
 * Android: SharedPreferences. iOS: UserDefaults.
 */
public interface KeyValueStore {

    String get(String key, String fallback);

    void put(String key, String value);

    void remove(String key);

    boolean contains(String key);
}
