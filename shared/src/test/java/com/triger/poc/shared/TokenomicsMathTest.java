package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

public class TokenomicsMathTest {

    @Test
    public void rewardHalvesEveryEpoch() {
        assertEquals(25.0, TokenomicsMath.blockReward(0), 0.0);
        assertEquals(25.0, TokenomicsMath.blockReward(-5), 0.0);
        assertEquals(25.0, TokenomicsMath.blockReward(419_999), 0.0);
        assertEquals(12.5, TokenomicsMath.blockReward(420_000), 0.0);
        assertEquals(6.25, TokenomicsMath.blockReward(840_000), 0.0);
        assertEquals(0.0, TokenomicsMath.blockReward(63 * 420_000), 0.0);
    }

    @Test
    public void totalSupplyCapsAtMaxSupply() {
        assertEquals(0.0, TokenomicsMath.totalSupply(null), 0.0);
        assertEquals(0.0, TokenomicsMath.totalSupply(Collections.emptyList()), 0.0);
        assertEquals(50.0, TokenomicsMath.totalSupply(Arrays.asList(0, 1)), 0.0);
        assertEquals(46.875, TokenomicsMath.totalSupply(
                Arrays.asList(0, 420_000, 840_000, 1_260_000)), 0.0);
        assertEquals(TokenomicsMath.MAX_SUPPLY,
                TokenomicsMath.totalSupply(Collections.nCopies(1_000_000, 0)), 0.0);
    }

    @Test
    public void mintingRespectsRemainingSupply() {
        assertTrue(TokenomicsMath.canMint(0.0, 25.0));
        assertTrue(TokenomicsMath.canMint(TokenomicsMath.MAX_SUPPLY - 25.0, 25.0));
        assertFalse(TokenomicsMath.canMint(TokenomicsMath.MAX_SUPPLY, 25.0));
        assertFalse(TokenomicsMath.canMint(TokenomicsMath.MAX_SUPPLY - 10.0, 25.0));
        assertFalse(TokenomicsMath.canMint(0.0, 0.0));
        assertFalse(TokenomicsMath.canMint(0.0, -1.0));
    }

    @Test
    public void formatAmountStripsTrailingZeros() {
        assertEquals("100", TokenomicsMath.formatAmount(100.0));
        assertEquals("1.5", TokenomicsMath.formatAmount(1.50));
        assertEquals("0", TokenomicsMath.formatAmount(0.0));
    }
}
