package com.triger.poc;

import android.content.Context;

import com.triger.poc.shared.PeerNames;

/**
 * Детерминированное имя пира: первые 4 байта SHA-256 от Endpoint ID
 * превращаются в пару «прилагательное + существительное».
 */
public final class PeerNameGenerator {

    private PeerNameGenerator() {
    }

    public static String generateName(String endpointId) {
        return PeerNames.generate(endpointId);
    }

    public static String generateName(Context context, String endpointId) {
        String emptyName = context == null
                ? "Unknown Peer"
                : context.getString(R.string.peer_unknown);
        String[] adjectives = array(context, R.array.peer_adjectives,
                PeerNames.defaultAdjectives());
        String[] nouns = array(context, R.array.peer_nouns, PeerNames.defaultNouns());
        return PeerNames.generate(endpointId, adjectives, nouns, emptyName);
    }

    private static String[] array(Context context, int resId, String[] fallback) {
        if (context == null) {
            return fallback;
        }
        try {
            String[] values = context.getResources().getStringArray(resId);
            return values.length == 0 ? fallback : values;
        } catch (Throwable t) {
            return fallback;
        }
    }

    /** Короткий Endpoint ID для отладки (первые 12 символов). */
    public static String shortId(String endpointId) {
        return PeerNames.shortId(endpointId);
    }
}
