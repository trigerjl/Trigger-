package com.triger.poc.shared;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Способы оплаты, поддерживаемые P2P-обменником. */
public final class PaymentMethods {

    public static final String CARD = "CARD";
    public static final String SBP = "SBP";
    public static final String PHONE = "PHONE";
    public static final String PAYPAL = "PAYPAL";
    public static final String WISE = "WISE";
    public static final String OTHER = "OTHER";

    public static final List<String> SUPPORTED = Collections.unmodifiableList(Arrays.asList(
            CARD, SBP, PHONE, PAYPAL, WISE, OTHER));

    private PaymentMethods() {
    }

    public static boolean isSupported(String method) {
        return SUPPORTED.contains(method);
    }
}
