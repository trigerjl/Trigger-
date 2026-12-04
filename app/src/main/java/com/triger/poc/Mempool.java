package com.triger.poc;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Пул подписанных, но ещё не включённых в блок транзакций. */
public final class Mempool {

    private static final String TAG = "Mempool";
    private static final String PREFS_NAME = "triger_mempool";
    private static final String KEY_TRANSACTIONS = "transactions";
    private static final int MAX_TX = 500;
    private static final long MAX_AGE_MS = 24L * 60L * 60L * 1000L;
    private static final Object LOCK = new Object();

    private final Context context;
    private final SharedPreferences prefs;

    public Mempool(Context context) {
        this.context = context.getApplicationContext();
        prefs = this.context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public boolean addTransaction(JSONObject tx) {
        if (tx == null) return false;
        String id = tx.optString("id", "").trim();
        if (id.isEmpty()) return false;
        synchronized (LOCK) {
            JSONArray array = prune(readArray(), null);
            if (containsId(array, id)) {
                writeArray(array);
                return false;
            }
            if (!isAcceptable(tx, array)) {
                writeArray(array);
                return false;
            }
            array.put(tx);
            if (array.length() > MAX_TX) {
                array = trimOldest(array, MAX_TX);
            }
            writeArray(array);
            return true;
        }
    }

    public List<JSONObject> getPendingTransactions() {
        return getPendingTransactions(null);
    }

    public List<JSONObject> getPendingTransactions(List<String> chain) {
        List<JSONObject> result = new ArrayList<>();
        synchronized (LOCK) {
            JSONArray array = prune(readArray(), chain);
            writeArray(array);
            for (int i = 0; i < array.length(); i++) {
                JSONObject tx = array.optJSONObject(i);
                if (tx != null) result.add(tx);
            }
        }
        return result;
    }

    public void removeTransactions(List<String> txIds) {
        if (txIds == null || txIds.isEmpty()) return;
        Set<String> remove = new HashSet<>(txIds);
        synchronized (LOCK) {
            JSONArray array = readArray();
            JSONArray kept = new JSONArray();
            for (int i = 0; i < array.length(); i++) {
                JSONObject tx = array.optJSONObject(i);
                if (tx == null) continue;
                if (!remove.contains(tx.optString("id", ""))) kept.put(tx);
            }
            writeArray(kept);
        }
    }

    public boolean contains(String txId) {
        String id = txId == null ? "" : txId.trim();
        if (id.isEmpty()) return false;
        synchronized (LOCK) {
            JSONArray array = prune(readArray(), null);
            writeArray(array);
            return containsId(array, id);
        }
    }

    public void clear() {
        synchronized (LOCK) {
            prefs.edit().remove(KEY_TRANSACTIONS).apply();
        }
    }

    private boolean isAcceptable(JSONObject tx, JSONArray existing) {
        try {
            if (!TransferManager.isValidTransaction(tx)) return false;
            long ts = tx.optLong("timestamp", 0L);
            long now = System.currentTimeMillis();
            if (ts <= 0L || now - ts > MAX_AGE_MS || ts > now + 5L * 60L * 1000L) return false;
            Set<String> seen = chainTxIds();
            for (int i = 0; i < existing.length(); i++) {
                JSONObject e = existing.optJSONObject(i);
                if (e != null) seen.add(e.optString("id", ""));
            }
            if (seen.contains(tx.optString("id", ""))) return false;
            List<JSONObject> candidate = new ArrayList<>();
            for (int i = 0; i < existing.length(); i++) {
                JSONObject e = existing.optJSONObject(i);
                if (e != null) candidate.add(e);
            }
            candidate.add(tx);
            List<String> chain = new BlockStorage(context).getAllBlocks();
            return TransferManager.validatePendingTransactions(context, chain, candidate);
        } catch (Throwable t) {
            Log.w(TAG, "tx rejected", t);
            return false;
        }
    }

    private JSONArray prune(JSONArray array, List<String> chain) {
        List<String> c = chain;
        if (c == null) {
            try { c = new BlockStorage(context).getAllBlocks(); } catch (Throwable ignored) { c = null; }
        }
        Set<String> chainIds = c == null ? new HashSet<>() : chainTxIds(c);
        long now = System.currentTimeMillis();
        JSONArray kept = new JSONArray();
        for (int i = 0; i < array.length(); i++) {
            JSONObject tx = array.optJSONObject(i);
            if (tx == null) continue;
            String id = tx.optString("id", "").trim();
            long ts = tx.optLong("timestamp", 0L);
            if (id.isEmpty() || chainIds.contains(id)) continue;
            if (ts <= 0L || now - ts > MAX_AGE_MS || ts > now + 5L * 60L * 1000L) continue;
            if (!TransferManager.isValidTransaction(tx)) continue;
            kept.put(tx);
        }
        return kept;
    }

    private Set<String> chainTxIds() {
        try { return chainTxIds(new BlockStorage(context).getAllBlocks()); }
        catch (Throwable ignored) { return new HashSet<>(); }
    }

    private Set<String> chainTxIds(List<String> chain) {
        Set<String> ids = new HashSet<>();
        if (chain == null) return ids;
        for (String block : chain) {
            try {
                JSONObject obj = new JSONObject(block);
                JSONArray txs = obj.optJSONArray("transactions");
                if (txs != null) {
                    for (int i = 0; i < txs.length(); i++) {
                        JSONObject tx = txs.optJSONObject(i);
                        if (tx != null) ids.add(tx.optString("id", ""));
                    }
                } else {
                    List<JSONObject> extracted = TransferManager.extractTransactions(obj.optString("data", ""));
                    for (JSONObject tx : extracted) ids.add(tx.optString("id", ""));
                }
            } catch (Throwable ignored) {
                android.util.Log.e("Mempool", "Ignored exception in Mempool", ignored);
            }
        }
        return ids;
    }

    private static boolean containsId(JSONArray array, String id) {
        for (int i = 0; i < array.length(); i++) {
            JSONObject tx = array.optJSONObject(i);
            if (tx != null && id.equals(tx.optString("id", ""))) return true;
        }
        return false;
    }

    private static JSONArray trimOldest(JSONArray array, int max) {
        List<JSONObject> list = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject tx = array.optJSONObject(i);
            if (tx != null) list.add(tx);
        }
        list.sort((a, b) -> Long.compare(a.optLong("timestamp", 0L), b.optLong("timestamp", 0L)));
        JSONArray out = new JSONArray();
        for (int i = Math.max(0, list.size() - max); i < list.size(); i++) out.put(list.get(i));
        return out;
    }

    private JSONArray readArray() {
        String raw = prefs.getString(KEY_TRANSACTIONS, "");
        if (raw == null || raw.trim().isEmpty()) return new JSONArray();
        try { return new JSONArray(raw); }
        catch (Exception e) { Log.w(TAG, "failed to parse mempool", e); return new JSONArray(); }
    }

    private void writeArray(JSONArray array) {
        prefs.edit().putString(KEY_TRANSACTIONS, array.toString()).apply();
    }
}
