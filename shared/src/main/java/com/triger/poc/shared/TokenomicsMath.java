package com.triger.poc.shared;

import java.math.BigDecimal;
import java.util.List;

/**
 * Платформенно-независимые формулы экономики TRG: лимит эмиссии,
 * халвинг награды за блок и форматирование сумм.
 */
public final class TokenomicsMath {

    /** Максимальная эмиссия TRG. */
    public static final double MAX_SUPPLY = 21_000_000.0;
    /** Начальная награда за блок. */
    public static final double BASE_REWARD = EconomyConfig.BLOCK_REWARD_TRG;
    /** Халвинг каждые 420 000 блоков. */
    public static final int HALVING_INTERVAL = 420_000;

    private TokenomicsMath() {
    }

    /** Награда за блок с учётом халвинга. */
    public static double blockReward(int blockIndex) {
        int epoch = Math.max(0, blockIndex) / HALVING_INTERVAL;
        if (epoch >= 63) {
            return 0.0;
        }
        return BASE_REWARD / Math.pow(2, epoch);
    }

    /** Суммарная эмиссия по индексам блоков, ограниченная {@link #MAX_SUPPLY}. */
    public static double totalSupply(List<Integer> blockIndices) {
        double total = 0.0;
        if (blockIndices == null || blockIndices.isEmpty()) {
            return total;
        }
        for (Integer index : blockIndices) {
            total += blockReward(index == null ? 0 : index);
            if (total >= MAX_SUPPLY) {
                return MAX_SUPPLY;
            }
        }
        return Math.min(total, MAX_SUPPLY);
    }

    /** Помещается ли награда в оставшийся лимит эмиссии. */
    public static boolean canMint(double currentSupply, double reward) {
        if (reward <= 0.0) {
            return false;
        }
        return currentSupply < MAX_SUPPLY
                && currentSupply + reward <= MAX_SUPPLY + 1e-9;
    }

    /** Форматирует количество TRG без лишних нулей. */
    public static String formatAmount(double amount) {
        return BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString();
    }
}
