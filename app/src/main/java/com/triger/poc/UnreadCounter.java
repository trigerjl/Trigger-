package com.triger.poc;

import android.content.Context;

import com.triger.poc.shared.KeyValueStore;

/** Счётчик непрочитанных сообщений по пиру. */
public class UnreadCounter {
    private static final String PREFS = "triger_unread";
    private static final String KEY_PREFIX = "unread_";

    private static volatile UnreadCounter instance;
    private final KeyValueStore store;

    private UnreadCounter(Context ctx) {
        this(ctx == null ? null : new AndroidKeyValueStore(ctx.getApplicationContext(), PREFS));
    }

    UnreadCounter(KeyValueStore store) {
        this.store = store;
    }

    public static synchronized UnreadCounter getInstance(Context ctx) {
        if (instance == null) {
            instance = new UnreadCounter(ctx);
        }
        return instance;
    }

    public int getUnread(String peerId) {
        if (peerId == null || peerId.isEmpty() || store == null) {
            return 0;
        }
        return store.getInt(KEY_PREFIX + peerId, 0);
    }

    public int getTotalUnread() {
        if (store == null) {
            return 0;
        }
        int total = 0;
        for (String key : store.keys()) {
            if (key != null && key.startsWith(KEY_PREFIX)) {
                total += store.getInt(key, 0);
            }
        }
        return total;
    }

    public void increment(String peerId) {
        if (peerId == null || peerId.isEmpty() || store == null) {
            return;
        }
        if (ChatActivity.isActiveFor(peerId)) {
            return;
        }
        store.putInt(KEY_PREFIX + peerId, getUnread(peerId) + 1);
    }

    public void clear(String peerId) {
        if (peerId == null || peerId.isEmpty() || store == null) {
            return;
        }
        store.remove(KEY_PREFIX + peerId);
    }

    public void clearAll() {
        if (store == null) {
            return;
        }
        store.clear();
    }
}
