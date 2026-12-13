package com.triger.poc.shared;

/** Единые константы экономической модели Triger Network. */
public final class EconomyConfig {

    /** Базовая награда за успешно подписанный блок, TRG. */
    public static final double BLOCK_REWARD_TRG = 25.0;

    /** Реферальное вознаграждение 1-го уровня. */
    public static final double REFERRAL_L1_PERCENT = 0.10;

    /** Реферальное вознаграждение 2-го уровня. */
    public static final double REFERRAL_L2_PERCENT = 0.03;

    /** Реферальное вознаграждение 3-го уровня. */
    public static final double REFERRAL_L3_PERCENT = 0.01;

    private EconomyConfig() {
    }
}
