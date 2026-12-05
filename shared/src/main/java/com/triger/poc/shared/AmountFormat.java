package com.triger.poc.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Платформенно-независимое форматирование и разбор денежных сумм. */
public final class AmountFormat {

    private AmountFormat() {
    }

    /** Сумма без лишних нулей: 1.50000000 -> "1.5". */
    public static String format(double amount) {
        return BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString();
    }

    /** Фиатная сумма с максимум двумя знаками: 12.345 -> "12.35". */
    public static String formatFiat(double amount) {
        return BigDecimal.valueOf(amount)
                .setScale(2, RoundingMode.HALF_UP)
                .stripTrailingZeros()
                .toPlainString();
    }

    /** Умножение двух сумм с округлением до 8 знаков. */
    public static double multiply(double first, double second) {
        return BigDecimal.valueOf(first)
                .multiply(BigDecimal.valueOf(second))
                .setScale(TransferRules.AMOUNT_SCALE, RoundingMode.HALF_UP)
                .doubleValue();
    }

    /** Разбирает пользовательский ввод (запятая или точка); null при ошибке. */
    public static BigDecimal parse(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim().replace(',', '.');
        if (value.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(value)
                    .setScale(TransferRules.AMOUNT_SCALE, RoundingMode.HALF_UP);
        } catch (Throwable t) {
            return null;
        }
    }
}
