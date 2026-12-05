package com.triger.poc.shared;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EndpointIdFormatTest {

    @Test
    public void acceptsBase32AndHexIds() {
        assertTrue(EndpointIdFormat.isValid(repeat('a', 52)));
        assertTrue(EndpointIdFormat.isValid(repeat('7', 52)));
        assertTrue(EndpointIdFormat.isValid(repeat('0', 64)));
        assertTrue(EndpointIdFormat.isValid(repeat('f', 64)));
        assertTrue(EndpointIdFormat.isValid("  " + repeat('A', 64) + "  "));
    }

    @Test
    public void rejectsWrongLengthOrCharacters() {
        assertFalse(EndpointIdFormat.isValid(null));
        assertFalse(EndpointIdFormat.isValid(""));
        assertFalse(EndpointIdFormat.isValid(repeat('a', 51)));
        assertFalse(EndpointIdFormat.isValid(repeat('a', 53)));
        assertFalse(EndpointIdFormat.isValid(repeat('1', 52)));
        assertFalse(EndpointIdFormat.isValid(repeat('g', 64)));
        assertFalse(EndpointIdFormat.isValid(repeat('0', 63)));
    }

    private static String repeat(char value, int count) {
        StringBuilder builder = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            builder.append(value);
        }
        return builder.toString();
    }
}
