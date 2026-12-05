package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PaymentMethodsTest {

    @Test
    public void supportedListMatchesConstants() {
        assertEquals(6, PaymentMethods.SUPPORTED.size());
        assertTrue(PaymentMethods.SUPPORTED.contains(PaymentMethods.CARD));
        assertTrue(PaymentMethods.SUPPORTED.contains(PaymentMethods.SBP));
        assertTrue(PaymentMethods.SUPPORTED.contains(PaymentMethods.PHONE));
        assertTrue(PaymentMethods.SUPPORTED.contains(PaymentMethods.PAYPAL));
        assertTrue(PaymentMethods.SUPPORTED.contains(PaymentMethods.WISE));
        assertTrue(PaymentMethods.SUPPORTED.contains(PaymentMethods.OTHER));
    }

    @Test
    public void isSupportedIsCaseSensitive() {
        assertTrue(PaymentMethods.isSupported(PaymentMethods.CARD));
        assertFalse(PaymentMethods.isSupported("card"));
        assertFalse(PaymentMethods.isSupported(null));
        assertFalse(PaymentMethods.isSupported("CASH"));
    }
}
