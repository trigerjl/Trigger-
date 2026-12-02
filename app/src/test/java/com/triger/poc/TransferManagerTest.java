package com.triger.poc;

import org.junit.Test;

import java.math.BigDecimal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TransferManagerTest {

    @Test
    public void feeForHundredIsOneAndRecipientGetsNinetyNine() {
        BigDecimal amount = new BigDecimal("100");

        BigDecimal fee = TransferManager.calculateFee(amount);
        BigDecimal received = amount.subtract(fee);

        assertEquals(0, fee.compareTo(new BigDecimal("1")));
        assertEquals(0, received.compareTo(new BigDecimal("99")));
    }

    @Test
    public void validHexAddressPassesAndShortStringFails() {
        String address = "0x1234567890abcdef1234567890abcdef12345678";

        assertTrue(TransferManager.isValidAddress(address));
        assertFalse(TransferManager.isValidAddress("123"));
        assertFalse(TransferManager.isValidAddress("0x123"));
        assertFalse(TransferManager.isValidAddress(null));
    }
}
