package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CurrenciesTest {

    @Test
    public void supportedListContainsAllCodes() {
        assertEquals(9, Currencies.SUPPORTED.size());
        assertTrue(Currencies.SUPPORTED.contains(Currencies.RUB));
        assertTrue(Currencies.SUPPORTED.contains(Currencies.INR));
    }

    @Test
    public void normalizeTrimsAndUppercases() {
        assertEquals(Currencies.USD, Currencies.normalize(" usd "));
        assertEquals(Currencies.RUB, Currencies.normalize("RUB"));
    }

    @Test
    public void normalizeFallsBackToRub() {
        assertEquals(Currencies.RUB, Currencies.normalize(null));
        assertEquals(Currencies.RUB, Currencies.normalize(""));
        assertEquals(Currencies.RUB, Currencies.normalize("GBP"));
    }

    @Test
    public void isSupportedIsCaseInsensitive() {
        assertTrue(Currencies.isSupported("eur"));
        assertTrue(Currencies.isSupported(" KZT "));
        assertFalse(Currencies.isSupported("GBP"));
        assertFalse(Currencies.isSupported(null));
    }
}
