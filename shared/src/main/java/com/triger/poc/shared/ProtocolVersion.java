package com.triger.poc.shared;

/**
 * Версионирование wire-сообщений протокола TRG.
 *
 * Версия передаётся необязательным полем {@code v} в JSON-полезной нагрузке.
 * Сообщения без поля считаются legacy-сообщениями версии {@link #LEGACY} и
 * принимаются для обратной совместимости. Сообщения с версией вне диапазона
 * {@link #MIN_SUPPORTED}..{@link #MAX_SUPPORTED} должны отбрасываться на границе.
 */
public final class ProtocolVersion {

    /** Версия протокола без явного поля {@code v}. */
    public static final int LEGACY = 1;

    /** Текущая версия, которую объявляет этот клиент. */
    public static final int CURRENT = 2;

    public static final int MIN_SUPPORTED = LEGACY;
    public static final int MAX_SUPPORTED = CURRENT;

    public static final String FIELD = "v";

    private ProtocolVersion() {
    }

    public static boolean isSupported(int version) {
        return version >= MIN_SUPPORTED && version <= MAX_SUPPORTED;
    }

    /** Приводит отсутствующую/некорректную версию к legacy-значению. */
    public static int normalize(int version) {
        return version > 0 ? version : LEGACY;
    }

    /**
     * Читает целочисленное поле верхнего уровня {@code v} из JSON-строки.
     *
     * @return версия или {@code -1}, если поля нет либо оно не является числом
     */
    public static int readVersion(String json) {
        int start = topLevelValueStart(json, FIELD);
        if (start < 0) {
            return -1;
        }
        return parseIntAt(json, start);
    }

    /**
     * true, если в JSON-объекте на верхнем уровне есть непустое поле.
     * Пустая строка и {@code null} считаются отсутствующим значением.
     */
    public static boolean hasTopLevelField(String json, String field) {
        int start = topLevelValueStart(json, field);
        if (start < 0) {
            return false;
        }
        if (start >= json.length()) {
            return false;
        }
        char c = json.charAt(start);
        if (c == 'n') {
            return false;
        }
        if (c == '"') {
            StringBuilder value = new StringBuilder();
            int end = readString(json, start, json.length(), value);
            return end > 0 && value.length() > 0;
        }
        return true;
    }

    static int topLevelValueStart(String json, String field) {
        if (json == null || field == null) {
            return -1;
        }
        int length = json.length();
        int index = skipWhitespace(json, 0, length);
        if (index >= length || json.charAt(index) != '{') {
            return -1;
        }
        index++;
        while (index < length) {
            index = skipWhitespace(json, index, length);
            if (index >= length) {
                return -1;
            }
            char c = json.charAt(index);
            if (c == '}') {
                return -1;
            }
            if (c != '"') {
                return -1;
            }
            StringBuilder key = new StringBuilder();
            index = readString(json, index, length, key);
            if (index < 0) {
                return -1;
            }
            index = skipWhitespace(json, index, length);
            if (index >= length || json.charAt(index) != ':') {
                return -1;
            }
            index = skipWhitespace(json, index + 1, length);
            if (index >= length) {
                return -1;
            }
            if (key.toString().equals(field)) {
                return index;
            }
            index = skipValue(json, index, length);
            if (index < 0) {
                return -1;
            }
            index = skipWhitespace(json, index, length);
            if (index >= length) {
                return -1;
            }
            char separator = json.charAt(index);
            if (separator == ',') {
                index++;
                continue;
            }
            return -1;
        }
        return -1;
    }

    private static int parseIntAt(String json, int start) {
        int length = json.length();
        if (start >= length) {
            return -1;
        }
        int index = start;
        char c = json.charAt(index);
        if (c != '-' && (c < '0' || c > '9')) {
            return -1;
        }
        if (c == '-') {
            index++;
        }
        int digitsStart = index;
        while (index < length) {
            char digit = json.charAt(index);
            if (digit < '0' || digit > '9') {
                break;
            }
            index++;
        }
        if (index == digitsStart) {
            return -1;
        }
        try {
            return Integer.parseInt(json.substring(start, index));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static int skipWhitespace(String json, int index, int length) {
        while (index < length) {
            char c = json.charAt(index);
            if (c != ' ' && c != '\t' && c != '\n' && c != '\r') {
                break;
            }
            index++;
        }
        return index;
    }

    private static int readString(String json, int start, int length, StringBuilder out) {
        if (start >= length || json.charAt(start) != '"') {
            return -1;
        }
        int index = start + 1;
        while (index < length) {
            char c = json.charAt(index++);
            if (c == '"') {
                return index;
            }
            if (c != '\\') {
                if (out != null) {
                    out.append(c);
                }
                continue;
            }
            if (index >= length) {
                return -1;
            }
            char escaped = json.charAt(index++);
            char decoded;
            switch (escaped) {
                case 'b':
                    decoded = '\b';
                    break;
                case 'f':
                    decoded = '\f';
                    break;
                case 'n':
                    decoded = '\n';
                    break;
                case 'r':
                    decoded = '\r';
                    break;
                case 't':
                    decoded = '\t';
                    break;
                case 'u':
                    if (index + 4 > length) {
                        return -1;
                    }
                    int code = 0;
                    for (int i = 0; i < 4; i++) {
                        int digit = Character.digit(json.charAt(index + i), 16);
                        if (digit < 0) {
                            return -1;
                        }
                        code = (code << 4) | digit;
                    }
                    index += 4;
                    decoded = (char) code;
                    break;
                default:
                    decoded = escaped;
                    break;
            }
            if (out != null) {
                out.append(decoded);
            }
        }
        return -1;
    }

    private static int skipValue(String json, int start, int length) {
        if (start >= length) {
            return -1;
        }
        char c = json.charAt(start);
        if (c == '"') {
            return readString(json, start, length, null);
        }
        if (c == '{' || c == '[') {
            int depth = 0;
            boolean inString = false;
            boolean escaped = false;
            int index = start;
            while (index < length) {
                char ch = json.charAt(index);
                if (inString) {
                    if (escaped) {
                        escaped = false;
                    } else if (ch == '\\') {
                        escaped = true;
                    } else if (ch == '"') {
                        inString = false;
                    }
                } else if (ch == '"') {
                    inString = true;
                } else if (ch == '{' || ch == '[') {
                    depth++;
                } else if (ch == '}' || ch == ']') {
                    depth--;
                    if (depth == 0) {
                        return index + 1;
                    }
                }
                index++;
            }
            return -1;
        }
        int index = start;
        while (index < length) {
            char ch = json.charAt(index);
            if (ch == ',' || ch == '}' || ch == ']') {
                return index;
            }
            index++;
        }
        return index;
    }
}
