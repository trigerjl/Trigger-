package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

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

    @Test
    public void validFieldsAcceptExactFee() {
        assertTrue(TransferRules.hasValidFields(
                new BigDecimal("100"), new BigDecimal("1.00000000"), 1L, "memo", false));
    }

    @Test
    public void validFieldsRejectWrongFee() {
        assertFalse(TransferRules.hasValidFields(
                new BigDecimal("100"), new BigDecimal("2"), 1L, null, false));
    }

    @Test
    public void validFieldsAllowZeroFeeForBurn() {
        assertTrue(TransferRules.hasValidFields(
                new BigDecimal("100"), BigDecimal.ZERO, 1L, null, true));
        assertFalse(TransferRules.hasValidFields(
                new BigDecimal("100"), BigDecimal.ZERO, 1L, null, false));
    }

    @Test
    public void validFieldsRejectNonPositiveAmountOrTimestamp() {
        assertFalse(TransferRules.hasValidFields(
                BigDecimal.ZERO, BigDecimal.ZERO, 1L, null, true));
        assertFalse(TransferRules.hasValidFields(
                new BigDecimal("1"), new BigDecimal("0.01"), 0L, null, false));
        assertFalse(TransferRules.hasValidFields(null, BigDecimal.ZERO, 1L, null, true));
    }

    @Test
    public void validFieldsRejectTooLongMemo() {
        String memo = new String(new char[TransferRules.MAX_MEMO_LENGTH + 1]).replace('\0', 'x');
        assertFalse(TransferRules.hasValidFields(
                new BigDecimal("1"), new BigDecimal("0.01"), 1L, memo, false));
    }

    @Test
    public void signedAmountDependsOnDirection() {
        assertEquals(-5.0, TransferRules.signedAmount(true, 5.0), 0.0);
        assertEquals(5.0, TransferRules.signedAmount(false, -5.0), 0.0);
    }

    @Test
    public void burnAmountIsOnePercentWithMinimumOne() {
        assertEquals(0, TransferRules.burnAmount(0));
        assertEquals(0, TransferRules.burnAmount(-10));
        assertEquals(1, TransferRules.burnAmount(1));
        assertEquals(1, TransferRules.burnAmount(99));
        assertEquals(2, TransferRules.burnAmount(101));
        assertEquals(5, TransferRules.burnAmount(500));
    }
}
