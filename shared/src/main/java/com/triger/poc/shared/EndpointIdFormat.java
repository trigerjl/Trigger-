package com.triger.poc.shared;

/** Формат Endpoint ID пира: 52 символа base32 или 64 символа hex. */
public final class EndpointIdFormat {

    private EndpointIdFormat() {
    }

    public static boolean isValid(String value) {
        if (value == null) {
            return false;
        }
        String id = value.trim();
        if (id.length() == 52) {
            for (int i = 0; i < id.length(); i++) {
                char c = id.charAt(i);
                if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || (c >= '2' && c <= '7'))) {
                    return false;
                }
            }
            return true;
        }
        if (id.length() == 64) {
            for (int i = 0; i < id.length(); i++) {
                char c = id.charAt(i);
                if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                        || (c >= 'A' && c <= 'F'))) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }
}
