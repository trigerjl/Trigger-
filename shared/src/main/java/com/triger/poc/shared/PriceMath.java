package com.triger.poc.shared;

/** Платформенно-независимые проверки и расчёты цен. */
public final class PriceMath {

    private PriceMath() {
    }

    /** Цена/объём валидны, если это положительное конечное число. */
    public static boolean isValid(double value) {
        return value > 0.0 && !Double.isNaN(value) && !Double.isInfinite(value);
    }

    /** Изменение цены в процентах или null, если цены некорректны. */
    public static Double changePercent(double first, double last) {
        if (!isValid(first) || !isValid(last)) {
            return null;
        }
        return (last - first) / first * 100.0;
    }
}
