package com.triger.poc.shared;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Поддерживаемые фиатные валюты обменника. */
public final class Currencies {

    public static final String RUB = "RUB";
    public static final String USD = "USD";
    public static final String EUR = "EUR";
    public static final String KZT = "KZT";
    public static final String UAH = "UAH";
    public static final String BYN = "BYN";
    public static final String TRY = "TRY";
    public static final String CNY = "CNY";
    public static final String INR = "INR";

    public static final String DEFAULT = RUB;

    public static final List<String> SUPPORTED = Collections.unmodifiableList(Arrays.asList(
            RUB, USD, EUR, KZT, UAH, BYN, TRY, CNY, INR));

    private Currencies() {
    }

    public static boolean isSupported(String currency) {
        return SUPPORTED.contains(trimUpper(currency));
    }

    /** Приводит код к верхнему регистру; неизвестные коды заменяются на RUB. */
    public static String normalize(String currency) {
        String value = trimUpper(currency);
        return SUPPORTED.contains(value) ? value : DEFAULT;
    }

    private static String trimUpper(String currency) {
        return currency == null ? "" : currency.trim().toUpperCase(Locale.US);
    }
}
