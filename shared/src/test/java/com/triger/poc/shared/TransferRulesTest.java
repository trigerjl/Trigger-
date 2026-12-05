package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.math.BigDecimal;

public class TransferRulesTest {

    @Test
    public void feeIsOnePercentRoundedToEightDigits() {
        assertEquals(new BigDecimal("0.01250000"),
                TransferRules.calculateFee(new BigDecimal("1.25")));
        assertEquals(new BigDecimal("0.00000001"),
                TransferRules.calculateFee(new BigDecimal("0.000001")));
    }

    @Test
    public void feeIsZeroForNullOrNonPositiveAmounts() {
        assertEquals(BigDecimal.ZERO, TransferRules.calculateFee(null));
        assertEquals(BigDecimal.ZERO, TransferRules.calculateFee(BigDecimal.ZERO));
        assertEquals(BigDecimal.ZERO, TransferRules.calculateFee(new BigDecimal("-5")));
    }

    @Test
    public void signingMessageWithoutMemo() {
        String message = TransferRules.signingMessage(
                "id1", "0xfrom", "0xto",
                new BigDecimal("1.5"), new BigDecimal("0.015"), 42L, null);
        assertEquals("TRANSFER|id1|0xfrom|0xto|1.5|0.015|42", message);
    }

    @Test
    public void signingMessageWithMemo() {
        String message = TransferRules.signingMessage(
                "id1", "0xfrom", "0xto",
                new BigDecimal("1.5"), new BigDecimal("0.015"), 42L, "hello");
        assertEquals("TRANSFER|id1|0xfrom|0xto|1.5|0.015|42|hello", message);
    }

    @Test
    public void signingMessageIgnoresEmptyMemo() {
        String message = TransferRules.signingMessage(
                "id1", "0xfrom", "0xto",
                new BigDecimal("1"), new BigDecimal("0.01"), 7L, "");
        assertEquals("TRANSFER|id1|0xfrom|0xto|1|0.01|7", message);
    }
}
