package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class InMemoryKeyValueStoreTest {

    @Test
    public void storesStringsAndIntegers() {
        InMemoryKeyValueStore store = new InMemoryKeyValueStore();

        store.put("name", "alice");
        store.putInt("count", 3);

        assertEquals("alice", store.get("name", ""));
        assertEquals(3, store.getInt("count", 0));
        assertEquals("fallback", store.get("missing", "fallback"));
        assertEquals(7, store.getInt("missing", 7));
        assertTrue(store.contains("name"));
        assertTrue(store.contains("count"));
        assertTrue(store.keys().contains("name"));
        assertTrue(store.keys().contains("count"));
    }

    @Test
    public void puttingOneTypeReplacesTheOther() {
        InMemoryKeyValueStore store = new InMemoryKeyValueStore();

        store.put("value", "text");
        store.putInt("value", 5);
        assertEquals(5, store.getInt("value", 0));
        assertEquals("", store.get("value", ""));

        store.put("value", "text");
        assertEquals("text", store.get("value", ""));
        assertEquals(0, store.getInt("value", 0));
    }

    @Test
    public void removeAndClearDropValues() {
        InMemoryKeyValueStore store = new InMemoryKeyValueStore();
        store.put("a", "1");
        store.putInt("b", 2);

        store.remove("a");
        assertFalse(store.contains("a"));
        assertTrue(store.contains("b"));

        store.clear();
        assertFalse(store.contains("b"));
        assertEquals(0, store.keys().size());
    }
}
