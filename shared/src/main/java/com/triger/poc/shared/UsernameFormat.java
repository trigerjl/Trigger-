package com.triger.poc.shared;

/** Платформенно-независимая нормализация ника пользователя/пира. */
public final class UsernameFormat {

    public static final int MAX_LENGTH = 32;

    private UsernameFormat() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim().replace('\n', ' ').replace('\r', ' ');
        if (value.length() > MAX_LENGTH) {
            value = value.substring(0, MAX_LENGTH).trim();
        }
        return value;
    }
}
