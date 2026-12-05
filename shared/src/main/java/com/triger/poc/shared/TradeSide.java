package com.triger.poc.shared;

/** Сторона сделки: покупка или продажа TRG. */
public final class TradeSide {

    public static final String BUY = "BUY";
    public static final String SELL = "SELL";

    private TradeSide() {
    }

    public static boolean isValid(String side) {
        return BUY.equals(side) || SELL.equals(side);
    }

    public static boolean isBuy(String side) {
        return BUY.equals(side);
    }

    public static boolean isSell(String side) {
        return SELL.equals(side);
    }
}
