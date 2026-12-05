package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PinRulesTest {

    @Test
    public void validPinsAreFourToSixDigits() {
        assertTrue(PinRules.isValid("1234"));
        assertTrue(PinRules.isValid("123456"));
        assertFalse(PinRules.isValid("123"));
        assertFalse(PinRules.isValid("1234567"));
        assertFalse(PinRules.isValid("12a4"));
        assertFalse(PinRules.isValid(null));
    }

    @Test
    public void remainingAttemptsNeverNegative() {
        assertEquals(5, PinRules.remainingAttempts(0, 5));
        assertEquals(1, PinRules.remainingAttempts(4, 5));
        assertEquals(0, PinRules.remainingAttempts(5, 5));
        assertEquals(0, PinRules.remainingAttempts(9, 5));
    }

    @Test
    public void lockUntilIsZeroBeforeLimit() {
        assertEquals(0L, PinRules.lockUntil(1000L, 4, 5, 30_000L));
    }

    @Test
    public void lockBackoffDoublesAndCaps() {
        assertEquals(1000L + 30_000L, PinRules.lockUntil(1000L, 5, 5, 30_000L));
        assertEquals(1000L + 60_000L, PinRules.lockUntil(1000L, 6, 5, 30_000L));
        assertEquals(1000L + 120_000L, PinRules.lockUntil(1000L, 7, 5, 30_000L));
        assertEquals(1000L + 240_000L, PinRules.lockUntil(1000L, 8, 5, 30_000L));
        assertEquals(1000L + 480_000L, PinRules.lockUntil(1000L, 9, 5, 30_000L));
        assertEquals(1000L + 480_000L, PinRules.lockUntil(1000L, 20, 5, 30_000L));
    }
}
