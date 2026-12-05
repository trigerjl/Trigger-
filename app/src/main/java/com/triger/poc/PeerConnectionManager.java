package com.triger.poc;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import computer.iroh.Connection;
import computer.iroh.Endpoint;
import computer.iroh.EndpointAddr;
import computer.iroh.EndpointId;
import computer.iroh.IrohErrorKind;
import computer.iroh.IrohException;
import computer.iroh.PathSnapshot;

import kotlinx.coroutines.BuildersKt;
import kotlinx.coroutines.Dispatchers;

/**
 * Управление соединениями Iroh: установка, переиспользование и закрытие
 * соединений с пирами, автоматический fallback через Relay и кэш адресов пиров
 * (relay + прямые IP:port).
 */
public class PeerConnectionManager {
    private static final String TAG = IrohNode.TAG;

    /** Таймаут Relay handshake при установке соединения с пиром. */
    static final long RELAY_CONNECT_TIMEOUT_MS = 30000L;
    /** Таймаут одной попытки установки соединения с пиром. */
    static final long CONNECT_TIMEOUT_MS = RELAY_CONNECT_TIMEOUT_MS;
    /** Быстрый таймаут первой попытки по известному прямому IP. */
    static final long DIRECT_CONNECT_TIMEOUT_MS = 5000L;
    /** Сколько раз повторять dial через Relay. */
    private static final int RELAY_DIAL_ATTEMPTS = 2;
    /** Пауза между повторными попытками dial через Relay. */
    private static final long RELAY_DIAL_RETRY_DELAY_MS = 1500L;
    /** Сколько неудачных Dial подряд считает пир мёртвым. */
    private static final int MAX_CONSECUTIVE_DIAL_FAILURES = 3;
    private static final String DISCOVERY_PREFS = IrohNode.DISCOVERY_PREFS;
    /** Кэш адресов пиров (relay + direct IP:port) для fallback без DNS. */
    private static final String KEY_KNOWN_ADDRS = "known_addrs";

    private final IrohNode node;
    private final Map<String, Connection> connections = new ConcurrentHashMap<>();
    private final Map<String, KnownAddr> knownAddrs = new ConcurrentHashMap<>();
    private final AtomicBoolean knownAddrsLoaded = new AtomicBoolean(false);
    private final Map<String, AtomicInteger> dialFailureCounts = new ConcurrentHashMap<>();
    private final Set<String> dialingPeers = ConcurrentHashMap.newKeySet();
    private volatile Endpoint endpoint;

    PeerConnectionManager(IrohNode node) {
        this.node = node;
    }

    /** Сбрасывает состояние подключений и заново загружает кэш адресов. */
    synchronized void reset(Endpoint ep) {
        endpoint = ep;
        connections.clear();
        dialingPeers.clear();
        dialFailureCounts.clear();
        knownAddrs.clear();
        knownAddrsLoaded.set(false);
        loadKnownAddrs();
    }

    void setEndpoint(Endpoint ep) {
        endpoint = ep;
    }

    void closeAllConnections() {
        for (Connection c : connections.values()) {
            try {
                c.close();
            } catch (Throwable ignored) {
                logIgnored(ignored);
            }
        }
        connections.clear();
        dialingPeers.clear();
    }

    /** Регистрирует входящее соединение, принятое IrohNode. */
    void putConnection(String peerEndpointId, Connection connection) {
        if (peerEndpointId == null || connection == null) {
            return;
        }
        connections.put(peerEndpointId, connection);
    }

    Connection getConnection(String peerEndpointId) {
        return peerEndpointId == null ? null : connections.get(peerEndpointId);
    }

    /** Endpoint ID пиров, с которыми установлено активное соединение. */
    public List<String> getConnectedPeers() {
        List<String> peers = new ArrayList<>();
        for (Map.Entry<String, Connection> entry : connections.entrySet()) {
            if (isConnectionAlive(entry.getValue())) {
                peers.add(entry.getKey());
            }
        }
        Collections.sort(peers);
        return peers;
    }

    /** Пиры, для которых сохранён хотя бы relay или прямой адрес. */
    Set<String> getKnownAddressPeers() {
        return knownAddrs.keySet();
    }

