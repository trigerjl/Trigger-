package com.triger.poc;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import com.triger.poc.shared.InMemoryKeyValueStore;

public class UnreadCounterTest {

    @Test
    public void readsTotalAndPerPeerCounts() {
        InMemoryKeyValueStore store = new InMemoryKeyValueStore();
        store.putInt("unread_a", 2);
        store.putInt("unread_b", 3);
        store.putInt("other", 10);

        UnreadCounter counter = new UnreadCounter(store);

        assertEquals(2, counter.getUnread("a"));
        assertEquals(3, counter.getUnread("b"));
        assertEquals(5, counter.getTotalUnread());
        assertEquals(0, counter.getUnread("missing"));
    }

    @Test
    public void clearRemovesOnlyRequestedPeer() {
        InMemoryKeyValueStore store = new InMemoryKeyValueStore();
        store.putInt("unread_a", 2);
        store.putInt("unread_b", 3);

        UnreadCounter counter = new UnreadCounter(store);
        counter.clear("a");

        assertEquals(0, counter.getUnread("a"));
        assertEquals(3, counter.getUnread("b"));
        assertEquals(3, counter.getTotalUnread());
    }

    @Test
    public void clearAllDropsEverything() {
        InMemoryKeyValueStore store = new InMemoryKeyValueStore();
        store.putInt("unread_a", 2);
        store.putInt("unread_b", 3);

        new UnreadCounter(store).clearAll();

        assertEquals(0, store.keys().size());
    }
}
