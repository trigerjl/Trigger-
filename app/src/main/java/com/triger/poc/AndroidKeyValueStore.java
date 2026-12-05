package com.triger.poc;

import android.content.Context;
import android.content.SharedPreferences;

import com.triger.poc.shared.KeyValueStore;

import java.util.HashSet;
import java.util.Set;

/** Android-реализация {@link KeyValueStore} поверх SharedPreferences. */
public final class AndroidKeyValueStore implements KeyValueStore {

    private final SharedPreferences prefs;

    public AndroidKeyValueStore(Context context, String name) {
        if (context == null) {
            throw new IllegalArgumentException("context == null");
        }
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    @Override
    public String get(String key, String fallback) {
        return prefs.getString(key, fallback);
    }

    @Override
    public int getInt(String key, int fallback) {
        return prefs.getInt(key, fallback);
    }

    @Override
    public void put(String key, String value) {
        prefs.edit().putString(key, value).apply();
    }

    @Override
    public void putInt(String key, int value) {
        prefs.edit().putInt(key, value).apply();
    }

    @Override
    public void remove(String key) {
        prefs.edit().remove(key).apply();
    }

    @Override
    public boolean contains(String key) {
        return prefs.contains(key);
    }

    @Override
    public Set<String> keys() {
        return new HashSet<>(prefs.getAll().keySet());
    }

    @Override
    public void clear() {
        prefs.edit().clear().apply();
    }
}
