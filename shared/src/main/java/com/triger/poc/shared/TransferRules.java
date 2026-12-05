package com.triger.poc.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Общие правила переводов TRG: комиссия и каноническое сообщение для подписи. */
public final class TransferRules {

    public static final BigDecimal FEE_MULTIPLIER = new BigDecimal("0.01");
    public static final int AMOUNT_SCALE = 8;

    private TransferRules() {
    }

    /** Комиссия 1% с округлением до 8 знаков; для неположительных сумм — ноль. */
    public static BigDecimal calculateFee(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return amount.multiply(FEE_MULTIPLIER).setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
    }

    /** Каноническая строка перевода; memo добавляется только если не пустое. */
    public static String signingMessage(String id, String from, String to,
                                        BigDecimal amount, BigDecimal fee, long timestamp,
                                        String memo) {
        String message = "TRANSFER|" + id + "|" + from + "|" + to + "|"
                + amount.toPlainString() + "|" + fee.toPlainString() + "|" + timestamp;
        return memo == null || memo.isEmpty() ? message : message + "|" + memo;
    }
}