    /** Есть ли живое соединение с пиром. */
    boolean isChannelOpen(String peer) {
        Connection conn = connections.get(peer);
        if (conn == null) {
            return false;
        }
        try {
            return conn.closeReason() == null;
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean isConnectionAlive(Connection conn) {
        try {
            return conn != null && conn.closeReason() == null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Закрывает и удаляет соединение с пиром. */
    public void disconnectPeer(String peerId) {
        String peer = peerId == null ? "" : peerId.trim();
        if (peer.isEmpty()) {
            return;
        }
        Connection conn = connections.remove(peer);
        if (conn == null) {
            return;
        }
        try {
            conn.close();
        } catch (Throwable ignored) {
            logIgnored(ignored);
        }
        Log.i(TAG, "Disconnect: peer " + peer);
    }

    /**
     * Есть ли активный прямой P2P-канал: локальный WebSocket-пир из Wi-Fi-скана
     * или живой IP-путь в Iroh-соединении (не relay).
     */
    public boolean hasActiveDirectP2PConnection() {
        if (P2PNode.getInstance().getConnectedPeers() > 0) {
            return true;
        }
        for (Connection connection : connections.values()) {
            if (!isConnectionAlive(connection)) {
                continue;
            }
            try {
                for (PathSnapshot path : connection.paths()) {
                    if (path.isIp()) {
                        return true;
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Network: failed to read connection paths: " + t);
            }
        }
        return false;
    }

    /** Установлено ли с пиром прямое IP-соединение (не через Relay). */
    public boolean isDirectPeer(String peerEndpointId) {
        if (peerEndpointId == null) {
            return false;
        }
        Connection connection = connections.get(peerEndpointId.trim());
        if (!isConnectionAlive(connection)) {
            return false;
        }
        try {
            for (PathSnapshot path : connection.paths()) {
                if (path.isIp()) {
                    return true;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Network: failed to read peer paths: " + t);
        }
        return false;
    }

    /**
     * Находит активное соединение или создаёт новое. forceDirect=true пытается
     * сначала установить прямой канал; иначе используется обычный Relay-fallback.
     */
    public Connection getOrConnect(String peerId, boolean forceDirect) throws Exception {
        if (forceDirect) {
            return getOrConnect(peerId, false, true, false, DIRECT_CONNECT_TIMEOUT_MS);
        }
        return getOrConnect(peerId);
    }

    Connection getOrConnect(String peerEndpointId) throws Exception {
        return getOrConnect(peerEndpointId, true, false, false, CONNECT_TIMEOUT_MS);
    }

    Connection getOrConnect(String peerEndpointId, boolean relayFallback,
                            boolean preferDirect, long timeoutMs) throws Exception {
        return getOrConnect(peerEndpointId, relayFallback, preferDirect, false, timeoutMs);
    }

    Connection getOrConnect(String peerEndpointId, boolean relayFallback,
                            boolean preferDirect, boolean relayOnly,
                            long timeoutMs) throws Exception {
        Connection existing = connections.get(peerEndpointId);
        if (existing != null) {
            String reason = null;
            try {
                reason = existing.closeReason();
            } catch (Throwable ignored) {
                logIgnored(ignored);
            }
            if (reason == null) {
                return existing;
            }
            connections.remove(peerEndpointId, existing);
        }
        Endpoint ep = endpoint;
        if (ep == null) {
            throw new IllegalStateException("Iroh endpoint not started");
        }
        if (!dialingPeers.add(peerEndpointId)) {
            long waitMs = Math.min(timeoutMs > 0 ? timeoutMs : CONNECT_TIMEOUT_MS, 500L);
            long waitStart = System.currentTimeMillis();
            while (System.currentTimeMillis() - waitStart < waitMs) {
                sleepQuietly(50);
                Connection pending = connections.get(peerEndpointId);
                if (pending != null) {
                    String pendingReason = null;
                    try {
                        pendingReason = pending.closeReason();
                    } catch (Throwable ignored) {
                        logIgnored(ignored);
                    }
                    if (pendingReason == null) {
                        return pending;
                    }
                }
                if (!dialingPeers.contains(peerEndpointId)) {
                    break;
                }
            }
            throw new IllegalStateException(
                    "Connection attempt already in progress for " + peerEndpointId);
        }
        try {
            EndpointId peerId = EndpointId.Companion.fromString(peerEndpointId);
            EndpointAddr addr = null;
            if (relayOnly) {
                addr = buildRelayOnlyAddr(peerId);
                if (addr != null) {
                    Log.i(TAG, "Relay Fallback: connecting via relay only");
                    NetworkFileLogger.log("IrohNode", "Relay Fallback: connecting via relay only");
                    Log.i(TAG, "Dial: relay-only address for " + peerEndpointId
                            + " (" + IrohLogUtils.describeAddr(addr) + ")");
                }
            }
            if (addr == null && preferDirect) {
                // Сначала пробуем известный прямой IP без Relay и DNS-ожидания.
                addr = buildDirectFallback(peerId);
                if (addr != null) {
                    Log.i(TAG, "Dial: direct-first known IP for " + peerEndpointId
                            + " (" + IrohLogUtils.describeAddr(addr) + ")");
                }
            }
            if (addr == null) {
                try {
                    Object r = BuildersKt.runBlocking(Dispatchers.getIO(), (scope, cont) -> {
                        return ep.remoteAddr(peerId, cont);
                    });
                    if (r instanceof EndpointAddr) {
                        addr = (EndpointAddr) r;
                    }
                } catch (Throwable ignored) {
                    logIgnored(ignored);
                }
                rememberAddr(addr);
                // DNS/Pkarr не дал адреса (например, на 4G) — используем knownAddrs:
                // relay + прямой IP из mDNS/P2P. Relay важен при переходе Wi-Fi → 4G,
                // когда старый прямой IP уже недоступен.
                if (!hasAddressing(addr)) {
                    EndpointAddr knownFallback = buildRelayFallback(peerId);
                    if (knownFallback != null) {
                        addr = knownFallback;
                        Log.i(TAG, "Fallback: using knownAddrs (relay + direct) for "
                                + peerEndpointId);
                    } else {
                        EndpointAddr directFallback = buildDirectFallback(peerId);
                        if (directFallback != null) {
                            addr = directFallback;
                        }
                    }
                } else if (relayFallback) {
                    Log.i(TAG, "Fallback: using cached address for " + peerEndpointId
                            + ", DNS retry skipped");
                }
                addr = ensureConfiguredRelay(peerId, addr);
            }
            if (addr == null) {
                addr = new EndpointAddr(peerId, null, Collections.emptyList());
            }
            EndpointAddr dialAddr = addr;
            if (relayFallback && !preferDirect) {
                EndpointAddr relayAddr = relayOnlyAddr(peerId, addr);
                if (relayAddr != null) {
                    dialAddr = relayAddr;
                }
            }
            byte[] alpn = IrohNode.alpnBytes();
            Log.i("IrohDebug", "Dial: local ALPN = " + IrohLogUtils.describeAlpn(alpn)
                    + ", remote = " + peerEndpointId + ", relay = " + node.isRelayPeer(peerEndpointId)
                    + ", relayMode = enabled");
            int attempts = relayFallback && !preferDirect ? RELAY_DIAL_ATTEMPTS : 1;
            Object connObj = null;
            Throwable lastFailure = null;
            for (int attempt = 1; attempt <= attempts; attempt++) {
                EndpointAddr target = dialAddr;
                if (attempt > 1) {
                    sleepQuietly(RELAY_DIAL_RETRY_DELAY_MS);
                    EndpointAddr refreshed = lookupRemoteAddr(ep, peerId);
                    if (refreshed != null) {
                        EndpointAddr relayRefreshed = relayOnlyAddr(peerId, refreshed);
                        if (relayRefreshed != null) {
                            target = relayRefreshed;
                        }
                    }
                }
                Log.i(TAG, "Dial: trying to connect to " + peerEndpointId
                        + " (" + IrohLogUtils.describeAddr(target) + "), attempt=" + attempt
                        + "/" + attempts);
                try {
                    connObj = IrohIo.connectWithTimeout(ep, target, alpn,
                            timeoutMs > 0 ? timeoutMs : CONNECT_TIMEOUT_MS);
                    break;
                } catch (Throwable t) {
                    lastFailure = t;
                    boolean alpnError = t instanceof IrohException
                            && ((IrohException) t).isKind(IrohErrorKind.ALPN);
                    if (alpnError) {
                        Log.e("IrohDebug", "Dial failed: ALPN mismatch with " + peerEndpointId
                                + ", offered=" + IrohLogUtils.describeAlpn(alpn), t);
                        recordDialFailure(peerEndpointId);
                        if (t instanceof Exception) {
                            throw (Exception) t;
                        }
                        throw new RuntimeException(t);
                    }
                    Log.w(TAG, "Dial failed: " + peerEndpointId + ", attempt=" + attempt
                            + "/" + attempts + ", retry=" + (attempt < attempts) + " -> " + t);
                    if (attempt >= attempts) {
                        recordDialFailure(peerEndpointId);
                        if (t instanceof Exception) {
                            throw (Exception) t;
                        }
                        throw new RuntimeException(t);
                    }
                }
            }
            if (connObj == null) {
                recordDialFailure(peerEndpointId);
                if (lastFailure instanceof Exception) {
                    throw (Exception) lastFailure;
                }
                throw new RuntimeException(lastFailure == null
                        ? new IllegalStateException("connect returned: " + connObj)
                        : lastFailure);
            }
            if (!(connObj instanceof Connection)) {
                IllegalStateException error =
                        new IllegalStateException("connect returned: " + connObj);
                Log.e(TAG, "Dial failed: " + peerEndpointId + " -> " + error);
                recordDialFailure(peerEndpointId);
                throw error;
            }
            Connection conn = (Connection) connObj;
            String route = IrohLogUtils.describeConnectionRoute(conn);
            connections.put(peerEndpointId, conn);
            clearDialFailures(peerEndpointId);
            node.notePongReceived(peerEndpointId);
            node.registerKnownPeer(peerEndpointId);
            node.onConnectionEstablished(conn, peerEndpointId, route);
            return conn;
        } finally {
            dialingPeers.remove(peerEndpointId);
        }
    }

    public void connectToPeer(String peerEndpointId) {
        connectToPeer(peerEndpointId, null);
    }

    public void connectToPeer(String peerEndpointId, IrohNode.ConnectCallback callback) {
        final String target = peerEndpointId == null ? "" : peerEndpointId.trim();
        Log.i(TAG, "connect: start to " + target);
        if (target.isEmpty()) {
            Log.i(TAG, "connect: result = error (empty endpointId)");
            if (callback != null) {
                callback.onError(target, "empty endpointId");
            }
            return;
        }
        if (isChannelOpen(target)) {
            Log.i(TAG, "connect: already connected to " + target
                    + ", reusing existing connection");
            if (callback != null) {
                callback.onSuccess(target);
            }
            return;
        }
        node.submitIo(() -> {
            Throwable lastError = null;
            Context ctx = node.getAppContext();
            boolean cellular = NetworkType.CELLULAR.equals(NetworkType.current(ctx));
            String directAddress = cellular ? "" : firstKnownDirectAddress(target);

            // 1) Прямое подключение по известному IP (mDNS/P2P).
            if (!directAddress.isEmpty()) {
                Log.i(TAG, "Connect: direct to " + directAddress);
                IrohLogUtils.timing("direct connect start: peer=" + target + ", ip=" + directAddress);
                try {
                    getOrConnect(target, false, true, DIRECT_CONNECT_TIMEOUT_MS);
                    Log.i(TAG, "connect: result = success (direct) to " + target);
                    NetworkFileLogger.log("IrohNode", "P2P connect (direct): " + target
                            + " via " + directAddress);
                    IrohLogUtils.timing("direct connect ok: peer=" + target + ", ip=" + directAddress);
                    if (callback != null) {
                        callback.onSuccess(target);
                    }
                    return;
                } catch (Throwable t) {
                    lastError = t;
                    IrohLogUtils.timing("direct connect failed: peer=" + target + ", ip=" + directAddress);
                    Log.w(TAG, "Connect: direct failed, falling back to Relay: " + t);
                    NetworkFileLogger.log("IrohNode", "P2P connect fail (direct): " + target
                            + " via " + directAddress + ": " + t);
                }
            } else if (cellular) {
                IrohLogUtils.timing("LTE: direct skipped, relay first: peer=" + target);
            }

            // 2) Relay — только если прямое подключение не удалось.
            // При симметричном NAT прямой IP недостижим, поэтому передаём в
            // connect() EndpointAddr только с relay и без прямых адресов.
            Log.i(TAG, "Connect: relay to " + target);
            IrohLogUtils.timing("relay connect start: peer=" + target);
            try {
                getOrConnect(target, true, false, true, RELAY_CONNECT_TIMEOUT_MS);
                Log.i(TAG, "connect: result = success (relay) to " + target);
                NetworkFileLogger.log("IrohNode", "P2P connect (relay): " + target);
                IrohLogUtils.timing("relay connect ok: peer=" + target);
                if (callback != null) {
                    callback.onSuccess(target);
                }
                return;
            } catch (Throwable t) {
                lastError = t;
                IrohLogUtils.timing("relay connect failed: peer=" + target);
                Log.w(TAG, "Connect: relay failed to " + target + ": " + t);
                NetworkFileLogger.log("IrohNode", "Relay fail: connect to " + target + ": " + t);
            }

            Throwable t = lastError == null
                    ? new IllegalStateException("connect failed") : lastError;
            boolean timedOut = isTimeout(t);
            Log.e(TAG, "connect: result = error to " + target
                    + (timedOut ? " (timed out)" : "") + ": " + t, t);
            Log.e(TAG, "Iroh: connectToPeer failed: " + target, t);
            if (callback != null) {
                callback.onError(target, t.getMessage() == null ? t.toString() : t.getMessage());
            }
            try {
                Log.e(TAG, "Stability: connection error = " + (t.getMessage() == null ? t.toString() : t.getMessage()));
            } catch (Exception ignored) {
                logIgnored(ignored);
            }
        });
    }

    /** Формирует адрес пира только с Relay, без прямых IP (fallback). */
    public EndpointAddr relayOnlyAddr(String peerId) {
        String peer = peerId == null ? "" : peerId.trim();
        if (peer.isEmpty()) {
            return null;
        }
        try {
            return buildRelayOnlyAddr(EndpointId.Companion.fromString(peer));
        } catch (Throwable t) {
            Log.w(TAG, "Relay Fallback: invalid peer id " + peer + ": " + t);
            return null;
        }
    }

    public void rememberPeerAddresses(String peerEndpointId, List<String> addresses) {
        String peer = peerEndpointId == null ? "" : peerEndpointId.trim();
        if (!IrohNode.isValidEndpointId(peer) || addresses == null || addresses.isEmpty()) {
            return;
        }
        KnownAddr known = knownAddrs.get(peer);
        String relay = known == null ? "" : known.relayUrl;
        List<String> direct = known == null
                ? new ArrayList<>() : new ArrayList<>(known.directAddresses);
        boolean changed = false;
        for (String raw : addresses) {
            String address = raw == null ? "" : raw.trim();
            if (address.isEmpty() || !address.contains(":") || direct.contains(address)) {
                continue;
            }
            if (direct.size() >= 8) {
                break;
            }
            direct.add(address);
            changed = true;
        }
        if (!changed) {
            return;
        }
        knownAddrs.put(peer, new KnownAddr(relay, direct));
        persistKnownAddrs();
        Log.i(TAG, "Addr cache: peer=" + peer + " direct=" + direct);
    }

    public void rememberPeerAddress(String peerEndpointId, String address) {
        rememberPeerAddresses(peerEndpointId, Collections.singletonList(address));
    }

    /**
     * HELLO, полученный локальным P2P-каналом: запоминаем Endpoint ID пира и его
     * адреса. Это позволяет сразу подключиться к пиру через Iroh, не ожидая DNS.
     */
    public void rememberPeerFromHello(String peerEndpointId, List<String> addresses) {
        String peer = peerEndpointId == null ? "" : peerEndpointId.trim();
        if (!IrohNode.isValidEndpointId(peer) || peer.equals(node.getSelfEndpointId())) {
            return;
        }
        if (addresses != null && !addresses.isEmpty()) {
            rememberPeerAddresses(peer, addresses);
        }
        node.registerKnownPeer(peer);
        Log.i(TAG, "HELLO: learned peer endpoint id = " + peer
                + ", addrs = " + (addresses == null ? "[]" : addresses));
    }

    void rememberPeerAddressing(String peer, String source) {
        Endpoint ep = endpoint;
        if (ep == null || !IrohNode.isValidEndpointId(peer)) {
            return;
        }
        node.submitIo(() -> {
            try {
                EndpointId peerId = EndpointId.Companion.fromString(peer);
                EndpointAddr addr = lookupRemoteAddr(ep, peerId);
                if (addr == null) {
                    addr = buildRelayFallback(peerId);
                } else {
                    addr = ensureConfiguredRelay(peerId, addr);
                }
                if (addr == null) {
                    Log.w(source, "No addressing saved for " + peer);
                    return;
                }
                rememberAddr(addr);
                Log.i(source, "Saved peer addressing: " + peer + " -> " + IrohLogUtils.describeAddr(addr));
            } catch (Throwable t) {
                Log.w(source, "Failed to save peer addressing for " + peer + ": " + t);
            }
        });
    }

    EndpointAddr lookupRemoteAddr(Endpoint ep, EndpointId peerId) {
        try {
            Object r = BuildersKt.runBlocking(Dispatchers.getIO(), (scope, cont) -> {
                return ep.remoteAddr(peerId, cont);
            });
            return r instanceof EndpointAddr ? (EndpointAddr) r : null;
        } catch (Throwable t) {
            Log.w(TAG, "Iroh: remoteAddr lookup failed: " + t);
            return null;
        }
    }

    private void clearDialFailures(String peerEndpointId) {
        if (peerEndpointId != null) {
            dialFailureCounts.remove(peerEndpointId.trim());
        }
    }

    /** После трёх подряд неудачных Dial пир считается мёртвым и убирается из кэшей. */
    private void recordDialFailure(String peerEndpointId) {
        String peer = peerEndpointId == null ? "" : peerEndpointId.trim();
        if (peer.isEmpty()) {
            return;
        }
        int failures = dialFailureCounts.compute(peer, (key, counter) -> {
            AtomicInteger value = counter == null ? new AtomicInteger() : counter;
            value.incrementAndGet();
            return value;
        }).get();
        if (failures < MAX_CONSECUTIVE_DIAL_FAILURES) {
            Log.w(TAG, "Dial: failure " + failures + "/" + MAX_CONSECUTIVE_DIAL_FAILURES
                    + " for " + peer);
            return;
        }
        dialFailureCounts.remove(peer);
        node.onDialFailureLimit(peer, MAX_CONSECUTIVE_DIAL_FAILURES);
    }

    /** Загружает сохранённые адреса пиров, чтобы fallback работал после холодного старта. */
    void loadKnownAddrs() {
        Context ctx = node.getAppContext();
        if (ctx == null) {
            return;
        }
        try {
            String raw = ctx.getSharedPreferences(DISCOVERY_PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_KNOWN_ADDRS, "");
            if (raw != null && !raw.isEmpty()) {
                JSONObject root = new JSONObject(raw);
                java.util.Iterator<String> keys = root.keys();
                int loaded = 0;
                while (keys.hasNext()) {
                    String peer = keys.next();
                    if (!IrohNode.isValidEndpointId(peer)) {
                        continue;
                    }
                    JSONObject entry = root.optJSONObject(peer);
                    if (entry == null) {
                        continue;
                    }
                    String relay = entry.optString("relay", "").trim();
                    List<String> direct = new ArrayList<>();
                    JSONArray array = entry.optJSONArray("direct");
                    if (array != null) {
                        for (int i = 0; i < array.length(); i++) {
                            String address = array.optString(i, "").trim();
                            if (!address.isEmpty() && address.contains(":")
                                    && !direct.contains(address)) {
                                direct.add(address);
                            }
                        }
                    }
                    if (relay.isEmpty() && direct.isEmpty()) {
                        continue;
                    }
                    knownAddrs.put(peer.trim(), new KnownAddr(relay, direct));
                    loaded++;
                }
                Log.i(TAG, "Addr cache: loaded " + loaded + " peer(s) from prefs");
            }
        } catch (Throwable t) {
            Log.w(TAG, "Iroh: load known addrs failed: " + t);
        } finally {
            knownAddrsLoaded.set(true);
        }
    }

    /** Сохраняет knownAddrs (relay + direct) для fallback после перезапуска приложения. */
    void persistKnownAddrs() {
        Context ctx = node.getAppContext();
        if (ctx == null) {
            return;
        }
        try {
            JSONObject root = new JSONObject();
            for (Map.Entry<String, KnownAddr> entry : knownAddrs.entrySet()) {
                KnownAddr known = entry.getValue();
                if (entry.getKey() == null || known == null) {
                    continue;
                }
                JSONObject item = new JSONObject();
                if (!known.relayUrl.isEmpty()) {
                    item.put("relay", known.relayUrl);
                }
                if (!known.directAddresses.isEmpty()) {
                    JSONArray array = new JSONArray();
                    for (String address : known.directAddresses) {
                        array.put(address);
                    }
                    item.put("direct", array);
                }
                root.put(entry.getKey(), item);
            }
            ctx.getSharedPreferences(DISCOVERY_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_KNOWN_ADDRS, root.toString())
                    .apply();
        } catch (Throwable t) {
            Log.w(TAG, "Iroh: persist known addrs failed: " + t);
        }
    }

    void rememberAddr(EndpointAddr addr) {
        if (addr == null) {
            return;
        }
        try {
            EndpointId id = addr.id();
            String key = id == null ? "" : id.toString();
            String relay = addr.relayUrl();
            List<String> direct = addr.directAddresses();
            if (key.isEmpty()
                    || ((relay == null || relay.isEmpty())
                    && (direct == null || direct.isEmpty()))) {
                return;
            }
            KnownAddr previous = knownAddrs.get(key);
            String mergedRelay = relay == null || relay.isEmpty()
                    ? (previous == null ? "" : previous.relayUrl)
                    : relay;
            List<String> directCopy = new ArrayList<>();
            if (direct != null) {
                for (String raw : direct) {
                    String address = raw == null ? "" : raw.trim();
                    if (!address.isEmpty() && address.contains(":")
                            && !directCopy.contains(address)) {
                        directCopy.add(address);
                    }
                }
            }
            // Не теряем прямой IP, полученный через mDNS/P2P, если DNS вернул
            // только relay: он нужен для fallback при блокировке DNS.
            if (previous != null) {
                for (String address : previous.directAddresses) {
                    if (!directCopy.contains(address) && directCopy.size() < 8) {
                        directCopy.add(address);
                    }
                }
            }
            knownAddrs.put(key, new KnownAddr(mergedRelay, directCopy));
            persistKnownAddrs();
            Log.i(TAG, "Addr cache: " + key + " relay="
                    + (mergedRelay.isEmpty() ? "none" : mergedRelay)
                    + ", direct=" + directCopy);
        } catch (Throwable t) {
            Log.w(TAG, "Addr cache: failed to remember address: " + t);
        }
    }

    String firstKnownDirectAddress(String peer) {
        if (peer == null || peer.isEmpty()) {
            return "";
        }
        KnownAddr known = knownAddrs.get(peer);
        if ((known == null || known.directAddresses.isEmpty()) && !knownAddrsLoaded.get()) {
            loadKnownAddrs();
            known = knownAddrs.get(peer);
        }
        if (known == null) {
            return "";
        }
        for (String raw : known.directAddresses) {
            String address = raw == null ? "" : raw.trim();
            if (!address.isEmpty() && address.contains(":")) {
                return address;
            }
        }
        return "";
    }

    boolean hasKnownDirectAddress(String peer) {
        return !firstKnownDirectAddress(peer).isEmpty();
    }

    /**
     * Прямой адрес пира из кэша (mDNS/P2P/DNS). Используется, когда DNS/Pkarr
     * недоступен: connect() получает EndpointId + IP:port без TXT-резолва.
     */
    EndpointAddr buildDirectFallback(EndpointId peerId) {
        if (peerId == null) {
            return null;
        }
        String peer = peerId.toString();
        KnownAddr known = knownAddrs.get(peer);
        if ((known == null || known.directAddresses.isEmpty()) && !knownAddrsLoaded.get()) {
            // Страховка на случай, если fallback запрошен до загрузки кэша.
            loadKnownAddrs();
            known = knownAddrs.get(peer);
        }
        if (known == null || known.directAddresses.isEmpty()) {
            Log.i(TAG, "Fallback: no known direct address for " + peer);
            return null;
        }
        List<String> direct = new ArrayList<>();
        for (String raw : known.directAddresses) {
            String address = raw == null ? "" : raw.trim();
            if (!address.isEmpty() && address.contains(":") && !direct.contains(address)) {
                direct.add(address);
            }
        }
        if (direct.isEmpty()) {
            Log.i(TAG, "Fallback: no valid direct address for " + peer);
            return null;
        }
        Log.i(TAG, "Fallback: connecting directly to " + direct.get(0));
        if (direct.size() > 1) {
            Log.i(TAG, "Fallback: direct candidates = " + direct);
        }
        return new EndpointAddr(peerId, null, direct);
    }

    EndpointAddr buildRelayFallback(EndpointId peerId) {
        String peer = peerId == null ? "" : peerId.toString();
        KnownAddr known = knownAddrs.get(peer);
        // Seed relay имеет приоритет: через него проходим NAT, когда DNS
        // недоступен. URL задаётся отдельно от Endpoint ID (Circuit Relay).
        String seedRelay = IrohNode.configuredSeedRelayUrl();
        if (!seedRelay.isEmpty()) {
            List<String> direct = known == null
                    ? Collections.emptyList() : known.directAddresses;
            Log.i(TAG, "Fallback: using seed relay for " + peer
                    + " (" + seedRelay + ", direct=" + direct + ")");
            return new EndpointAddr(peerId, seedRelay, direct);
        }
        if (known != null) {
            Log.i(TAG, "Fallback: using known address for " + peer
                    + " (relay=" + (known.relayUrl.isEmpty() ? "none" : known.relayUrl)
                    + ", direct=" + known.directAddresses + ")");
            return new EndpointAddr(peerId, known.relayUrl.isEmpty() ? null : known.relayUrl,
                    known.directAddresses);
        }
        String relay = node.getHomeRelayUrl();
        if (relay != null && !relay.isEmpty()) {
            Log.i(TAG, "Fallback: using home relay for " + peer + " (" + relay + ")");
            return new EndpointAddr(peerId, relay, Collections.emptyList());
        }
        Log.w(TAG, "Fallback: no known relay for " + peer);
        return null;
    }

    private EndpointAddr relayOnlyAddr(EndpointId peerId, EndpointAddr addr) {
        String relay = IrohNode.configuredSeedRelayUrl();
        String key = peerId == null ? "" : peerId.toString();
        List<String> direct = new ArrayList<>();
        if (addr != null) {
            try {
                String current = addr.relayUrl();
                if (relay.isEmpty() && current != null) {
                    relay = current.trim();
                }
                List<String> currentDirect = addr.directAddresses();
                if (currentDirect != null) {
                    for (String raw : currentDirect) {
                        String address = raw == null ? "" : raw.trim();
                        if (!address.isEmpty() && address.contains(":")
                                && !direct.contains(address)) {
                            direct.add(address);
                        }
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Fallback: failed to read address for relay dial: " + t);
            }
        }
        KnownAddr known = knownAddrs.get(key);
        if (relay.isEmpty() && known != null && known.relayUrl != null) {
            relay = known.relayUrl.trim();
        }
        String homeRelay = node.getHomeRelayUrl();
        if (relay.isEmpty() && homeRelay != null) {
            relay = homeRelay.trim();
        }
        if (direct.isEmpty() && known != null) {
            for (String raw : known.directAddresses) {
                String address = raw == null ? "" : raw.trim();
                if (!address.isEmpty() && address.contains(":") && !direct.contains(address)) {
                    direct.add(address);
                }
            }
        }
        if (relay.isEmpty() || peerId == null) {
            return addr;
        }
        Log.i(TAG, "Dial: relay-forced target for " + peerId + " via " + relay
                + ", direct=" + direct);
        return new EndpointAddr(peerId, relay, direct);
    }

    /**
     * Адрес пира только с relay, без прямых IP. Нужен при симметричном NAT:
     * iroh не должен тратить бюджет соединения на недостижимые direct-адреса
     * из Pkarr/DNS — маршрут строится исключительно через Relay.
     */
    private EndpointAddr buildRelayOnlyAddr(EndpointId peerId) {
        if (peerId == null) {
            return null;
        }
        String peer = peerId.toString();
        String relay = IrohNode.configuredSeedRelayUrl();
        if (relay.isEmpty()) {
            KnownAddr known = knownAddrs.get(peer);
            if ((known == null || known.relayUrl.isEmpty()) && !knownAddrsLoaded.get()) {
                loadKnownAddrs();
                known = knownAddrs.get(peer);
            }
            if (known != null && !known.relayUrl.isEmpty()) {
                relay = known.relayUrl.trim();
            }
        }
        String homeRelay = node.getHomeRelayUrl();
        if (relay.isEmpty() && homeRelay != null) {
            relay = homeRelay.trim();
        }
        if (relay.isEmpty()) {
            Log.w(TAG, "Relay Fallback: no relay URL for " + peer);
            return null;
        }
        return new EndpointAddr(peerId, relay, Collections.emptyList());
    }

    /**
     * Добавляет публичный relay к адресу пира, если relay ещё не указан.
     * Это страхует от пустых Pkarr-записей: даже без direct-адресов
     * подключение пойдёт через уже настроенный relay.
     */
    private EndpointAddr ensureConfiguredRelay(EndpointId peerId, EndpointAddr addr) {
        String configured = IrohNode.configuredSeedRelayUrl();
        if (peerId == null || configured.isEmpty()) {
            return addr;
        }
        String relay = "";
        List<String> direct = Collections.emptyList();
        if (addr != null) {
            try {
                String currentRelay = addr.relayUrl();
                if (currentRelay != null) {
                    relay = currentRelay.trim();
                }
                List<String> currentDirect = addr.directAddresses();
                if (currentDirect != null) {
                    direct = currentDirect;
                }
            } catch (Throwable t) {
                Log.w(TAG, "Fallback: failed to read cached address: " + t);
            }
        }
        if (!relay.isEmpty()) {
            return addr;
        }
        Log.i(TAG, "Fallback: adding configured relay " + configured
                + " for " + peerId + " (direct=" + direct + ")");
        return new EndpointAddr(peerId, configured, direct);
    }

    static boolean hasAddressing(EndpointAddr addr) {
        if (addr == null) {
            return false;
        }
        try {
            String relay = addr.relayUrl();
            List<String> direct = addr.directAddresses();
            return (relay != null && !relay.isEmpty())
                    || (direct != null && !direct.isEmpty());
        } catch (Throwable t) {
            return false;
        }
    }

    /** Проверяет, является ли ошибка таймаутом (timed out / timeout / deadline). */
    private static boolean isTimeout(Throwable t) {
        Throwable current = t;
        int depth = 0;
        while (current != null && depth++ < 8) {
            String msg = current.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase(java.util.Locale.ROOT);
                if (lower.contains("timed out") || lower.contains("timeout")
                        || lower.contains("deadline")) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void logIgnored(Throwable ignored) {
        android.util.Log.e("IrohNode", "Ignored exception in PeerConnectionManager", ignored);
        NetworkFileLogger.log("IrohNode", "Ignored exception: " + ignored.getMessage());
    }

    private static final class KnownAddr {
        final String relayUrl;
        final List<String> directAddresses;

        KnownAddr(String relayUrl, List<String> directAddresses) {
            this.relayUrl = relayUrl;
            this.directAddresses = Collections.unmodifiableList(
                    new ArrayList<>(directAddresses));
        }
    }
}
