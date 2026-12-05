package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AddressFormatTest {

    private static final String ADDRESS = "0x1234567890abcdef1234567890abcdef12345678";

    @Test
    public void normalizeTrimsAndLowercases() {
        assertEquals(ADDRESS, AddressFormat.normalize("  " + ADDRESS.toUpperCase() + "  "));
        assertEquals("", AddressFormat.normalize(null));
    }

    @Test
    public void validAddressPassesAndShortStringFails() {
        assertTrue(AddressFormat.isValid(ADDRESS));
        assertTrue(AddressFormat.isValid(ADDRESS.toUpperCase()));
        assertFalse(AddressFormat.isValid("123"));
        assertFalse(AddressFormat.isValid("0x123"));
        assertFalse(AddressFormat.isValid(null));
    }

    @Test
    public void extractFindsAddressInsideTextAndUri() {
        assertEquals(ADDRESS, AddressFormat.extract("pay " + ADDRESS + " now"));
        assertEquals(ADDRESS, AddressFormat.extract("ethereum:" + ADDRESS + "?value=1"));
        assertEquals("", AddressFormat.extract(null));
    }
}
