package com.triger.poc.shared;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TradeSideTest {

    @Test
    public void knownSidesAreValid() {
        assertTrue(TradeSide.isValid(TradeSide.BUY));
        assertTrue(TradeSide.isValid(TradeSide.SELL));
    }

    @Test
    public void unknownSidesAreInvalid() {
        assertFalse(TradeSide.isValid(null));
        assertFalse(TradeSide.isValid("buy"));
        assertFalse(TradeSide.isValid(""));
    }

    @Test
    public void buyAndSellAreMutuallyExclusive() {
        assertTrue(TradeSide.isBuy(TradeSide.BUY));
        assertFalse(TradeSide.isBuy(TradeSide.SELL));
        assertTrue(TradeSide.isSell(TradeSide.SELL));
        assertFalse(TradeSide.isSell(TradeSide.BUY));
    }
}
