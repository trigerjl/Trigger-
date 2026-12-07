package com.triger.poc;

import android.content.Context;

import com.triger.poc.shared.IdentityProvider;

/** Android-реализация {@link IdentityProvider}: кошелёк + Keystore-идентичность. */
public final class AndroidIdentityProvider implements IdentityProvider {

    private final Context appContext;

    public AndroidIdentityProvider(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("context == null");
        }
        this.appContext = context.getApplicationContext();
    }

    @Override
    public String getAddress() {
        try {
            return KeyManager.getOrCreateAddress(appContext);
        } catch (SecureStorageUnavailableException e) {
            return "";
        }
    }

    @Override
    public String getDeviceId() {
        return DeviceIdentity.getOrCreateDeviceId(appContext);
    }

    @Override
    public byte[] sign(byte[] payload) {
        getDeviceId();
        return DeviceIdentity.sign(payload);
    }
}
