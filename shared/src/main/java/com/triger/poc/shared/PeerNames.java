package com.triger.poc.shared;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Детерминированное имя пира: первые 4 байта SHA-256 от Endpoint ID
 * превращаются в пару «прилагательное + существительное».
 */
public final class PeerNames {

    private static final String[] ADJECTIVES = {
            "Brave", "Swift", "Clever", "Smart", "Strong", "Calm",
            "Cheerful", "Quiet", "Bold", "Wise", "Daring", "Loyal",
            "Steadfast", "Bright", "Sharp", "Free", "Fierce", "Sly",
            "Light", "Steel", "Reliable", "Courageous", "Decisive", "Agile"
    };

    private static final String[] NOUNS = {
            "Cat", "Fox", "Wolf", "Bear", "Eagle", "Falcon",
            "Tiger", "Lion", "Leopard", "Hedgehog", "Hare", "Beaver",
            "Dolphin", "Whale", "Dragon", "Phoenix", "Hawk", "Raven",
            "Elk", "Deer", "Penguin", "Cheetah", "Lynx", "Coyote"
    };

    private PeerNames() {
    }

    public static String[] defaultAdjectives() {
        return ADJECTIVES.clone();
    }

    public static String[] defaultNouns() {
        return NOUNS.clone();
    }

    public static String generate(String endpointId) {
        return generate(endpointId, ADJECTIVES, NOUNS, "Unknown Peer");
    }

    public static String generate(String endpointId, String[] adjectives,
                                  String[] nouns, String emptyName) {
        String id = endpointId == null ? "" : endpointId.trim();
        if (id.isEmpty()) {
            return emptyName == null ? "" : emptyName;
        }
        String[] safeAdjectives = adjectives == null || adjectives.length == 0
                ? ADJECTIVES : adjectives;
        String[] safeNouns = nouns == null || nouns.length == 0 ? NOUNS : nouns;
        byte[] hash = sha256(id);
        int adjectiveIndex = (((hash[0] & 0xFF) << 8) | (hash[1] & 0xFF))
                % safeAdjectives.length;
        int nounIndex = (((hash[2] & 0xFF) << 8) | (hash[3] & 0xFF))
                % safeNouns.length;
        return safeAdjectives[adjectiveIndex] + " " + safeNouns[nounIndex];
    }

    /** Короткий Endpoint ID для отладки (первые 12 символов). */
    public static String shortId(String endpointId) {
        String id = endpointId == null ? "" : endpointId.trim();
        if (id.length() <= 12) {
            return id;
        }
        return id.substring(0, 12) + "…";
    }

    private static byte[] sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return digest.digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
