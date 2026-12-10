package com.triger.poc;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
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
    static final String FILE_OFFER_TYPE = "group_file_offer";
    static final String FILE_REQUEST_TYPE = "file_request";
    static final int MSG_VERSION = 1;
    static final String ANNOUNCE_PREFIX = "GROUP_ANNOUNCE:";
    static final String GROUP_FILE_REQ_PREFIX = "GROUP_FILE_REQ:";
    static final String GROUP_FILE_REQ_ERR_PREFIX = "GROUP_FILE_REQ_ERR:";

    public static final int FILE_ERROR_OFFLINE = 1;
    public static final int FILE_ERROR_FAILED = 2;
    private static final long DOWNLOAD_TIMEOUT_MS = 60_000L;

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

    public interface GroupFileListener {
        void onFileOffer(String groupId, ChatDatabase.GroupMessage message);
        void onFileProgress(String groupId, String msgId, long bytesDone, long totalBytes);
        void onFileDownloaded(String groupId, String msgId, String filePath);
        void onFileError(String groupId, String msgId, int errorCode);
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
    private final java.util.Set<String> downloadsInProgress =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    private volatile GroupMessageListener listener;
    private volatile GroupDiscoveryListener discoveryListener;
    private volatile GroupFileListener fileListener;

    private GroupManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.db = ChatDatabase.getInstance(appContext);
        this.irohNode = IrohNode.getInstance();
        this.irohNode.setGroupFileTransferListener(new IrohNode.GroupFileTransferListener() {
            @Override
            public void onProgress(String groupId, String msgId, long bytesDone, long totalBytes) {
                notifyFileProgress(groupId, msgId, bytesDone, totalBytes);
            }

            @Override
            public void onFileReceived(String groupId, String fromEndpointId,
                                       String filePath, FileTransferManager.FileHeader meta) {
                onGroupFileReceived(groupId, filePath, meta);
            }

            @Override
            public void onError(String groupId, String msgId, String error) {
                onGroupFileError(groupId, msgId, error);
            }
        });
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

    public void setFileListener(GroupFileListener fileListener) {
        this.fileListener = fileListener;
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

    /**
     * Публикует предложение файла в группе. Сам файл не отправляется:
     * получатели скачивают его напрямую у отправителя по запросу.
     */
    public long sendFileOffer(String groupId, File file) {
        if (groupId == null || groupId.isEmpty() || file == null || !file.isFile()) {
            return -1L;
        }
        Group group = db.getGroupById(groupId);
        if (group == null) {
            Log.w(TAG, "sendFileOffer: unknown group " + groupId);
            return -1L;
        }
        FileTransferManager.FileTransferState state =
                FileTransferManager.prepareOutgoing(file, groupId);
        if (state.status == FileTransferManager.Status.FAILED) {
            return -1L;
        }
        String senderId = selfEndpointId();
        long ts = System.currentTimeMillis();
        String name = state.name.isEmpty() ? file.getName() : state.name;
        String mime = guessMime(file);
        String dedup = "gfile:" + state.msgId;
        long rowId = db.saveGroupFileMessage(groupId, senderId, name, ts,
                ChatDatabase.STATUS_DELIVERED, dedup, file.getAbsolutePath(),
                state.size, mime, state.msgId);
        if (rowId < 0) {
            return -1L;
        }
        final String json = buildFileOfferJson(groupId, state.msgId, senderId,
                name, state.size, mime, state.sha256);
        final String topicId = group.topicId;
        ioExec.submit(() -> broadcast(topicId, json));
        return rowId;
    }

    /** Запрашивает файл у отправителя и принимает его через group-listener. */
    public void downloadFile(String groupId, String msgId, String senderId) {
        if (groupId == null || groupId.isEmpty()
                || msgId == null || msgId.isEmpty()
                || senderId == null || senderId.isEmpty()) {
            return;
        }
        ChatDatabase.GroupMessage msg = db.getGroupMessageByFileMsgId(groupId, msgId);
        if (msg == null) {
            notifyFileError(groupId, msgId, FILE_ERROR_FAILED);
            return;
        }
        if (msg.filePath != null && !msg.filePath.isEmpty()
                && new File(msg.filePath).isFile()) {
            notifyFileDownloaded(groupId, msgId, msg.filePath);
            return;
        }
        final String gid = groupId;
        final String mid = msgId;
        final String sid = senderId.trim();
        if (!downloadsInProgress.add(mid)) {
            return;
        }
        notifyFileProgress(gid, mid, 0L, msg.fileSize);
        irohNode.connectToPeer(sid, new IrohNode.ConnectCallback() {
            @Override
            public void onSuccess(String endpointId) {
                ioExec.submit(() -> sendFileRequest(gid, mid, sid));
            }

            @Override
            public void onError(String endpointId, String message) {
                downloadsInProgress.remove(mid);
                notifyFileError(gid, mid, FILE_ERROR_OFFLINE);
            }
        });
    }

    private void sendFileRequest(String groupId, String msgId, String senderId) {
        final String json = buildFileRequestJson(msgId, groupId);
        irohNode.sendMessage(senderId, GROUP_FILE_REQ_PREFIX + json,
                new IrohNode.SendCallback() {
                    @Override
                    public void onSent(String endpointId) {
                        mainHandler.postDelayed(() -> {
                            if (downloadsInProgress.remove(msgId)) {
                                notifyFileError(groupId, msgId, FILE_ERROR_FAILED);
                            }
                        }, DOWNLOAD_TIMEOUT_MS);
                    }

                    @Override
                    public void onError(String endpointId, String message) {
                        downloadsInProgress.remove(msgId);
                        notifyFileError(groupId, msgId, FILE_ERROR_OFFLINE);
                    }
                });
    }

    /** Вызывается из IrohMessageRouter при получении GROUP_FILE_REQ. */
    public void handleFileRequest(String from, String payload) {
        ParsedFileRequest req = parseFileRequest(payload);
        if (req == null) {
            return;
        }
        ChatDatabase.GroupMessage msg =
                db.getGroupMessageByFileMsgId(req.groupId, req.msgId);
        if (msg == null || !msg.isFile()) {
            sendFileRequestError(from, req.groupId, req.msgId, "unknown");
            return;
        }
        String self = selfEndpointId();
        boolean owner = ChatDatabase.SENDER_SELF.equals(msg.senderId)
                || (!self.isEmpty() && self.equals(msg.senderId));
        if (!owner) {
            sendFileRequestError(from, req.groupId, req.msgId, "not owner");
            return;
        }
        File file = (msg.filePath == null || msg.filePath.isEmpty())
                ? null : new File(msg.filePath);
        if (file == null || !file.isFile()) {
            sendFileRequestError(from, req.groupId, req.msgId, "missing");
            return;
        }
        irohNode.sendFileToPeer(from, file, req.msgId, req.groupId, null);
    }

    /** Вызывается из IrohMessageRouter при ошибке запроса файла. */
    public void handleFileRequestError(String from, String payload) {
        ParsedFileRequest req = parseFileRequestError(payload);
        if (req == null) {
            return;
        }
        downloadsInProgress.remove(req.msgId);
        notifyFileError(req.groupId, req.msgId, FILE_ERROR_FAILED);
    }

    private void sendFileRequestError(String to, String groupId, String msgId, String reason) {
        try {
            JSONObject o = new JSONObject();
            o.put("type", FILE_REQUEST_TYPE);
            o.put("v", MSG_VERSION);
            o.put("msgId", msgId);
            o.put("groupId", groupId);
            o.put("error", reason == null ? "failed" : reason);
            irohNode.sendMessage(to, GROUP_FILE_REQ_ERR_PREFIX + o);
        } catch (Throwable t) {
            Log.w(TAG, "sendFileRequestError failed", t);
        }
    }

    private void onGroupFileReceived(String groupId, String filePath,
                                     FileTransferManager.FileHeader header) {
        if (header == null || groupId == null || groupId.isEmpty()) {
            return;
        }
        db.updateGroupFileLocalPath(groupId, header.msgId, filePath);
        downloadsInProgress.remove(header.msgId);
        notifyFileDownloaded(groupId, header.msgId, filePath);
    }

    private void onGroupFileError(String groupId, String msgId, String error) {
        downloadsInProgress.remove(msgId);
        notifyFileError(groupId, msgId, FILE_ERROR_FAILED);
    }

    private void notifyFileProgress(String groupId, String msgId,
                                    long bytesDone, long totalBytes) {
        GroupFileListener l = fileListener;
        if (l != null) {
            mainHandler.post(() -> l.onFileProgress(groupId, msgId, bytesDone, totalBytes));
        }
    }

    private void notifyFileDownloaded(String groupId, String msgId, String filePath) {
        GroupFileListener l = fileListener;
        if (l != null) {
            mainHandler.post(() -> l.onFileDownloaded(groupId, msgId, filePath));
        }
    }

    private void notifyFileError(String groupId, String msgId, int errorCode) {
        GroupFileListener l = fileListener;
        if (l != null) {
            mainHandler.post(() -> l.onFileError(groupId, msgId, errorCode));
        }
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
            // Новый тип: предложение файла (метаданные, без автозагрузки).
            if (tryHandleFileOffer(expectedGroupId, payload)) {
                return;
            }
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

    /** true — payload распознан как file offer (даже если отклонён/дубликат). */
    private boolean tryHandleFileOffer(String expectedGroupId, String payload) {
        ParsedFileOffer offer = parseFileOffer(payload);
        if (offer == null) {
            return false;
        }
        if (!expectedGroupId.equals(offer.groupId)) {
            Log.w(TAG, "File offer group mismatch: expected=" + expectedGroupId
                    + " got=" + offer.groupId);
            return true;
        }
        String self = selfEndpointId();
        if (!self.isEmpty() && self.equals(offer.senderId)) {
            return true; // своё предложение
        }
        String dedup = "gfile:" + offer.msgId;
        long rowId = db.saveGroupFileMessage(offer.groupId, offer.senderId, offer.name,
                System.currentTimeMillis(), ChatDatabase.STATUS_DELIVERED, dedup,
                "", offer.size, offer.mime, offer.msgId);
        if (rowId < 0) {
            return true; // дубликат
        }
        final ChatDatabase.GroupMessage stored =
                db.getGroupMessageByFileMsgId(offer.groupId, offer.msgId);
        if (stored == null) {
            return true;
        }
        final String gid = offer.groupId;
        GroupMessageListener l = listener;
        if (l != null) {
            mainHandler.post(() -> l.onGroupMessage(gid, stored));
        }
        GroupFileListener fl = fileListener;
        if (fl != null) {
            mainHandler.post(() -> fl.onFileOffer(gid, stored));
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
            NotificationHelper.showGroupMessageNotification(appContext, gid, groupName, offer.name);
        }
        return true;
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

    static String buildFileOfferJson(String groupId, String msgId, String senderId,
                                     String name, long size, String mime, String sha256) {
        try {
            JSONObject o = new JSONObject();
            o.put("type", FILE_OFFER_TYPE);
            o.put("v", MSG_VERSION);
            o.put("groupId", safe(groupId));
            o.put("msgId", safe(msgId));
            o.put("senderId", safe(senderId));
            o.put("name", safe(name));
            o.put("size", Math.max(0L, size));
            o.put("mime", safe(mime));
            o.put("sha256", safe(sha256));
            return o.toString();
        } catch (Throwable t) {
            return "{}";
        }
    }

    static ParsedFileOffer parseFileOffer(String payload) {
        if (payload == null) return null;
        String p = payload.trim();
        if (!p.startsWith("{")) return null;
        try {
            JSONObject o = new JSONObject(p);
            if (!FILE_OFFER_TYPE.equals(o.optString("type", ""))) return null;
            String groupId = o.optString("groupId", "").trim();
            String msgId = o.optString("msgId", "").trim();
            String senderId = o.optString("senderId", "").trim();
            String name = o.optString("name", "").trim();
            long size = o.optLong("size", -1L);
            String mime = o.optString("mime", "");
            String sha256 = o.optString("sha256", "").trim();
            if (groupId.isEmpty() || msgId.isEmpty() || senderId.isEmpty()
                    || name.isEmpty()) {
                return null;
            }
            if (size <= 0L || size > FileMessage.MAX_FILE_BYTES) return null;
            if (sha256.isEmpty()) return null;
            return new ParsedFileOffer(groupId, msgId, senderId, name, size, mime, sha256);
        } catch (Throwable t) {
            return null;
        }
    }

    static String buildFileRequestJson(String msgId, String groupId) {
        try {
            JSONObject o = new JSONObject();
            o.put("type", FILE_REQUEST_TYPE);
            o.put("v", MSG_VERSION);
            o.put("msgId", safe(msgId));
            o.put("groupId", safe(groupId));
            return o.toString();
        } catch (Throwable t) {
            return "{}";
        }
    }

    static ParsedFileRequest parseFileRequest(String payload) {
        if (payload == null) return null;
        String p = payload.trim();
        if (!p.startsWith("{")) return null;
        try {
            JSONObject o = new JSONObject(p);
            if (!FILE_REQUEST_TYPE.equals(o.optString("type", ""))) return null;
            String msgId = o.optString("msgId", "").trim();
            String groupId = o.optString("groupId", "").trim();
            if (msgId.isEmpty() || groupId.isEmpty()) return null;
            return new ParsedFileRequest(groupId, msgId);
        } catch (Throwable t) {
            return null;
        }
    }

    static ParsedFileRequest parseFileRequestError(String payload) {
        return parseFileRequest(payload);
    }

    static String guessMime(File file) {
        if (file == null) return "application/octet-stream";
        String name = file.getName().toLowerCase(java.util.Locale.US);
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".gif")) return "image/gif";
        if (name.endsWith(".webp")) return "image/webp";
        if (name.endsWith(".pdf")) return "application/pdf";
        if (name.endsWith(".txt")) return "text/plain";
        if (name.endsWith(".mp4")) return "video/mp4";
        if (name.endsWith(".mp3")) return "audio/mpeg";
        return "application/octet-stream";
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

    static final class ParsedFileOffer {
        final String groupId;
        final String msgId;
        final String senderId;
        final String name;
        final long size;
        final String mime;
        final String sha256;

        ParsedFileOffer(String groupId, String msgId, String senderId, String name,
                        long size, String mime, String sha256) {
            this.groupId = groupId;
            this.msgId = msgId;
            this.senderId = senderId;
            this.name = name;
            this.size = size;
            this.mime = mime;
            this.sha256 = sha256;
        }
    }

    static final class ParsedFileRequest {
        final String groupId;
        final String msgId;

        ParsedFileRequest(String groupId, String msgId) {
            this.groupId = groupId;
            this.msgId = msgId;
        }
    }
}
