package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class ValidatorSetTest {

    @Test
    public void normalizeTrimsDeduplicatesAndSorts() {
        List<String> result = ValidatorSet.normalize(
                Arrays.asList(" b ", "a", "", null, "b", "  "));
        assertEquals(Arrays.asList("a", "b"), result);
    }

    @Test
    public void normalizeHandlesNullAndEmpty() {
        assertTrue(ValidatorSet.normalize(null).isEmpty());
        assertTrue(ValidatorSet.normalize(Collections.<String>emptyList()).isEmpty());
    }

    @Test
    public void canonicalAppendsNewlinePerEntry() {
        assertEquals("a\nb\n", ValidatorSet.canonical(Arrays.asList("a", "b")));
        assertEquals("", ValidatorSet.canonical(null));
    }

    @Test
    public void expectedIndexUsesRoundRobin() {
        assertEquals(0, ValidatorSet.expectedIndex(0, 3));
        assertEquals(2, ValidatorSet.expectedIndex(5, 3));
        assertEquals(-1, ValidatorSet.expectedIndex(-1, 3));
        assertEquals(-1, ValidatorSet.expectedIndex(2, 0));
    }

    @Test
    public void isTurnMatchesExpectedIndex() {
        assertTrue(ValidatorSet.isTurn(5, 3, 2));
        assertFalse(ValidatorSet.isTurn(5, 3, 1));
        assertFalse(ValidatorSet.isTurn(-1, 3, 0));
        assertFalse(ValidatorSet.isTurn(5, 0, 0));
        assertFalse(ValidatorSet.isTurn(5, 3, -1));
    }
}
