package com.triger.poc;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public final class PexManager {

    public static final String PEX_PREFIX = "__triger_pex__";

    private static final String TAG = "PexManager";
    private static final String PREFS_NAME = "triger_iroh_discovery";
    private static final String KEY_KNOWN_PEERS = "known_peers";
    private static final String KEY_PEX_CACHE = "pex_cache";
    private static final String TYPE_ANNOUNCE = "PEX_ANNOUNCE";
    private static final String TYPE_QUERY = "PEX_QUERY";
    private static final long CACHE_TTL_MS = 60L * 60L * 1000L;
    private static final int MAX_KNOWN_PEERS = 500;
    private static final int MAX_USERNAME_LENGTH = 32;

    private final Map<String, PeerInfo> peers = new ConcurrentHashMap<>();
    private final Set<String> knownPeers = ConcurrentHashMap.newKeySet();
    private Context appContext;
    private String localEndpointId = "";
    private boolean loaded;

    public static final class PeerInfo {
        public final String endpointId;
        public final String username;
        public final String address;
        public final long lastSeenMs;

        PeerInfo(String endpointId, String username, String address, long lastSeenMs) {
            this.endpointId = endpointId == null ? "" : endpointId;
            this.username = username == null ? "" : username;
            this.address = address == null ? "" : address;
            this.lastSeenMs = lastSeenMs;
        }
    }

    public static final class PexResult {
        public final boolean changed;
        public final List<String> announcedPeers;

        PexResult(boolean changed, List<String> announcedPeers) {
            this.changed = changed;
            this.announcedPeers = announcedPeers;
        }
    }

    public synchronized void init(Context context, String localEndpointId) {
        if (context != null) {
            appContext = context.getApplicationContext();
        }
        if (localEndpointId != null) {
            this.localEndpointId = localEndpointId.trim();
        }
        ensureLoaded(null);
    }

    public synchronized void setLocalEndpointId(String localEndpointId) {
        this.localEndpointId = localEndpointId == null ? "" : localEndpointId.trim();
    }

    public boolean addKnownPeer(String endpointId) {
        ensureLoaded(null);
        return addKnownPeerInternal(endpointId);
    }

    public void persistKnownPeers() {
        ensureLoaded(null);
        persistKnownPeersInternal();
    }

    public boolean isKnownPeersEmpty() {
        ensureLoaded(null);
        return knownPeers.isEmpty();
    }

    public int getKnownPeerCount() {
        ensureLoaded(null);
        return knownPeers.size();
    }

    public List<String> getKnownPeers() {
        ensureLoaded(null);
        TreeSet<String> ids = new TreeSet<>();
        for (String peer : knownPeers) {
            if (isValidEndpointId(peer) && !peer.equals(localEndpointId)) {
                ids.add(peer);
            }
        }
        for (String peer : peers.keySet()) {
            if (isValidEndpointId(peer) && !peer.equals(localEndpointId)) {
                ids.add(peer);
            }
        }
        return new ArrayList<>(ids);
    }

    public boolean containsPeer(String endpointId) {
        String peer = endpointId == null ? "" : endpointId.trim();
        if (peer.isEmpty()) {
            return false;
        }
        ensureLoaded(null);
        return knownPeers.contains(peer) || peers.containsKey(peer);
    }

    public boolean removePeer(String endpointId) {
        String peer = endpointId == null ? "" : endpointId.trim();
        if (peer.isEmpty()) {
            return false;
        }
        ensureLoaded(null);
        boolean removed = knownPeers.remove(peer);
        if (peers.remove(peer) != null) {
            removed = true;
        }
        if (removed) {
            persistKnownPeersInternal();
            persistPexCacheInternal();
        }
        return removed;
    }

    public String buildPexQuery() {
        return buildPexQuery("");
    }

    public String buildPexQuery(String query) {
        try {
            JSONObject body = new JSONObject();
            body.put("type", TYPE_QUERY);
            body.put("query", query == null ? "" : query);
            return PEX_PREFIX + body;
        } catch (Throwable t) {
            Log.w(TAG, "failed to build PEX_QUERY: " + t);
            return "";
        }
    }

    public String buildPexAnnounce(String endpointId, String username) {
        try {
            JSONObject entry = new JSONObject();
            entry.put("endpointId", endpointId == null ? "" : endpointId);
            String name = normalizeUsername(username);
            if (!name.isEmpty()) {
                entry.put("username", name);
            }
            entry.put("timestamp", System.currentTimeMillis());
            JSONObject body = new JSONObject();
            body.put("type", TYPE_ANNOUNCE);
            body.put("entry", entry);
            return PEX_PREFIX + body;
        } catch (Throwable t) {
            Log.w(TAG, "failed to build PEX_ANNOUNCE: " + t);
            return "";
        }
    }

    public PexResult handlePexMessage(Context context, String from, String payload,
                                      Consumer<String> responseSender) {
        ensureLoaded(context);
        String raw = payload == null ? "" : payload.trim();
        List<String> announced = new ArrayList<>();
        boolean changed = false;
        try {
            if (raw.startsWith("[")) {
                JSONArray array = new JSONArray(raw);
                for (int i = 0; i < array.length(); i++) {
                    changed |= registerLegacyEntry(context, array.optString(i, ""), "");
                }
                if (changed) {
                    persistKnownPeersInternal();
                }
                return new PexResult(changed, announced);
            }

            JSONObject body = new JSONObject(raw);
            String type = body.optString("type", "");
            if (type.isEmpty()) {
                JSONArray array = body.optJSONArray("peers");
                if (array != null) {
                    for (int i = 0; i < array.length(); i++) {
                        JSONObject entry = array.optJSONObject(i);
                        if (entry != null) {
                            changed |= registerLegacyEntry(context,
                                    entry.optString("id", ""),
                                    entry.optString("username", ""));
                        } else {
                            changed |= registerLegacyEntry(context, array.optString(i, ""), "");
                        }
                    }
                }
                if (changed) {
                    persistKnownPeersInternal();
                }
                return new PexResult(changed, announced);
            }

            if (TYPE_ANNOUNCE.equals(type)) {
                PeerInfo info = handlePexAnnounceInternal(context, from, body);
                if (info != null) {
                    changed = true;
                    announced.add(info.endpointId);
                }
                return new PexResult(changed, announced);
            }
            if (TYPE_QUERY.equals(type)) {
                handlePexQueryInternal(responseSender);
            }
        } catch (Throwable t) {
            Log.w(TAG, "invalid peer exchange payload: " + t);
        }
        return new PexResult(false, announced);
    }

    public PeerInfo handlePexAnnounce(Context context, String jsonPayload) {
        return handlePexAnnounce(context, "", jsonPayload);
    }

    public PeerInfo handlePexAnnounce(Context context, String from, String jsonPayload) {
        ensureLoaded(context);
        try {
            JSONObject body = new JSONObject(jsonPayload == null ? "" : jsonPayload);
            return handlePexAnnounceInternal(context, from, body);
        } catch (Throwable t) {
            Log.w(TAG, "invalid PEX_ANNOUNCE: " + t);
            return null;
        }
    }

    public void handlePexQuery(Context context, String jsonPayload,
                               Consumer<String> responseSender) {
        ensureLoaded(context);
        handlePexQueryInternal(responseSender);
    }

    private PeerInfo handlePexAnnounceInternal(Context context, String from, JSONObject body) {
        JSONObject entry = body.optJSONObject("entry");
        if (entry == null) {
            return null;
        }
        String peer = entry.optString("endpointId", "").trim();
        if (!isValidEndpointId(peer) || peer.equals(localEndpointId)) {
            peer = from == null ? "" : from.trim();
        }
        if (!isValidEndpointId(peer) || peer.equals(localEndpointId)) {
            return null;
        }
        String username = normalizeUsername(entry.optString("username", ""));
        String address = entry.optString("address", "").trim();
        long timestamp = entry.optLong("timestamp", System.currentTimeMillis());
        PeerInfo previous = peers.get(peer);
        boolean changed = false;
        if (previous == null || previous.lastSeenMs <= timestamp) {
            PeerInfo stored = storePeer(context, peer, username, address, timestamp);
            changed = stored != null;
        }
        if (addKnownPeerInternal(peer)) {
            changed = true;
        }
        Log.i(TAG, "PEX_ANNOUNCE cached peer=" + peer
                + ", knownPeers=" + knownPeers.size());
        if (!changed) {
            return null;
        }
        persistPexCacheInternal();
        persistKnownPeersInternal();
        PeerInfo current = peers.get(peer);
        return current == null
                ? new PeerInfo(peer, username, address, timestamp) : current;
    }

    private void handlePexQueryInternal(Consumer<String> responseSender) {
        if (responseSender == null) {
            return;
        }
        try {
            JSONArray ids = new JSONArray();
            for (String peer : getKnownPeers()) {
                ids.put(peer);
            }
            JSONObject body = new JSONObject();
            body.put("peers", ids);
            String response = PEX_PREFIX + body;
            responseSender.accept(response);
            Log.i(TAG, "PEX_QUERY reply: " + ids.length() + " known id(s): " + ids);
        } catch (Throwable t) {
            Log.w(TAG, "failed to build PEX_QUERY response: " + t);
        }
    }

    private boolean registerLegacyEntry(Context context, String rawId, String rawUsername) {
        String peer = rawId == null ? "" : rawId.trim();
        if (!isValidEndpointId(peer) || peer.equals(localEndpointId)) {
            return false;
        }
        boolean changed = addKnownPeerInternal(peer);
        if (changed) {
            Log.i(TAG, "Peer found (PEX): " + peer);
        }
        String username = normalizeUsername(rawUsername);
        if (!username.isEmpty()) {
            String previous = ProfileManager.getPeerUsername(peer);
            ProfileManager.savePeerProfile(peer, username, "", "");
            if (!username.equals(previous)) {
                changed = true;
            }
            AddressBook.saveContact(context, username, peer);
        }
        return changed;
    }

    private PeerInfo storePeer(Context context, String peer, String username,
                               String address, long timestamp) {
        PeerInfo previous = peers.get(peer);
        boolean changed = previous == null
                || previous.lastSeenMs != timestamp
                || !previous.username.equals(username)
                || !previous.address.equals(address);
        if (changed) {
            peers.put(peer, new PeerInfo(peer, username, address, timestamp));
        }
        if (!username.isEmpty()) {
            String oldName = ProfileManager.getPeerUsername(peer);
            ProfileManager.savePeerProfile(peer, username, "", "");
            if (!username.equals(oldName)) {
                changed = true;
            }
            AddressBook.saveContact(context, username, peer);
        }
        if (addKnownPeerInternal(peer)) {
            changed = true;
        }
        return changed ? peers.get(peer) : null;
    }

    private boolean addKnownPeerInternal(String endpointId) {
        String peer = endpointId == null ? "" : endpointId.trim();
        if (!isValidEndpointId(peer) || peer.equals(localEndpointId)
                || knownPeers.size() >= MAX_KNOWN_PEERS) {
            return false;
        }
        return knownPeers.add(peer);
    }

    private synchronized void ensureLoaded(Context context) {
        if (context != null && appContext == null) {
            appContext = context.getApplicationContext();
        }
        if (loaded || appContext == null) {
            return;
        }
        loadKnownPeers();
        loadPexCache();
        loaded = true;
    }

    private void loadKnownPeers() {
        try {
            Set<String> saved = appContext.getSharedPreferences(PREFS_NAME,
                    Context.MODE_PRIVATE).getStringSet(KEY_KNOWN_PEERS, null);
            if (saved == null) {
                return;
            }
            int skipped = 0;
            for (String peer : saved) {
                if (!addKnownPeerInternal(peer)) {
                    skipped++;
                }
            }
            if (skipped > 0) {
                Log.i(TAG, "dropped " + skipped + " invalid saved peer id(s)");
                persistKnownPeersInternal();
            }
        } catch (Throwable t) {
            Log.w(TAG, "load known peers failed: " + t);
        }
    }

    private void loadPexCache() {
        try {
            String raw = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_PEX_CACHE, "");
            if (raw == null || raw.isEmpty()) {
                return;
            }
            JSONObject root = new JSONObject(raw);
            long cutoff = System.currentTimeMillis() - CACHE_TTL_MS;
            int expired = 0;
            Iterator<String> keys = root.keys();
            while (keys.hasNext()) {
                String peer = keys.next();
                JSONObject item = root.optJSONObject(peer);
                if (peer == null || peer.trim().isEmpty() || item == null) {
                    continue;
                }
                String id = peer.trim();
                if (id.equals(localEndpointId)) {
                    continue;
                }
                long timestamp = item.optLong("timestamp", 0L);
                if (timestamp <= 0L || timestamp < cutoff) {
                    expired++;
                    continue;
                }
                String username = normalizeUsername(item.optString("username", ""));
                String address = item.optString("address", "").trim();
                peers.put(id, new PeerInfo(id, username, address, timestamp));
                if (!username.isEmpty() && ProfileManager.getPeerUsername(id).isEmpty()) {
                    ProfileManager.savePeerProfile(id, username, "", "");
                }
                addKnownPeerInternal(id);
            }
            if (expired > 0) {
                persistPexCacheInternal();
                Log.i(TAG, "cache: removed " + expired
                        + " expired peer(s) older than 1 hour");
            }
            Log.i(TAG, "cache: loaded " + peers.size() + " peer(s) from prefs");
        } catch (Throwable t) {
            Log.w(TAG, "load PEX cache failed: " + t);
        }
    }

    private void persistKnownPeersInternal() {
        if (appContext == null) {
            return;
        }
        try {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putStringSet(KEY_KNOWN_PEERS, new java.util.HashSet<>(knownPeers))
                    .apply();
        } catch (Throwable t) {
            Log.w(TAG, "persist known peers failed: " + t);
        }
    }

    private void persistPexCacheInternal() {
        if (appContext == null) {
            return;
        }
        try {
            JSONObject root = new JSONObject();
            for (Map.Entry<String, PeerInfo> entry : peers.entrySet()) {
                PeerInfo value = entry.getValue();
                if (entry.getKey() == null || value == null) {
                    continue;
                }
                JSONObject item = new JSONObject();
                if (!value.username.isEmpty()) {
                    item.put("username", value.username);
                }
                if (!value.address.isEmpty()) {
                    item.put("address", value.address);
                }
                item.put("timestamp", value.lastSeenMs);
                root.put(entry.getKey(), item);
            }
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_PEX_CACHE, root.toString())
                    .apply();
        } catch (Throwable t) {
            Log.w(TAG, "persist PEX cache failed: " + t);
        }
    }

    private static String normalizeUsername(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim().replace('\n', ' ').replace('\r', ' ');
        if (value.length() > MAX_USERNAME_LENGTH) {
            value = value.substring(0, MAX_USERNAME_LENGTH).trim();
        }
        return value;
    }

    private static boolean isValidEndpointId(String value) {
        if (value == null) {
            return false;
        }
        String id = value.trim();
        if (id.length() == 52) {
            for (int i = 0; i < id.length(); i++) {
                char c = id.charAt(i);
                if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || (c >= '2' && c <= '7'))) {
                    return false;
                }
            }
            return true;
        }
        if (id.length() == 64) {
            for (int i = 0; i < id.length(); i++) {
                char c = id.charAt(i);
                if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                        || (c >= 'A' && c <= 'F'))) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }
}
