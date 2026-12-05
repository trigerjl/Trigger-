package com.triger.poc;

import android.content.Context;

import com.triger.poc.shared.SimIdentityProvider;

/** Android-реализация {@link SimIdentityProvider} поверх {@link SimIdentity}. */
public final class AndroidSimIdentityProvider implements SimIdentityProvider {

    private final Context appContext;

    public AndroidSimIdentityProvider(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("context == null");
        }
        this.appContext = context.getApplicationContext();
    }

    @Override
    public String getSimHash() {
        return SimIdentity.getOrCreateSimHash(appContext);
    }
}
