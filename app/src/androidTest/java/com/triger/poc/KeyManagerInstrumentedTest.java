package com.triger.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashMap;
import java.util.Map;

/**
 * Проверяет, что ключи создаются/восстанавливаются только в шифрованном
 * хранилище и что legacy-plaintext-секреты безопасно мигрируют при чтении.
 */
@RunWith(AndroidJUnit4.class)
public class KeyManagerInstrumentedTest {

    private static final String PREFS_NAME = "triger_prefs";
    private static final String KEY_ADDRESS = "address";
    private static final String KEY_PRIVATE_KEY = "private_key";
    private static final String KEY_MNEMONIC = "mnemonic";
    private static final String[] SECRET_KEYS = {
            KEY_ADDRESS, KEY_PRIVATE_KEY, KEY_MNEMONIC
    };

    private Context context;
    private SharedPreferences plain;
    private SharedPreferences secure;
    private Map<String, String> plainBackup;
    private Map<String, String> secureBackup;

    @Before
    public void snapshotPreferences() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        plain = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        secure = SecurePrefs.get(context);
        plainBackup = snapshot(plain);
        secureBackup = secure == null ? null : snapshot(secure);
    }

    @After
    public void restorePreferences() {
        restore(plain, plainBackup);
        if (secure != null && secureBackup != null) {
            restore(secure, secureBackup);
        }
    }

    @Test
    public void createsWalletInSecureStorageAndReadsItBack() {
        assumeTrue("Keystore unavailable", SecurePrefs.isEncrypted(context));
        clearSecrets();

        String address = KeyManager.getOrCreateAddress(context);
        assertTrue(TransferManager.isValidAddress(address));

        String privateKey = KeyManager.getPrivateKeyHex(context);
        assertTrue(KeyManager.isValidPrivateKey(privateKey));
        String mnemonic = KeyManager.getMnemonic(context);
        assertTrue(KeyManager.isValidMnemonic(mnemonic));

        assertEquals(address, KeyManager.getOrCreateAddress(context));
        assertEquals(privateKey, KeyManager.getPrivateKeyHex(context));
        assertEquals(mnemonic, KeyManager.getMnemonic(context));
        assertTrue(secure.contains(KEY_PRIVATE_KEY));
        assertTrue(secure.contains(KEY_MNEMONIC));
        assertFalse(plain.contains(KEY_PRIVATE_KEY));
        assertFalse(plain.contains(KEY_MNEMONIC));
    }

    @Test
    public void migratesLegacyPlaintextSecretsWithoutLosingThem() {
        assumeTrue("Keystore unavailable", SecurePrefs.isEncrypted(context));
        String mnemonic = KeyManager.createMnemonic();
        String privateKey = KeyManager.derivePrivateKeyFromMnemonic(mnemonic);
        String address = KeyManager.getAddressFromPrivateKey(privateKey);
        clearSecrets();
        plain.edit()
                .putString(KEY_ADDRESS, address)
                .putString(KEY_PRIVATE_KEY, "0x" + privateKey)
                .putString(KEY_MNEMONIC, mnemonic)
                .commit();

        assertEquals("0x" + privateKey, KeyManager.getPrivateKeyHex(context));
        assertEquals(mnemonic, KeyManager.getMnemonic(context));
        assertEquals(address, KeyManager.getOrCreateAddress(context));

        assertTrue(secure.contains(KEY_PRIVATE_KEY));
        assertTrue(secure.contains(KEY_MNEMONIC));
        assertFalse(plain.contains(KEY_PRIVATE_KEY));
        assertFalse(plain.contains(KEY_MNEMONIC));
    }

    @Test
    public void recoversFromMnemonicAndRestartsFromSecureStorage() {
        assumeTrue("Keystore unavailable", SecurePrefs.isEncrypted(context));
        String mnemonic = KeyManager.createMnemonic();
        String privateKey = KeyManager.derivePrivateKeyFromMnemonic(mnemonic);
        String expectedAddress = KeyManager.getAddressFromPrivateKey(privateKey);
        clearSecrets();

        String restored = KeyManager.recoverAccount(context, mnemonic);
        assertEquals(expectedAddress, restored);
        assertEquals("0x" + privateKey, KeyManager.getPrivateKeyHex(context));
        assertEquals(mnemonic, KeyManager.getMnemonic(context));
        assertEquals(expectedAddress, KeyManager.getOrCreateAddress(context));
    }

    @Test
    public void keepsLegacyWhenSecureEmptyThenRecoversOnSuccessfulWrite() {
        assumeTrue("Keystore unavailable", SecurePrefs.isEncrypted(context));
        String mnemonic = KeyManager.createMnemonic();
        String privateKey = KeyManager.derivePrivateKeyFromMnemonic(mnemonic);
        String address = KeyManager.getAddressFromPrivateKey(privateKey);
        clearSecrets();
        secure.edit()
                .putString(KEY_PRIVATE_KEY, "")
                .putString(KEY_MNEMONIC, "")
                .commit();
        plain.edit()
                .putString(KEY_ADDRESS, address)
                .putString(KEY_PRIVATE_KEY, "0x" + privateKey)
                .putString(KEY_MNEMONIC, mnemonic)
                .commit();

        assertEquals("0x" + privateKey, KeyManager.getPrivateKeyHex(context));
        assertEquals(mnemonic, KeyManager.getMnemonic(context));
        assertFalse("legacy plaintext must stay readable until secure copy is written",
                plain.contains(KEY_PRIVATE_KEY));
        assertFalse("legacy plaintext must stay readable until secure copy is written",
                plain.contains(KEY_MNEMONIC));
        assertEquals("0x" + privateKey, secure.getString(KEY_PRIVATE_KEY, ""));
        assertEquals(mnemonic, secure.getString(KEY_MNEMONIC, ""));
    }

    private void clearSecrets() {
        SharedPreferences.Editor plainEditor = plain.edit();
        for (String key : SECRET_KEYS) {
            plainEditor.remove(key);
        }
        plainEditor.commit();
        SharedPreferences.Editor secureEditor = secure.edit();
        for (String key : SECRET_KEYS) {
            secureEditor.remove(key);
        }
        secureEditor.commit();
    }

    private static Map<String, String> snapshot(SharedPreferences prefs) {
        Map<String, String> result = new HashMap<>();
        for (String key : SECRET_KEYS) {
            if (prefs.contains(key)) {
                String value = prefs.getString(key, null);
                if (value != null) {
                    result.put(key, value);
                }
            }
        }
        return result;
    }

    private static void restore(SharedPreferences prefs, Map<String, String> values) {
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : SECRET_KEYS) {
            if (values.containsKey(key)) {
                editor.putString(key, values.get(key));
            } else {
                editor.remove(key);
            }
        }
        editor.commit();
    }
}
