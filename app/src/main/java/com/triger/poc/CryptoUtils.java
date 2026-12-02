package com.triger.poc;

import org.bouncycastle.jce.provider.BouncyCastleProvider;

import java.security.Provider;
import java.security.Security;

public final class CryptoUtils {

    private CryptoUtils() {
    }

    public static synchronized void setupBouncyCastle() {
        final Provider provider = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME);
        if (provider != null && provider.getClass().equals(BouncyCastleProvider.class)) {
            return;
        }
        if (provider != null) {
            Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME);
        }
        Security.insertProviderAt(new BouncyCastleProvider(), 1);
    }
}
