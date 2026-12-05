package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.math.BigDecimal;

public class AmountFormatTest {

    @Test
    public void formatStripsTrailingZeros() {
        assertEquals("1.5", AmountFormat.format(1.50000000));
        assertEquals("0", AmountFormat.format(0.0));
    }

    @Test
    public void formatFiatRoundsToTwoDigits() {
        assertEquals("12.35", AmountFormat.formatFiat(12.345));
        assertEquals("12.3", AmountFormat.formatFiat(12.300));
    }

    @Test
    public void multiplyRoundsToEightDigits() {
        assertEquals(0.00000002, AmountFormat.multiply(0.00000001, 1.5), 0.0);
        assertEquals(3.0, AmountFormat.multiply(1.5, 2.0), 0.0);
    }

    @Test
    public void parseAcceptsCommaAndTrims() {
        assertEquals(new BigDecimal("1.50000000"), AmountFormat.parse(" 1,5 "));
    }

    @Test
    public void parseRejectsInvalidInput() {
        assertNull(AmountFormat.parse(null));
        assertNull(AmountFormat.parse("   "));
        assertNull(AmountFormat.parse("abc"));
    }
}
