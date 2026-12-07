package com.triger.poc.shared;

/**
 * Проверка версионированного сетевого сообщения на границе протокола.
 *
 * <p>Сообщения без поля {@code v} считаются legacy и принимаются без проверки
 * обязательных полей, чтобы не ломать совместимость со старыми узлами. Если поле
 * {@code v} присутствует, оно обязано быть целым числом из поддерживаемого
 * диапазона, а JSON-полезная нагрузка — содержать обязательные поля своего типа.
 * Это позволяет отбрасывать некорректные сообщения до передачи в бизнес-логику.</p>
 */
public final class ProtocolValidation {

    public enum Code {
        /** Сообщение без версии: принято для обратной совместимости. */
        LEGACY,
        /** Версионированное сообщение корректно. */
        VERSIONED,
        /** Полезная нагрузка пустая или не является JSON-объектом. */
        INVALID_JSON,
        /** Поле версии есть, но не является целым числом. */
        INVALID_VERSION,
        /** Версия вне поддерживаемого диапазона. */
        UNSUPPORTED_VERSION,
        /** В версионированном сообщении отсутствует обязательное поле. */
        MISSING_FIELD
    }

    public static final class Result {
        public final Code code;
        public final int version;
        public final String field;

        private Result(Code code, int version, String field) {
            this.code = code;
            this.version = version;
            this.field = field;
        }

        public boolean accepted() {
            return code == Code.LEGACY || code == Code.VERSIONED;
        }

        public String describe() {
            switch (code) {
                case LEGACY:
                    return "legacy";
                case VERSIONED:
                    return "version=" + version;
                case INVALID_JSON:
                    return "invalid json";
                case INVALID_VERSION:
                    return "invalid version field";
                case UNSUPPORTED_VERSION:
                    return "unsupported version=" + version;
                case MISSING_FIELD:
                    return "missing field '" + field + "' (version=" + version + ")";
                default:
                    return code.name();
            }
        }
    }

    private static final Result LEGACY = new Result(Code.LEGACY, ProtocolVersion.LEGACY, null);

    private ProtocolValidation() {
    }

    public static Result legacy() {
        return LEGACY;
    }

    public static Result validate(String json) {
        return validate(json, null);
    }

    /**
     * Проверяет версию и обязательные поля. Если поля {@code v} нет, сообщение
     * принимается как legacy, а {@code requiredFields} игнорируются.
     */
    public static Result validate(String json, String[] requiredFields) {
        if (json == null || json.trim().isEmpty()) {
            return new Result(Code.INVALID_JSON, -1, null);
        }
        if (!ProtocolVersion.hasTopLevelField(json, ProtocolVersion.FIELD)) {
            return LEGACY;
        }
        int version = ProtocolVersion.readVersion(json);
        if (version < 0) {
            return new Result(Code.INVALID_VERSION, version, ProtocolVersion.FIELD);
        }
        if (!ProtocolVersion.isSupported(version)) {
            return new Result(Code.UNSUPPORTED_VERSION, version, ProtocolVersion.FIELD);
        }
        if (requiredFields != null) {
            for (String field : requiredFields) {
                if (!ProtocolVersion.hasTopLevelField(json, field)) {
                    return new Result(Code.MISSING_FIELD, version, field);
                }
            }
        }
        return new Result(Code.VERSIONED, version, null);
    }

    /** Обязательные поля по известному wire-префиксу; null — проверять нечего. */
    public static String[] requiredFieldsFor(String prefix) {
        if (prefix == null) {
            return null;
        }
        if (WireProtocol.TRANSFER.equals(prefix)) {
            return ProtocolJson.Transfer.REQUIRED;
        }
        if (WireProtocol.P2P_EXCHANGE.equals(prefix)) {
            return ProtocolJson.ExchangeOffer.REQUIRED;
        }
        if (WireProtocol.P2P_EXCHANGE_REQUEST.equals(prefix)) {
            return ProtocolJson.ExchangeRequest.REQUIRED;
        }
        if (WireProtocol.P2P_ORDER.equals(prefix)
                || WireProtocol.P2P_EXCHANGE_ORDER.equals(prefix)) {
            return ProtocolJson.ExchangeOrder.REQUIRED;
        }
        if (WireProtocol.NEWS_BROADCAST.equals(prefix)) {
            return ProtocolJson.News.REQUIRED;
        }
        return null;
    }

    /** true, если текст начинается с JSON-объекта (после пробелов). */
    public static boolean isJsonObject(String text) {
        if (text == null) {
            return false;
        }
        int index = 0;
        int length = text.length();
        while (index < length && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        return index < length && text.charAt(index) == '{';
    }
}
