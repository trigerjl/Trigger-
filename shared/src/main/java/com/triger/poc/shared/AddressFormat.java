package com.triger.poc.shared;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Платформенно-независимая нормализация и проверка адресов кошелька TRG.
 * Общий код для Android и будущего iOS-клиента.
 */
public final class AddressFormat {

    private static final Pattern ADDRESS_PATTERN = Pattern.compile("(?i)0x[a-f0-9]{40}");

    private AddressFormat() {
    }

    public static String normalize(String address) {
        return address == null ? "" : address.trim().toLowerCase(Locale.US);
    }

    public static boolean isValid(String address) {
        return address != null && ADDRESS_PATTERN.matcher(address.trim()).matches();
    }

    public static String extract(String contents) {
        if (contents == null) {
            return "";
        }
        String value = contents.trim();
        Matcher matcher = ADDRESS_PATTERN.matcher(value);
        if (matcher.find()) {
            return matcher.group();
        }
        int scheme = value.indexOf(':');
        if (scheme >= 0 && scheme < value.length() - 1) {
            value = value.substring(scheme + 1);
        }
        int query = value.indexOf('?');
        if (query >= 0) {
            value = value.substring(0, query);
        }
        return value.trim();
    }
}
