package com.triger.poc.shared;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** Платформенно-независимое форматирование диагностических строк. */
public final class LogText {

    private LogText() {
    }

    /** Не раскрывает содержимое сообщений в логах, оставляя только длину. */
    public static String redact(String text) {
        if (text == null) {
            return "";
        }
        return "<redacted:" + text.length() + " chars>";
    }

    public static String alpn(byte[] alpn) {
        return alpn == null ? "" : new String(alpn, StandardCharsets.UTF_8);
    }

    public static String alpns(List<byte[]> alpns) {
        if (alpns == null || alpns.isEmpty()) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        for (byte[] alpn : alpns) {
            if (result.length() > 0) {
                result.append(", ");
            }
            result.append(alpn(alpn));
        }
        return result.toString();
    }
}
