package com.triger.poc;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

/**
 * Единое шифрованное хранилище для секретов приложения (приватные ключи,
 * сид-фразы, ключ Iroh, ключи эскроу).
 *
 * Мастер-ключ создаётся и хранится в Android Keystore (AES256_GCM), поэтому
 * сами данные на диске зашифрованы AES256-SIV (ключи) / AES256-GCM (значения).
 */
public final class SecurePrefs {

    private static final String TAG = "SecurePrefs";
    private static final String FILE_NAME = "triger_encrypted_prefs";

    private static volatile SharedPreferences instance;
    private static volatile boolean encrypted;

    private SecurePrefs() {
    }

    /** true, если секреты реально хранятся в EncryptedSharedPreferences. */
    public static boolean isEncrypted(Context context) {
        if (context == null) {
            return false;
        }
        get(context);
        return encrypted;
    }

    public static SharedPreferences get(Context context) {
        if (context == null) {
            return null;
        }
        SharedPreferences cached = instance;
        if (cached != null) {
            return cached;
        }
        synchronized (SecurePrefs.class) {
            if (instance == null) {
                instance = create(context.getApplicationContext());
            }
            return instance;
        }
    }

    private static SharedPreferences create(Context appContext) {
        try {
            MasterKey masterKey = new MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();
            SharedPreferences prefs = EncryptedSharedPreferences.create(
                    appContext,
                    FILE_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
            encrypted = true;
            return prefs;
        } catch (Throwable t) {
            // Keystore может быть недоступен на отдельных прошивках/эмуляторах.
            // Не роняем приложение, но фиксируем деградацию в логах.
            Log.e(TAG, "EncryptedSharedPreferences unavailable, using plain fallback", t);
            encrypted = false;
            return appContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE);
        }
    }
}
