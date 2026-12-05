package com.triger.poc.shared;

import java.util.Set;

/**
 * Абстракция простого хранилища "ключ-значение".
 * Android: SharedPreferences. iOS: UserDefaults.
 */
public interface KeyValueStore {

    String get(String key, String fallback);

    int getInt(String key, int fallback);

    void put(String key, String value);

    void putInt(String key, int value);

    void remove(String key);

    boolean contains(String key);

    Set<String> keys();

    void clear();
}
