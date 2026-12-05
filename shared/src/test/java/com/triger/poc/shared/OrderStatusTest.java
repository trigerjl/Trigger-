package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class OrderStatusTest {

    @Test
    public void knownStatusesAreValid() {
        assertTrue(OrderStatus.isValid(OrderStatus.OPEN));
        assertTrue(OrderStatus.isValid(OrderStatus.MATCHED));
        assertTrue(OrderStatus.isValid(OrderStatus.PAID));
        assertTrue(OrderStatus.isValid(OrderStatus.SETTLED));
        assertTrue(OrderStatus.isValid(OrderStatus.FILLED));
        assertTrue(OrderStatus.isValid(OrderStatus.CANCELLED));
        assertTrue(OrderStatus.isValid(OrderStatus.REFUNDED));
    }

    @Test
    public void unknownStatusesAreInvalid() {
        assertFalse(OrderStatus.isValid(null));
        assertFalse(OrderStatus.isValid(""));
        assertFalse(OrderStatus.isValid("open"));
        assertFalse(OrderStatus.isValid("UNKNOWN"));
    }

    @Test
    public void ranksIncreaseByLifecycle() {
        assertEquals(0, OrderStatus.rank(OrderStatus.OPEN));
        assertEquals(1, OrderStatus.rank(OrderStatus.MATCHED));
        assertEquals(1, OrderStatus.rank(OrderStatus.FILLED));
        assertEquals(2, OrderStatus.rank(OrderStatus.PAID));
        assertEquals(3, OrderStatus.rank(OrderStatus.SETTLED));
        assertEquals(4, OrderStatus.rank(OrderStatus.REFUNDED));
        assertEquals(5, OrderStatus.rank(OrderStatus.CANCELLED));
        assertEquals(-1, OrderStatus.rank("UNKNOWN"));
    }
}
