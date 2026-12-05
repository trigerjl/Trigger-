package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PriceMathTest {

    @Test
    public void validOnlyForPositiveFiniteNumbers() {
        assertTrue(PriceMath.isValid(1.0));
        assertFalse(PriceMath.isValid(0.0));
        assertFalse(PriceMath.isValid(-1.0));
        assertFalse(PriceMath.isValid(Double.NaN));
        assertFalse(PriceMath.isValid(Double.POSITIVE_INFINITY));
    }

    @Test
    public void changePercentCalculatesGrowth() {
        assertEquals(25.0, PriceMath.changePercent(100.0, 125.0), 0.0);
        assertEquals(-50.0, PriceMath.changePercent(100.0, 50.0), 0.0);
    }

    @Test
    public void changePercentIsNullForInvalidPrices() {
        assertNull(PriceMath.changePercent(0.0, 10.0));
        assertNull(PriceMath.changePercent(10.0, -1.0));
        assertNull(PriceMath.changePercent(Double.NaN, 10.0));
    }
}
