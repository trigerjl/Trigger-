package com.triger.poc;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import computer.iroh.GossipNode;
import computer.iroh.TopicEvent;
import computer.iroh.TopicSubscription;

/**
 * Управление групповыми чатами поверх Iroh gossip.
 * Не затрагивает личные DM (ChatManager).
 */
public class GroupManager {
    private static final String TAG = "GroupManager";
    static final String TOPIC_PREFIX = "triger-group-";
    static final String MSG_TYPE = "group_msg";
    static final int MSG_VERSION = 1;
    static final String ANNOUNCE_PREFIX = "GROUP_ANNOUNCE:";

    private static final long SUBSCRIBE_TIMEOUT_MS = 20_000L;
    private static final int SUBSCRIBE_ATTEMPTS = 3;
    private static final long SUBSCRIBE_RETRY_DELAY_MS = 2_000L;
    private static final long EVENT_TIMEOUT_MS = 30_000L;

    public interface GroupMessageListener {
        void onGroupMessage(String groupId, ChatDatabase.GroupMessage message);
    }

    public interface GroupDiscoveryListener {
        void onGroupDiscovered(Group group);
    }

    private static volatile GroupManager instance;

    private final Context appContext;
    private final ChatDatabase db;
    private final IrohNode irohNode;
    private final ExecutorService ioExec = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "group-io");
        t.setDaemon(true);
        return t;
    });
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, TopicSubscription> subscriptions = new ConcurrentHashMap<>();
    private final Map<String, AtomicBoolean> loopsRunning = new ConcurrentHashMap<>();
    private volatile GroupMessageListener listener;
    private volatile GroupDiscoveryListener discoveryListener;

    private GroupManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.db = ChatDatabase.getInstance(appContext);
        this.irohNode = IrohNode.getInstance();
    }

    public static GroupManager getInstance(Context context) {
        if (instance == null) {
            synchronized (GroupManager.class) {
                if (instance == null) {
                    instance = new GroupManager(context);
                }
            }
        }
        return instance;
    }

    public void setListener(GroupMessageListener listener) {
        this.listener = listener;
    }

    public void setDiscoveryListener(GroupDiscoveryListener discoveryListener) {
        this.discoveryListener = discoveryListener;
    }

    /** Создаёт группу, сохраняет в БД, подписывается на топик и анонсирует в радар. */
    public Group createGroup(String name) {
        String safeName = name == null ? "" : name.trim();
        String id = UUID.randomUUID().toString();
        String topicId = TOPIC_PREFIX + id;
        Group group = new Group(id, safeName, topicId, System.currentTimeMillis());
        db.createGroup(group);
        subscribeGroup(group);
        announceGroupToRadar(group);
        return group;
    }

    /** Подписка на известную группу (идемпотентно). */
    public void subscribeGroup(Group group) {
        if (group == null || group.topicId == null || group.topicId.isEmpty()) {
            return;
        }
        if (subscriptions.containsKey(group.topicId)) {
            return;
        }
        // маркер, чтобы не запустить параллельные подписки
        if (loopsRunning.putIfAbsent(group.topicId, new AtomicBoolean(true)) != null) {
            return;
        }
        final String topicId = group.topicId;
        final String groupId = group.id;
        ioExec.submit(() -> subscribeWithRetry(groupId, topicId));
    }

    /** Подписывается на все группы из БД (вызывать после старта IrohNode). */
    public void subscribeAllKnownGroups() {
        List<Group> groups;
        try {
            groups = db.listGroups();
        } catch (Throwable t) {
            Log.w(TAG, "subscribeAllKnownGroups: db error", t);
            return;
        }
        for (Group g : groups) {
            subscribeGroup(g);
        }
    }

    /** Отправляет сообщение в группу. Возвращает локальный rowId или -1. */
    public long sendGroupMessage(String groupId, String text) {
        String payload = text == null ? "" : text.trim();
        if (payload.isEmpty() || groupId == null || groupId.isEmpty()) {
            return -1L;
        }
        Group group = db.getGroupById(groupId);
        if (group == null) {
            Log.w(TAG, "sendGroupMessage: unknown group " + groupId);
            return -1L;
        }
        String senderId = selfEndpointId();
        long ts = System.currentTimeMillis();
        String dedup = computeDedupKey(groupId, senderId, ts, payload);
        long rowId = db.saveGroupMessage(groupId, senderId, payload, ts,
                ChatDatabase.STATUS_DELIVERED, dedup);
        // Отправляем даже если локально не сохранилось по редкой причине? нет — rowId -1 значит дубль/ошибка.
        if (rowId < 0) {
            return -1L;
        }
        final String json = buildMessageJson(groupId, senderId, payload, ts);
        final String topicId = group.topicId;
        ioExec.submit(() -> broadcast(topicId, json));
        return rowId;
    }

    public void shutdown() {
        for (Map.Entry<String, AtomicBoolean> e : loopsRunning.entrySet()) {
            e.getValue().set(false);
        }
        for (Map.Entry<String, TopicSubscription> e : subscriptions.entrySet()) {
            safeClose(e.getValue());
        }
        subscriptions.clear();
        loopsRunning.clear();
        ioExec.shutdownNow();
    }

    /** Отписка от одной группы (без остановки всего менеджера). */
    public void shutdown(String groupId) {
        if (groupId == null || groupId.isEmpty()) return;
        Group g = null;
        try { g = db.getGroupById(groupId); } catch (Throwable ignored) {}
        String topicId = g != null ? g.topicId : (TOPIC_PREFIX + groupId);
        AtomicBoolean running = loopsRunning.remove(topicId);
        if (running != null) running.set(false);
        TopicSubscription sub = subscriptions.remove(topicId);
        if (sub != null) safeClose(sub);
    }

    /** Обработка GROUP_ANNOUNCE из глобального радара (вызывается из IrohNode). */
    public void handleGroupAnnounce(String payload) {
        Group discovered = parseGroupAnnounce(payload);
        if (discovered == null) {
            return;
        }
        handleGroupDiscovered(discovered.id, discovered.topicId, discovered.name);
    }

    /** Обработка разобранного анонса группы (без автоподписки). */
    public void handleGroupDiscovered(String groupId, String topicId, String name) {
        if (groupId == null || groupId.isEmpty() || topicId == null || topicId.isEmpty()) {
            return;
        }
        db.upsertGroupFromDiscovery(groupId, name, topicId);
        Group stored = db.getGroupById(groupId);
        final Group result = stored != null ? stored : new Group(groupId, name, topicId, 0L);
        GroupDiscoveryListener l = discoveryListener;
        if (l != null) {
            mainHandler.post(() -> l.onGroupDiscovered(result));
        }
    }

    /** Upsert группы, найденной через DHT/радар (без автоподписки). */
    public void upsertGroupFromDiscovery(String groupId, String name, String topicId) {
        db.upsertGroupFromDiscovery(groupId, name, topicId);
    }


    // ==================== internal ====================

    private void subscribeWithRetry(String groupId, String topicId) {
        AtomicBoolean running = loopsRunning.get(topicId);
        if (running == null) {
            return;
        }
        for (int attempt = 1; attempt <= SUBSCRIBE_ATTEMPTS && running.get(); attempt++) {
            try {
                GossipNode gn = irohNode.getGossipNode();
                if (gn == null || !irohNode.isNodeStarted()) {
                    throw new IllegalStateException("Iroh node/gossip not ready");
                }
                byte[] topicBytes = topicId.getBytes(StandardCharsets.UTF_8);
                TopicSubscription sub = IrohIo.subscribeWithDiscovery(
                        gn, topicBytes, Collections.emptyList(),
                        IrohIo.defaultTopicDiscoveryOptions(), SUBSCRIBE_TIMEOUT_MS);
                if (!running.get()) {
                    safeClose(sub);
                    return;
                }
                TopicSubscription prev = subscriptions.put(topicId, sub);
                if (prev != null && prev != sub) {
                    safeClose(prev);
                }
                Log.i(TAG, "Subscribed group " + groupId + " topic=" + topicId);
                runEventLoop(groupId, topicId, sub, running);
                return; // event loop exited (shutdown/restart) — не ретраим бесконечно
            } catch (Throwable t) {
                Log.w(TAG, "Group subscribe attempt " + attempt + "/" + SUBSCRIBE_ATTEMPTS
                        + " failed for " + topicId + ": " + t);
                if (attempt < SUBSCRIBE_ATTEMPTS) {
                    sleepQuietly(SUBSCRIBE_RETRY_DELAY_MS);
                } else {
                    Log.e(TAG, "Giving up subscribing group " + groupId, t);
                    loopsRunning.remove(topicId, running);
                }
            }
        }
    }

    private void runEventLoop(String groupId, String topicId,
                              TopicSubscription sub, AtomicBoolean running) {
        while (running.get() && irohNode.isNodeStarted()) {
            try {
                TopicEvent ev = IrohIo.nextTopicEvent(sub, EVENT_TIMEOUT_MS);
                if (ev == null) {
                    continue;
                }
                if (ev instanceof TopicEvent.Received) {
                    TopicEvent.Received received = (TopicEvent.Received) ev;
                    if (received.getMessage() == null) {
                        continue;
                    }
                    byte[] bytes = received.getMessage().getContent();
                    if (bytes == null || bytes.length == 0) {
                        continue;
                    }
                    String payload = new String(bytes, StandardCharsets.UTF_8);
                    handleIncomingPayload(groupId, topicId, payload);
                }
            } catch (Throwable t) {
                if (!running.get() || Thread.currentThread().isInterrupted()) {
                    break;
                }
                Log.w(TAG, "Group event loop error (" + groupId + "): " + t);
                sleepQuietly(500L);
            }
        }
        if (subscriptions.remove(topicId, sub)) {
            safeClose(sub);
        }
    }

    private void handleIncomingPayload(String expectedGroupId, String topicId, String payload) {
        ParsedMessage msg = parseGroupMessage(payload);
        if (msg == null) {
            // поддержка плоского формата: GROUP_MSG:{groupId}:{senderId}:{text}
            msg = parseFlatGroupMessage(payload);
        }
        if (msg == null) {
            return;
        }
        if (!expectedGroupId.equals(msg.groupId)) {
            Log.w(TAG, "GroupId mismatch: expected=" + expectedGroupId + " got=" + msg.groupId);
            return;
        }
        String self = selfEndpointId();
        if (self != null && !self.isEmpty() && self.equals(msg.senderId)) {
            return; // своё сообщение
        }
        String dedup = computeDedupKey(msg.groupId, msg.senderId, msg.timestamp, msg.text);
        long rowId = db.saveGroupMessage(msg.groupId, msg.senderId, msg.text,
                msg.timestamp, ChatDatabase.STATUS_DELIVERED, dedup);
        if (rowId < 0) {
            return; // дубликат или ошибка
        }
        final ChatDatabase.GroupMessage stored = new ChatDatabase.GroupMessage(
                rowId, msg.groupId, msg.senderId, msg.text, msg.timestamp,
                ChatDatabase.STATUS_DELIVERED);
        final String gid = msg.groupId;
        GroupMessageListener l = listener;
        if (l != null) {
            mainHandler.post(() -> l.onGroupMessage(gid, stored));
        }
        if (!GroupChatActivity.isActiveFor(gid)) {
            UnreadCounter.getInstance(appContext).increment(GroupChatActivity.groupKey(gid));
            String groupName = gid;
            try {
                Group g = db.getGroupById(gid);
                if (g != null && g.name != null && !g.name.trim().isEmpty()) {
                    groupName = g.name.trim();
                }
            } catch (Throwable ignored) {}
            NotificationHelper.showGroupMessageNotification(appContext, gid, groupName, msg.text);
        }
    }

    private void broadcast(String topicId, String json) {
        TopicSubscription sub = subscriptions.get(topicId);
        if (sub == null) {
            Log.w(TAG, "broadcast: no subscription for " + topicId);
            return;
        }
        try {
            IrohIo.broadcastTopicMessage(sub, json.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable t) {
            Log.w(TAG, "broadcast failed for " + topicId, t);
        }
    }

    private void announceGroupToRadar(Group group) {
        if (group == null) return;
        ioExec.submit(() -> {
            try {
                String payload = buildGroupAnnounce(group);
                irohNode.broadcastOnGlobalTopic(payload);
            } catch (Throwable t) {
                Log.w(TAG, "announceGroupToRadar failed", t);
            }
        });
    }

    private String selfEndpointId() {
        try {
            String id = irohNode.getEndpointId();
            return id == null ? "" : id.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private static void safeClose(TopicSubscription sub) {
        if (sub == null) return;
        try {
            sub.close();
        } catch (Throwable ignored) {
        }
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ==================== protocol / parsing (static for tests) ====================

    static String buildMessageJson(String groupId, String senderId, String text, long ts) {
        try {
            JSONObject o = new JSONObject();
            o.put("type", MSG_TYPE);
            o.put("v", MSG_VERSION);
            o.put("groupId", groupId);
            o.put("senderId", senderId);
            o.put("text", text);
            o.put("ts", ts);
            return o.toString();
        } catch (Throwable t) {
            // fallback to flat
            return "GROUP_MSG:" + safe(groupId) + ":" + safe(senderId) + ":" + safe(text);
        }
    }

    static ParsedMessage parseGroupMessage(String payload) {
        if (payload == null) return null;
        String p = payload.trim();
        if (!p.startsWith("{")) return null;
        try {
            JSONObject o = new JSONObject(p);
            if (!MSG_TYPE.equals(o.optString("type"))) return null;
            String groupId = o.optString("groupId", "");
            String senderId = o.optString("senderId", "");
            String text = o.optString("text", "");
            long ts = o.optLong("ts", 0L);
            if (groupId.isEmpty() || senderId.isEmpty() || text.isEmpty()) return null;
            if (ts <= 0L) ts = System.currentTimeMillis();
            return new ParsedMessage(groupId, senderId, text, ts);
        } catch (Throwable t) {
            return null;
        }
    }

    static ParsedMessage parseFlatGroupMessage(String payload) {
        if (payload == null) return null;
        String p = payload.trim();
        if (!p.startsWith("GROUP_MSG:")) return null;
        String rest = p.substring("GROUP_MSG:".length());
        // GROUP_MSG:{groupId}:{senderId}:{text} (text may contain :)
        String[] parts = rest.split(":", 3);
        if (parts.length < 3) return null;
        String groupId = parts[0].trim();
        String senderId = parts[1].trim();
        String text = parts[2];
        if (groupId.isEmpty() || senderId.isEmpty() || text.isEmpty()) return null;
        return new ParsedMessage(groupId, senderId, text, System.currentTimeMillis());
    }

    static String buildGroupAnnounce(Group group) {
        // GROUP_ANNOUNCE:{groupId}:{topicId}:{name}
        return ANNOUNCE_PREFIX + safe(group.id) + ":" + safe(group.topicId) + ":" + safe(group.name);
    }

    /** Решает, что сохранить при обнаружении группы (новая/обновление имени). */
    static Group groupForDiscovery(Group existing, String groupId, String name,
                                   String topicId, long now) {
        if (groupId == null || groupId.isEmpty() || topicId == null || topicId.isEmpty()) {
            return null;
        }
        String safeName = name == null ? "" : name;
        if (existing == null) {
            return new Group(groupId, safeName, topicId, now);
        }
        // Группа уже есть — обновляем имя, если пришло непустое новое.
        if (!safeName.isEmpty() && !safeName.equals(existing.name)) {
            return new Group(existing.id, safeName, existing.topicId, existing.createdAt);
        }
        return null;
    }

    static Group parseGroupAnnounce(String payload) {

        if (payload == null) return null;
        String p = payload.trim();
        if (!p.startsWith(ANNOUNCE_PREFIX)) return null;
        String rest = p.substring(ANNOUNCE_PREFIX.length());
        String[] parts = rest.split(":", 3);
        if (parts.length < 2) return null;
        String groupId = parts[0].trim();
        String topicId = parts[1].trim();
        String name = parts.length >= 3 ? parts[2] : "";
        if (groupId.isEmpty() || topicId.isEmpty()) return null;
        return new Group(groupId, name, topicId, 0L);
    }

    static String computeDedupKey(String groupId, String senderId, long ts, String text) {
        String base = safe(groupId) + "|" + safe(senderId) + "|" + ts + "|" + safe(text);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(base.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (int i = 0; i < digest.length; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (Throwable t) {
            return Integer.toHexString(base.hashCode());
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    static final class ParsedMessage {
        final String groupId;
        final String senderId;
        final String text;
        final long timestamp;

        ParsedMessage(String groupId, String senderId, String text, long timestamp) {
            this.groupId = groupId;
            this.senderId = senderId;
            this.text = text;
            this.timestamp = timestamp;
        }
    }
}
