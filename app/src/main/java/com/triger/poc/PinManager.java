package com.triger.poc;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.biometric.BiometricManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class PinManager {

    public static final String PREFS_NAME = "triger_security";
    public static final String KEY_PIN_HASH = "pin_hash";

    private static final String KEY_PIN_SALT = "pin_salt";
    private static final String KEY_PIN_ITERATIONS = "pin_iterations";
    private static final String KEY_FAILED_ATTEMPTS = "pin_failed_attempts";
    private static final String KEY_LOCK_UNTIL = "pin_lock_until";
    private static final int PIN_ITERATIONS = 210_000;
    private static final int SALT_BYTES = 16;
    private static final int MAX_ATTEMPTS = 5;
    private static final long BASE_LOCK_MS = 30_000L;

    private static volatile boolean unlocked = false;

    private PinManager() {
    }

    public static void setPin(Context context, String pin) {
        if (context == null || !isValidPin(pin)) {
            return;
        }
        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);
        byte[] hash = derive(pin, salt, PIN_ITERATIONS);
        if (hash == null) {
            return;
        }
        SharedPreferences.Editor editor = prefs(context).edit()
                .putString(KEY_PIN_SALT, Base64.getEncoder().encodeToString(salt))
                .putString(KEY_PIN_HASH, Base64.getEncoder().encodeToString(hash))
                .putInt(KEY_PIN_ITERATIONS, PIN_ITERATIONS)
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCK_UNTIL, 0L);
        editor.apply();
        unlocked = true;
    }

    public static boolean checkPin(Context context, String pin) {
        if (context == null || pin == null || isLockedOut(context)) {
            return false;
        }
        SharedPreferences prefs = prefs(context);
        String saltEncoded = prefs.getString(KEY_PIN_SALT, "");
        String hashEncoded = prefs.getString(KEY_PIN_HASH, "");
        boolean ok;
        boolean legacy = false;
        if (saltEncoded == null || saltEncoded.isEmpty()
                || hashEncoded == null || hashEncoded.isEmpty()) {
            ok = checkLegacyPin(hashEncoded, pin);
            legacy = ok;
        } else {
            try {
                byte[] salt = Base64.getDecoder().decode(saltEncoded);
                byte[] expected = Base64.getDecoder().decode(hashEncoded);
                int iterations = prefs.getInt(KEY_PIN_ITERATIONS, PIN_ITERATIONS);
                byte[] actual = derive(pin, salt, iterations);
                ok = actual != null && MessageDigest.isEqual(expected, actual);
            } catch (IllegalArgumentException e) {
                ok = false;
            }
        }
        if (ok) {
            prefs.edit()
                    .putInt(KEY_FAILED_ATTEMPTS, 0)
                    .putLong(KEY_LOCK_UNTIL, 0L)
                    .apply();
            if (legacy) {
                setPin(context, pin);
            }
            return true;
        }
        int failed = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1;
        SharedPreferences.Editor editor = prefs.edit().putInt(KEY_FAILED_ATTEMPTS, failed);
        if (failed >= MAX_ATTEMPTS) {
            long factor = 1L << Math.min(4, Math.max(0, failed - MAX_ATTEMPTS));
            editor.putLong(KEY_LOCK_UNTIL, System.currentTimeMillis()
                    + BASE_LOCK_MS * factor);
        }
        editor.apply();
        return false;
    }

    public static boolean isPinSet(Context context) {
        if (context == null) {
            return false;
        }
        SharedPreferences prefs = prefs(context);
        String stored = prefs.getString(KEY_PIN_HASH, "");
        return stored != null && !stored.isEmpty();
    }

    public static boolean isLockedOut(Context context) {
        if (context == null) {
            return false;
        }
        long until = prefs(context).getLong(KEY_LOCK_UNTIL, 0L);
        return until > System.currentTimeMillis();
    }

    public static int getRemainingAttempts(Context context) {
        if (context == null) {
            return 0;
        }
        SharedPreferences prefs = prefs(context);
        return Math.max(0, MAX_ATTEMPTS - prefs.getInt(KEY_FAILED_ATTEMPTS, 0));
    }

    public static long getLockUntilMs(Context context) {
        return context == null ? 0L : prefs(context).getLong(KEY_LOCK_UNTIL, 0L);
    }

    /** Доступна ли настроенная на устройстве сильная биометрия. */
    public static boolean isBiometricAvailable(Context context) {
        if (context == null) {
            return false;
        }
        try {
            return BiometricManager.from(context).canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    == BiometricManager.BIOMETRIC_SUCCESS;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void clearPin(Context context) {
        if (context == null) {
            return;
        }
        prefs(context).edit()
                .remove(KEY_PIN_HASH)
                .remove(KEY_PIN_SALT)
                .remove(KEY_PIN_ITERATIONS)
                .remove(KEY_FAILED_ATTEMPTS)
                .remove(KEY_LOCK_UNTIL)
                .apply();
        unlocked = true;
    }

    public static boolean isValidPin(String pin) {
        return pin != null && pin.matches("\\d{4,6}");
    }

    public static boolean isUnlocked() {
        return unlocked;
    }

    public static void markUnlocked() {
        unlocked = true;
    }

    public static void lock() {
        unlocked = false;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static boolean checkLegacyPin(String stored, String pin) {
        if (stored == null || stored.isEmpty()) {
            return false;
        }
        String candidate = sha256(pin);
        if (!MessageDigest.isEqual(
                stored.getBytes(StandardCharsets.UTF_8),
                candidate.getBytes(StandardCharsets.UTF_8))) {
            return false;
        }
        return true;
    }

    private static byte[] derive(String pin, byte[] salt, int iterations) {
        char[] chars = pin.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(chars, salt, iterations, 256);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return factory.generateSecret(spec).getEncoded();
        } catch (Exception e) {
            return null;
        } finally {
            Arrays.fill(chars, '\0');
            spec.clearPassword();
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
