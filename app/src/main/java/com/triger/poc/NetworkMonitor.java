package com.triger.poc;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.util.Log;

/** Отслеживает смену активной сети через ConnectivityManager.NetworkCallback. */
public final class NetworkMonitor {

    private static final String TAG = "NetworkMonitor";

    public interface Listener {
        /**
         * Вызывается при изменении типа сети. Тип — значение из
         * {@link NetworkType} (WIFI, CELLULAR/4G, ETHERNET, VPN, NONE).
         */
        void onNetworkChanged(String newType);
    }

    private Context appContext;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private Listener listener;
    private volatile String lastType = NetworkType.NONE;

    public synchronized void start(Context context, Listener listener) {
        if (context == null || listener == null) {
            return;
        }
        stop();
        this.appContext = context.getApplicationContext();
        this.listener = listener;
        try {
            connectivityManager = (ConnectivityManager) appContext.getSystemService(
                    Context.CONNECTIVITY_SERVICE);
            if (connectivityManager == null) {
                return;
            }
            lastType = NetworkType.current(appContext);
            NetworkRequest request = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    dispatch(NetworkType.forNetwork(connectivityManager, network));
                }

                @Override
                public void onCapabilitiesChanged(Network network,
                                                  NetworkCapabilities capabilities) {
                    if (capabilities != null
                            && capabilities.hasCapability(
                            NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                        dispatch(NetworkType.fromCapabilities(capabilities));
                    }
                }

                @Override
                public void onLost(Network network) {
                    String current = NetworkType.current(appContext);
                    if (NetworkType.NONE.equals(current)) {
                        dispatch(current);
                    }
                }
            };
            connectivityManager.registerNetworkCallback(request, networkCallback);
            Log.i(TAG, "Network: Android callback registered, current = " + lastType);
        } catch (Throwable t) {
            Log.w(TAG, "Network: Android callback registration failed: " + t);
        }
    }

    public synchronized void stop() {
        ConnectivityManager.NetworkCallback callback = networkCallback;
        ConnectivityManager cm = connectivityManager;
        networkCallback = null;
        connectivityManager = null;
        listener = null;
        appContext = null;
        if (callback == null || cm == null) {
            return;
        }
        try {
            cm.unregisterNetworkCallback(callback);
            Log.i(TAG, "Network: Android callback unregistered");
        } catch (Throwable ignored) {
            android.util.Log.e("NetworkMonitor", "Ignored exception in NetworkMonitor", ignored);
        }
    }

    private void dispatch(String networkType) {
        String type = networkType == null || networkType.trim().isEmpty()
                ? NetworkType.NONE : networkType.trim();
        String previous;
        synchronized (this) {
            previous = lastType;
            if (type.equals(previous)) {
                return;
            }
            lastType = type;
        }
        Log.i(TAG, "Network: Android change " + previous + " -> " + type);
        Listener l = listener;
        if (l != null) {
            try {
                l.onNetworkChanged(type);
            } catch (Throwable t) {
                Log.w(TAG, "Network change listener failed", t);
            }
        }
    }
}
