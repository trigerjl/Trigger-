package com.triger.poc;

import android.content.Context;
import android.content.SharedPreferences;

import com.triger.poc.shared.SecureStore;

/** Android-реализация {@link SecureStore} поверх {@link SecurePrefs}. */
public final class AndroidSecureStore implements SecureStore {

    private final SharedPreferences prefs;

    public AndroidSecureStore(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("context == null");
        }
        this.prefs = SecurePrefs.get(context.getApplicationContext());
        if (this.prefs == null) {
            throw new IllegalStateException("SecurePrefs unavailable");
        }
    }

    @Override
    public String getSecret(String key) {
        return prefs.getString(key, null);
    }

    @Override
    public void putSecret(String key, String value) {
        prefs.edit().putString(key, value).apply();
    }

    @Override
    public void removeSecret(String key) {
        prefs.edit().remove(key).apply();
    }
}
