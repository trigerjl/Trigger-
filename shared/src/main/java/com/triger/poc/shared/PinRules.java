package com.triger.poc.shared;

/** Правила PIN-кода и экспоненциальной блокировки после неудачных попыток. */
public final class PinRules {

    public static final int MIN_LENGTH = 4;
    public static final int MAX_LENGTH = 6;
    public static final int MAX_ATTEMPTS = 5;
    public static final long BASE_LOCK_MS = 30_000L;

    private PinRules() {
    }

    /** PIN состоит только из цифр, длина 4–6. */
    public static boolean isValid(String pin) {
        return pin != null && pin.matches("\\d{4,6}");
    }

    /** Сколько попыток осталось до блокировки. */
    public static int remainingAttempts(int failedAttempts, int maxAttempts) {
        return Math.max(0, maxAttempts - Math.max(0, failedAttempts));
    }

    /**
     * Момент разблокировки после неудачных попыток: 0, пока лимит не превышен,
     * затем 30с, 60с, 120с, 240с, 480с (далее — 480с).
     */
    public static long lockUntil(long now, int failedAttempts, int maxAttempts, long baseLockMs) {
        if (failedAttempts < maxAttempts) {
            return 0L;
        }
        long factor = 1L << Math.min(4, Math.max(0, failedAttempts - maxAttempts));
        return now + baseLockMs * factor;
    }
}
