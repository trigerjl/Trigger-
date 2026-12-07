package com.triger.poc;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assume.assumeTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Minimal instrumented smoke for CI (requires device/emulator with Android Keystore).
 */
@RunWith(AndroidJUnit4.class)
public class AppSmokeInstrumentedTest {

    @Test
    public void appContextAndSecureStorageProbe() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertNotNull(context);
        // If Keystore is available, wallet creation must not crash and must return an address.
        if (SecurePrefs.isEncrypted(context)) {
            String address = KeyManager.getOrCreateAddress(context);
            assertNotNull(address);
        } else {
            assumeTrue("Keystore not available on this device/emulator", false);
        }
    }
}
