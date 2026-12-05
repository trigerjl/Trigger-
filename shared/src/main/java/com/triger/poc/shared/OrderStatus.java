package com.triger.poc.shared;

/** Статусы P2P-ордеров и их приоритет при слиянии обновлений. */
public final class OrderStatus {

    public static final String OPEN = "OPEN";
    public static final String MATCHED = "MATCHED";
    public static final String PAID = "PAID";
    public static final String SETTLED = "SETTLED";
    public static final String FILLED = "FILLED";
    public static final String CANCELLED = "CANCELLED";
    public static final String REFUNDED = "REFUNDED";

    private OrderStatus() {
    }

    public static boolean isValid(String status) {
        return OPEN.equals(status)
                || MATCHED.equals(status)
                || PAID.equals(status)
                || SETTLED.equals(status)
                || FILLED.equals(status)
                || CANCELLED.equals(status)
                || REFUNDED.equals(status);
    }

    /** Чем больше значение, тем «позже» статус; -1 для неизвестного. */
    public static int rank(String status) {
        if (OPEN.equals(status)) {
            return 0;
        }
        if (MATCHED.equals(status) || FILLED.equals(status)) {
            return 1;
        }
        if (PAID.equals(status)) {
            return 2;
        }
        if (SETTLED.equals(status)) {
            return 3;
        }
        if (REFUNDED.equals(status)) {
            return 4;
        }
        if (CANCELLED.equals(status)) {
            return 5;
        }
        return -1;
    }
}
