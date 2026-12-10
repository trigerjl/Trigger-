package com.triger.poc

import android.content.Context
import com.triger.poc.shared.KeyValueStore

/** Счётчик непрочитанных сообщений по пиру. */
class UnreadCounter(private val store: KeyValueStore?) {

    fun getUnread(peerId: String?): Int {
        if (peerId.isNullOrEmpty() || store == null) {
            return 0
        }
        return store.getInt(KEY_PREFIX + peerId, 0)
    }

    fun getTotalUnread(): Int {
        val store = store ?: return 0
        var total = 0
        for (key in store.keys()) {
            if (key != null && key.startsWith(KEY_PREFIX)) {
                total += store.getInt(key, 0)
            }
        }
        return total
    }

    fun increment(peerId: String?) {
        if (peerId.isNullOrEmpty() || store == null) {
            return
        }
        if (ChatActivity.isActiveFor(peerId)) {
            return
        }
        store.putInt(KEY_PREFIX + peerId, getUnread(peerId) + 1)
    }

    fun clear(peerId: String?) {
        if (peerId.isNullOrEmpty() || store == null) {
            return
        }
        store.remove(KEY_PREFIX + peerId)
    }

    fun clearAll() {
        store?.clear()
    }

    companion object {
        private const val PREFS = "triger_unread"
        private const val KEY_PREFIX = "unread_"

        @Volatile
        private var instance: UnreadCounter? = null

        @JvmStatic
        @Synchronized
        fun getInstance(ctx: Context?): UnreadCounter {
            var current = instance
            if (current == null) {
                current = UnreadCounter(ctx?.let {
                    AndroidKeyValueStore(it.applicationContext, PREFS)
                })
                instance = current
            }
            return current
        }
    }
}
