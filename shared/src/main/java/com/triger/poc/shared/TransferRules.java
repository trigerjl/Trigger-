package com.triger.poc.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Общие правила переводов TRG: комиссия и каноническое сообщение для подписи. */
public final class TransferRules {

    public static final BigDecimal FEE_MULTIPLIER = new BigDecimal("0.01");
    public static final int AMOUNT_SCALE = 8;
    public static final int MAX_MEMO_LENGTH = 100;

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

    /**
     * Проверяет скалярные поля перевода: положительная сумма, ненулевой timestamp,
     * допустимая длина memo и корректная комиссия. Для сжигания комиссия может быть нулевой.
     */
    public static boolean hasValidFields(BigDecimal amount, BigDecimal fee, long timestamp,
                                         String memo, boolean burn) {
        if (amount == null || fee == null) {
            return false;
        }
        if (amount.signum() <= 0 || timestamp <= 0L) {
            return false;
        }
        if (memo != null && memo.length() > MAX_MEMO_LENGTH) {
            return false;
        }
        return fee.compareTo(calculateFee(amount)) == 0 || (burn && fee.signum() == 0);
    }

    /** Знаковая сумма для истории: исходящие отрицательные, входящие положительные. */
    public static double signedAmount(boolean outgoing, double amount) {
        return outgoing ? -Math.abs(amount) : Math.abs(amount);
    }

    /** Сжигаемая комиссия за перевод: 1% с округлением вверх, минимум 1. */
    public static int burnAmount(int sendAmount) {
        if (sendAmount <= 0) {
            return 0;
        }
        int fee = (int) Math.ceil(sendAmount * FEE_MULTIPLIER.doubleValue());
        return Math.max(1, fee);
    }
}
