package com.triger.poc

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log

import computer.iroh.GossipNode
import computer.iroh.TopicEvent
import computer.iroh.TopicSubscription

import org.json.JSONObject

import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Управление групповыми чатами поверх Iroh gossip.
 * Не затрагивает личные DM (ChatManager).
 */
class GroupManager private constructor(context: Context) {

    companion object {
        private const val TAG = "GroupManager"
        const val TOPIC_PREFIX = "triger-group-"
        const val MSG_TYPE = "group_msg"
        const val FILE_OFFER_TYPE = "group_file_offer"
        const val FILE_REQUEST_TYPE = "file_request"
        const val MSG_VERSION = 1
        const val ANNOUNCE_PREFIX = "GROUP_ANNOUNCE:"
        const val GROUP_FILE_REQ_PREFIX = "GROUP_FILE_REQ:"
        const val GROUP_FILE_REQ_ERR_PREFIX = "GROUP_FILE_REQ_ERR:"

        const val FILE_ERROR_OFFLINE = 1
        const val FILE_ERROR_FAILED = 2
        private const val DOWNLOAD_TIMEOUT_MS = 60_000L

        private const val SUBSCRIBE_TIMEOUT_MS = 20_000L
        private const val SUBSCRIBE_ATTEMPTS = 3
        private const val SUBSCRIBE_RETRY_DELAY_MS = 2_000L
        private const val EVENT_TIMEOUT_MS = 30_000L

        @Volatile
        private var instance: GroupManager? = null

        @JvmStatic
        fun getInstance(context: Context): GroupManager {
            return instance ?: synchronized(this) {
                instance ?: GroupManager(context).also { instance = it }
            }
        }

        private fun safe(s: String?): String = s ?: ""

        private fun safeClose(sub: TopicSubscription?) {
            if (sub == null) return
            try {
                sub.close()
            } catch (_: Throwable) {
            }
        }

        private fun sleepQuietly(ms: Long) {
            try {
                Thread.sleep(ms)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        @JvmStatic
        fun buildMessageJson(groupId: String?, senderId: String?, text: String?, ts: Long): String {
            return try {
                val o = JSONObject()
                o.put("type", MSG_TYPE)
                o.put("v", MSG_VERSION)
                o.put("groupId", groupId)
                o.put("senderId", senderId)
                o.put("text", text)
                o.put("ts", ts)
                o.toString()
            } catch (_: Throwable) {
                // fallback to flat
                "GROUP_MSG:${safe(groupId)}:${safe(senderId)}:${safe(text)}"
            }
        }

        @JvmStatic
        fun buildFileOfferJson(
            groupId: String?,
            msgId: String?,
            senderId: String?,
            name: String?,
            size: Long,
            mime: String?,
            sha256: String?
        ): String {
            return try {
                val o = JSONObject()
                o.put("type", FILE_OFFER_TYPE)
                o.put("v", MSG_VERSION)
                o.put("groupId", safe(groupId))
                o.put("msgId", safe(msgId))
                o.put("senderId", safe(senderId))
                o.put("name", safe(name))
                o.put("size", maxOf(0L, size))
                o.put("mime", safe(mime))
                o.put("sha256", safe(sha256))
                o.toString()
            } catch (_: Throwable) {
                "{}"
            }
        }

        @JvmStatic
        fun parseFileOffer(payload: String?): ParsedFileOffer? {
            if (payload == null) return null
            val p = payload.trim()
            if (!p.startsWith("{")) return null
            return try {
                val o = JSONObject(p)
                if (FILE_OFFER_TYPE != o.optString("type", "")) return null
                val groupId = o.optString("groupId", "").trim()
                val msgId = o.optString("msgId", "").trim()
                val senderId = o.optString("senderId", "").trim()
                val name = o.optString("name", "").trim()
                val size = o.optLong("size", -1L)
                val mime = o.optString("mime", "")
                val sha256 = o.optString("sha256", "").trim()
                if (groupId.isEmpty() || msgId.isEmpty() || senderId.isEmpty() || name.isEmpty()) {
                    return null
                }
                if (size <= 0L || size > FileMessage.MAX_FILE_BYTES) return null
                if (sha256.isEmpty()) return null
                ParsedFileOffer(groupId, msgId, senderId, name, size, mime, sha256)
            } catch (_: Throwable) {
                null
            }
        }

        @JvmStatic
        fun buildFileRequestJson(msgId: String?, groupId: String?): String {
            return try {
                val o = JSONObject()
                o.put("type", FILE_REQUEST_TYPE)
                o.put("v", MSG_VERSION)
                o.put("msgId", safe(msgId))
                o.put("groupId", safe(groupId))
                o.toString()
            } catch (_: Throwable) {
                "{}"
            }
        }

        @JvmStatic
        fun parseFileRequest(payload: String?): ParsedFileRequest? {
            if (payload == null) return null
            val p = payload.trim()
            if (!p.startsWith("{")) return null
            return try {
                val o = JSONObject(p)
                if (FILE_REQUEST_TYPE != o.optString("type", "")) return null
                val msgId = o.optString("msgId", "").trim()
                val groupId = o.optString("groupId", "").trim()
                if (msgId.isEmpty() || groupId.isEmpty()) return null
                ParsedFileRequest(groupId, msgId)
            } catch (_: Throwable) {
                null
            }
        }

        @JvmStatic
        fun parseFileRequestError(payload: String?): ParsedFileRequest? {
            return parseFileRequest(payload)
        }

        @JvmStatic
        fun guessMime(file: File?): String {
            if (file == null) return "application/octet-stream"
            val name = file.name.lowercase(Locale.US)
            if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg"
            if (name.endsWith(".png")) return "image/png"
            if (name.endsWith(".gif")) return "image/gif"
            if (name.endsWith(".webp")) return "image/webp"
            if (name.endsWith(".pdf")) return "application/pdf"
            if (name.endsWith(".txt")) return "text/plain"
            if (name.endsWith(".mp4")) return "video/mp4"
            if (name.endsWith(".mp3")) return "audio/mpeg"
            return "application/octet-stream"
        }

        @JvmStatic
        fun parseGroupMessage(payload: String?): ParsedMessage? {
            if (payload == null) return null
            val p = payload.trim()
            if (!p.startsWith("{")) return null
            return try {
                val o = JSONObject(p)
                if (MSG_TYPE != o.optString("type")) return null
                val groupId = o.optString("groupId", "")
                val senderId = o.optString("senderId", "")
                val text = o.optString("text", "")
                var ts = o.optLong("ts", 0L)
                if (groupId.isEmpty() || senderId.isEmpty() || text.isEmpty()) return null
                if (ts <= 0L) ts = System.currentTimeMillis()
                ParsedMessage(groupId, senderId, text, ts)
            } catch (_: Throwable) {
                null
            }
        }

        @JvmStatic
        fun parseFlatGroupMessage(payload: String?): ParsedMessage? {
            if (payload == null) return null
            val p = payload.trim()
            if (!p.startsWith("GROUP_MSG:")) return null
            val rest = p.substring("GROUP_MSG:".length)
            // GROUP_MSG:{groupId}:{senderId}:{text} (text may contain :)
            val parts = rest.split(":", limit = 3)
            if (parts.size < 3) return null
            val groupId = parts[0].trim()
            val senderId = parts[1].trim()
            val text = parts[2]
            if (groupId.isEmpty() || senderId.isEmpty() || text.isEmpty()) return null
            return ParsedMessage(groupId, senderId, text, System.currentTimeMillis())
        }

        @JvmStatic
        fun buildGroupAnnounce(group: Group?): String {
            // GROUP_ANNOUNCE:{groupId}:{topicId}:{name}
            if (group == null) return ANNOUNCE_PREFIX
            return ANNOUNCE_PREFIX + safe(group.id) + ":" + safe(group.topicId) + ":" + safe(group.name)
        }

        /** Решает, что сохранить при обнаружении группы (новая/обновление имени). */
        @JvmStatic
        fun groupForDiscovery(
            existing: Group?,
            groupId: String?,
            name: String?,
            topicId: String?,
            now: Long
        ): Group? {
            if (groupId.isNullOrEmpty() || topicId.isNullOrEmpty()) {
                return null
            }
            val safeName = name ?: ""
            if (existing == null) {
                return Group(groupId, safeName, topicId, now)
            }
            // Группа уже есть — обновляем имя, если пришло непустое новое.
            if (safeName.isNotEmpty() && safeName != existing.name) {
                return Group(existing.id, safeName, existing.topicId, existing.createdAt)
            }
            return null
        }

        @JvmStatic
        fun parseGroupAnnounce(payload: String?): Group? {
            if (payload == null) return null
            val p = payload.trim()
            if (!p.startsWith(ANNOUNCE_PREFIX)) return null
            val rest = p.substring(ANNOUNCE_PREFIX.length)
            val parts = rest.split(":", limit = 3)
            if (parts.size < 2) return null
            val groupId = parts[0].trim()
            val topicId = parts[1].trim()
            val name = if (parts.size >= 3) parts[2] else ""
            if (groupId.isEmpty() || topicId.isEmpty()) return null
            return Group(groupId, name, topicId, 0L)
        }

        @JvmStatic
        fun computeDedupKey(groupId: String?, senderId: String?, ts: Long, text: String?): String {
            val base = safe(groupId) + "|" + safe(senderId) + "|" + ts + "|" + safe(text)
            return try {
                val digest = MessageDigest.getInstance("SHA-256")
                    .digest(base.toByteArray(StandardCharsets.UTF_8))
                val sb = StringBuilder(digest.size * 2)
                for (b in digest) {
                    sb.append(String.format("%02x", b))
                }
                sb.toString()
            } catch (_: Throwable) {
                Integer.toHexString(base.hashCode())
            }
        }
    }

    interface GroupMessageListener {
        fun onGroupMessage(groupId: String?, message: ChatDatabase.GroupMessage?)
    }

    interface GroupDiscoveryListener {
        fun onGroupDiscovered(group: Group?)
    }

    interface GroupFileListener {
        fun onFileOffer(groupId: String?, message: ChatDatabase.GroupMessage?)
        fun onFileProgress(groupId: String?, msgId: String?, bytesDone: Long, totalBytes: Long)
        fun onFileDownloaded(groupId: String?, msgId: String?, filePath: String?)
        fun onFileError(groupId: String?, msgId: String?, errorCode: Int)
    }

    private val appContext: Context = context.applicationContext
    private val db: ChatDatabase = ChatDatabase.getInstance(appContext)
    private val irohNode: IrohNode = IrohNode.getInstance()
    private val ioExec: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "group-io").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val subscriptions = ConcurrentHashMap<String, TopicSubscription>()
    private val loopsRunning = ConcurrentHashMap<String, AtomicBoolean>()
    private val downloadsInProgress: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var listener: GroupMessageListener? = null

    @Volatile
    private var discoveryListener: GroupDiscoveryListener? = null

    @Volatile
    private var fileListener: GroupFileListener? = null

    init {
        irohNode.setGroupFileTransferListener(object : IrohNode.GroupFileTransferListener {
            override fun onProgress(groupId: String?, msgId: String?, bytesDone: Long, totalBytes: Long) {
                notifyFileProgress(groupId, msgId, bytesDone, totalBytes)
            }

            override fun onFileReceived(
                groupId: String?,
                fromEndpointId: String?,
                filePath: String?,
                meta: FileTransferManager.FileHeader?
            ) {
                onGroupFileReceived(groupId, filePath, meta)
            }

            override fun onError(groupId: String?, msgId: String?, error: String?) {
                onGroupFileError(groupId, msgId, error)
            }
        })
    }

    fun setListener(listener: GroupMessageListener?) {
        this.listener = listener
    }

    fun setDiscoveryListener(discoveryListener: GroupDiscoveryListener?) {
        this.discoveryListener = discoveryListener
    }

    fun setFileListener(fileListener: GroupFileListener?) {
        this.fileListener = fileListener
    }

    /** Создаёт группу, сохраняет в БД, подписывается на топик и анонсирует в радар. */
    fun createGroup(name: String?): Group {
        val safeName = name?.trim() ?: ""
        val id = UUID.randomUUID().toString()
        val topicId = TOPIC_PREFIX + id
        val group = Group(id, safeName, topicId, System.currentTimeMillis())
        db.createGroup(group)
        subscribeGroup(group)
        announceGroupToRadar(group)
        return group
    }

    /** Подписка на известную группу (идемпотентно). */
    fun subscribeGroup(group: Group?) {
        if (group == null || group.topicId.isEmpty()) {
            return
        }
        if (subscriptions.containsKey(group.topicId)) {
            return
        }
        // маркер, чтобы не запустить параллельные подписки
        if (loopsRunning.putIfAbsent(group.topicId, AtomicBoolean(true)) != null) {
            return
        }
        val topicId = group.topicId
        val groupId = group.id
        ioExec.execute { subscribeWithRetry(groupId, topicId) }
    }

    /** Подписывается на все группы из БД (вызывать после старта IrohNode). */
    fun subscribeAllKnownGroups() {
        val groups: List<Group> = try {
            db.listGroups()
        } catch (t: Throwable) {
            Log.w(TAG, "subscribeAllKnownGroups: db error", t)
            return
        }
        for (g in groups) {
            subscribeGroup(g)
        }
    }

    /** Отправляет сообщение в группу. Возвращает локальный rowId или -1. */
    fun sendGroupMessage(groupId: String?, text: String?): Long {
        val payload = text?.trim() ?: ""
        if (payload.isEmpty() || groupId.isNullOrEmpty()) {
            return -1L
        }
        val group = db.getGroupById(groupId)
        if (group == null) {
            Log.w(TAG, "sendGroupMessage: unknown group $groupId")
            return -1L
        }
        val senderId = selfEndpointId()
        val ts = System.currentTimeMillis()
        val dedup = computeDedupKey(groupId, senderId, ts, payload)
        val rowId = db.saveGroupMessage(
            groupId, senderId, payload, ts,
            ChatDatabase.STATUS_DELIVERED, dedup
        )
        // Отправляем даже если локально не сохранилось по редкой причине? нет — rowId -1 значит дубль/ошибка.
        if (rowId < 0) {
            return -1L
        }
        val json = buildMessageJson(groupId, senderId, payload, ts)
        val topicId = group.topicId
        ioExec.execute { broadcast(topicId, json) }
        return rowId
    }

    /**
     * Публикует предложение файла в группе. Сам файл не отправляется:
     * получатели скачивают его напрямую у отправителя по запросу.
     */
    fun sendFileOffer(groupId: String?, file: File?): Long {
        if (groupId.isNullOrEmpty() || file == null || !file.isFile) {
            return -1L
        }
        val group = db.getGroupById(groupId)
        if (group == null) {
            Log.w(TAG, "sendFileOffer: unknown group $groupId")
            return -1L
        }
        val state = FileTransferManager.prepareOutgoing(file, groupId)
        if (state.status == FileTransferManager.Status.FAILED) {
            return -1L
        }
        val senderId = selfEndpointId()
        val ts = System.currentTimeMillis()
        val name = if (state.name.isEmpty()) file.name else state.name
        val mime = guessMime(file)
        val dedup = "gfile:" + state.msgId
        val rowId = db.saveGroupFileMessage(
            groupId, senderId, name, ts,
            ChatDatabase.STATUS_DELIVERED, dedup, file.absolutePath,
            state.size, mime, state.msgId
        )
        if (rowId < 0) {
            return -1L
        }
        val json = buildFileOfferJson(
            groupId, state.msgId, senderId,
            name, state.size, mime, state.sha256
        )
        val topicId = group.topicId
        ioExec.execute { broadcast(topicId, json) }
        return rowId
    }

    /** Запрашивает файл у отправителя и принимает его через group-listener. */
    fun downloadFile(groupId: String?, msgId: String?, senderId: String?) {
        if (groupId.isNullOrEmpty() || msgId.isNullOrEmpty() || senderId.isNullOrEmpty()) {
            return
        }
        val msg = db.getGroupMessageByFileMsgId(groupId, msgId)
        if (msg == null) {
            notifyFileError(groupId, msgId, FILE_ERROR_FAILED)
            return
        }
        if (msg.filePath.isNotEmpty() && File(msg.filePath).isFile) {
            notifyFileDownloaded(groupId, msgId, msg.filePath)
            return
        }
        val gid = groupId
        val mid = msgId
        val sid = senderId.trim()
        if (!downloadsInProgress.add(mid)) {
            return
        }
        notifyFileProgress(gid, mid, 0L, msg.fileSize)
        irohNode.connectToPeer(sid, object : IrohNode.ConnectCallback {
            override fun onSuccess(endpointId: String?) {
                ioExec.execute { sendFileRequest(gid, mid, sid) }
            }

            override fun onError(endpointId: String?, message: String?) {
                downloadsInProgress.remove(mid)
                notifyFileError(gid, mid, FILE_ERROR_OFFLINE)
            }
        })
    }

    private fun sendFileRequest(groupId: String, msgId: String, senderId: String) {
        val json = buildFileRequestJson(msgId, groupId)
        irohNode.sendMessage(senderId, GROUP_FILE_REQ_PREFIX + json, object : IrohNode.SendCallback {
            override fun onSent(endpointId: String?) {
                mainHandler.postDelayed({
                    if (downloadsInProgress.remove(msgId)) {
                        notifyFileError(groupId, msgId, FILE_ERROR_FAILED)
                    }
                }, DOWNLOAD_TIMEOUT_MS)
            }

            override fun onError(endpointId: String?, message: String?) {
                downloadsInProgress.remove(msgId)
                notifyFileError(groupId, msgId, FILE_ERROR_OFFLINE)
            }
        })
    }

    /** Вызывается из IrohMessageRouter при получении GROUP_FILE_REQ. */
    fun handleFileRequest(from: String?, payload: String?) {
        val req = parseFileRequest(payload) ?: return
        val msg = db.getGroupMessageByFileMsgId(req.groupId, req.msgId)
        if (msg == null || !msg.isFile()) {
            sendFileRequestError(from, req.groupId, req.msgId, "unknown")
            return
        }
        val self = selfEndpointId()
        val owner = ChatDatabase.SENDER_SELF == msg.senderId ||
            (self.isNotEmpty() && self == msg.senderId)
        if (!owner) {
            sendFileRequestError(from, req.groupId, req.msgId, "not owner")
            return
        }
        val file = if (msg.filePath.isEmpty()) null else File(msg.filePath)
        if (file == null || !file.isFile) {
            sendFileRequestError(from, req.groupId, req.msgId, "missing")
            return
        }
        irohNode.sendFileToPeer(from ?: "", file, req.msgId, req.groupId, null)
    }

    /** Вызывается из IrohMessageRouter при ошибке запроса файла. */
    fun handleFileRequestError(from: String?, payload: String?) {
        val req = parseFileRequestError(payload) ?: return
        downloadsInProgress.remove(req.msgId)
        notifyFileError(req.groupId, req.msgId, FILE_ERROR_FAILED)
    }

    private fun sendFileRequestError(to: String?, groupId: String, msgId: String, reason: String?) {
        try {
            val o = JSONObject()
            o.put("type", FILE_REQUEST_TYPE)
            o.put("v", MSG_VERSION)
            o.put("msgId", msgId)
            o.put("groupId", groupId)
            o.put("error", reason ?: "failed")
            irohNode.sendMessage(to ?: "", GROUP_FILE_REQ_ERR_PREFIX + o)
        } catch (t: Throwable) {
            Log.w(TAG, "sendFileRequestError failed", t)
        }
    }

    private fun onGroupFileReceived(
        groupId: String?,
        filePath: String?,
        header: FileTransferManager.FileHeader?
    ) {
        if (header == null || groupId.isNullOrEmpty()) {
            return
        }
        db.updateGroupFileLocalPath(groupId, header.msgId, filePath)
        downloadsInProgress.remove(header.msgId)
        notifyFileDownloaded(groupId, header.msgId, filePath)
    }

    private fun onGroupFileError(groupId: String?, msgId: String?, error: String?) {
        downloadsInProgress.remove(msgId ?: "")
        notifyFileError(groupId, msgId, FILE_ERROR_FAILED)
    }

    private fun notifyFileProgress(
        groupId: String?,
        msgId: String?,
        bytesDone: Long,
        totalBytes: Long
    ) {
        val l = fileListener
        if (l != null) {
            mainHandler.post { l.onFileProgress(groupId, msgId, bytesDone, totalBytes) }
        }
    }

    private fun notifyFileDownloaded(groupId: String?, msgId: String?, filePath: String?) {
        val l = fileListener
        if (l != null) {
            mainHandler.post { l.onFileDownloaded(groupId, msgId, filePath) }
        }
    }

    private fun notifyFileError(groupId: String?, msgId: String?, errorCode: Int) {
        val l = fileListener
        if (l != null) {
            mainHandler.post { l.onFileError(groupId, msgId, errorCode) }
        }
    }

    fun shutdown() {
        for (e in loopsRunning.entries) {
            e.value.set(false)
        }
        for (e in subscriptions.entries) {
            safeClose(e.value)
        }
        subscriptions.clear()
        loopsRunning.clear()
        ioExec.shutdownNow()
    }

    /** Отписка от одной группы (без остановки всего менеджера). */
    fun shutdown(groupId: String?) {
        if (groupId.isNullOrEmpty()) return
        var g: Group? = null
        try {
            g = db.getGroupById(groupId)
        } catch (_: Throwable) {
        }
        val topicId = g?.topicId ?: (TOPIC_PREFIX + groupId)
        loopsRunning.remove(topicId)?.set(false)
        subscriptions.remove(topicId)?.let { safeClose(it) }
    }

    /** Обработка GROUP_ANNOUNCE из глобального радара (вызывается из IrohNode). */
    fun handleGroupAnnounce(payload: String?) {
        val discovered = parseGroupAnnounce(payload) ?: return
        handleGroupDiscovered(discovered.id, discovered.topicId, discovered.name)
    }

    /** Обработка разобранного анонса группы (без автоподписки). */
    fun handleGroupDiscovered(groupId: String?, topicId: String?, name: String?) {
        if (groupId.isNullOrEmpty() || topicId.isNullOrEmpty()) {
            return
        }
        db.upsertGroupFromDiscovery(groupId, name, topicId)
        val stored = db.getGroupById(groupId)
        val result = stored ?: Group(groupId, name, topicId, 0L)
        val l = discoveryListener
        if (l != null) {
            mainHandler.post { l.onGroupDiscovered(result) }
        }
    }

    /** Upsert группы, найденной через DHT/радар (без автоподписки). */
    fun upsertGroupFromDiscovery(groupId: String?, name: String?, topicId: String?) {
        db.upsertGroupFromDiscovery(groupId, name, topicId)
    }

    // ==================== internal ====================

    private fun subscribeWithRetry(groupId: String, topicId: String) {
        val running = loopsRunning[topicId] ?: return
        for (attempt in 1..SUBSCRIBE_ATTEMPTS) {
            if (!running.get()) break
            try {
                val gn: GossipNode? = irohNode.getGossipNode()
                if (gn == null || !irohNode.isNodeStarted) {
                    throw IllegalStateException("Iroh node/gossip not ready")
                }
                val topicBytes = topicId.toByteArray(StandardCharsets.UTF_8)
                val sub = IrohIo.subscribeWithDiscovery(
                    gn, topicBytes, emptyList(),
                    IrohIo.defaultTopicDiscoveryOptions(), SUBSCRIBE_TIMEOUT_MS
                )
                if (!running.get()) {
                    safeClose(sub)
                    return
                }
                val prev = subscriptions.put(topicId, sub)
                if (prev != null && prev !== sub) {
                    safeClose(prev)
                }
                Log.i(TAG, "Subscribed group $groupId topic=$topicId")
                runEventLoop(groupId, topicId, sub, running)
                return // event loop exited (shutdown/restart) — не ретраим бесконечно
            } catch (t: Throwable) {
                Log.w(
                    TAG,
                    "Group subscribe attempt $attempt/$SUBSCRIBE_ATTEMPTS" +
                        " failed for $topicId: $t"
                )
                if (attempt < SUBSCRIBE_ATTEMPTS) {
                    sleepQuietly(SUBSCRIBE_RETRY_DELAY_MS)
                } else {
                    Log.e(TAG, "Giving up subscribing group $groupId", t)
                    loopsRunning.remove(topicId, running)
                }
            }
        }
    }

    private fun runEventLoop(
        groupId: String,
        topicId: String,
        sub: TopicSubscription,
        running: AtomicBoolean
    ) {
        while (running.get() && irohNode.isNodeStarted) {
            try {
                val ev = IrohIo.nextTopicEvent(sub, EVENT_TIMEOUT_MS) ?: continue
                if (ev is TopicEvent.Received) {
                    val bytes = ev.message.content
                    if (bytes.isEmpty()) {
                        continue
                    }
                    val payload = String(bytes, StandardCharsets.UTF_8)
                    handleIncomingPayload(groupId, topicId, payload)
                }
            } catch (t: Throwable) {
                if (!running.get() || Thread.currentThread().isInterrupted) {
                    break
                }
                Log.w(TAG, "Group event loop error ($groupId): $t")
                sleepQuietly(500L)
            }
        }
        if (subscriptions.remove(topicId, sub)) {
            safeClose(sub)
        }
    }

    private fun handleIncomingPayload(expectedGroupId: String, topicId: String, payload: String) {
        var parsed = parseGroupMessage(payload)
        if (parsed == null) {
            // Новый тип: предложение файла (метаданные, без автозагрузки).
            if (tryHandleFileOffer(expectedGroupId, payload)) {
                return
            }
            // поддержка плоского формата: GROUP_MSG:{groupId}:{senderId}:{text}
            parsed = parseFlatGroupMessage(payload)
        }
        val msg = parsed ?: return
        if (expectedGroupId != msg.groupId) {
            Log.w(TAG, "GroupId mismatch: expected=$expectedGroupId got=${msg.groupId}")
            return
        }
        val self = selfEndpointId()
        if (self.isNotEmpty() && self == msg.senderId) {
            return // своё сообщение
        }
        val dedup = computeDedupKey(msg.groupId, msg.senderId, msg.timestamp, msg.text)
        val rowId = db.saveGroupMessage(
            msg.groupId, msg.senderId, msg.text,
            msg.timestamp, ChatDatabase.STATUS_DELIVERED, dedup
        )
        if (rowId < 0) {
            return // дубликат или ошибка
        }
        val stored = ChatDatabase.GroupMessage(
            rowId, msg.groupId, msg.senderId, msg.text, msg.timestamp,
            ChatDatabase.STATUS_DELIVERED
        )
        val gid = msg.groupId
        val l = listener
        if (l != null) {
            mainHandler.post { l.onGroupMessage(gid, stored) }
        }
        if (!GroupChatActivity.isActiveFor(gid)) {
            UnreadCounter.getInstance(appContext).increment(GroupChatActivity.groupKey(gid))
            var groupName = gid
            try {
                val g = db.getGroupById(gid)
                if (g != null && g.name.trim().isNotEmpty()) {
                    groupName = g.name.trim()
                }
            } catch (_: Throwable) {
            }
            NotificationHelper.showGroupMessageNotification(appContext, gid, groupName, msg.text)
        }
    }

    /** true — payload распознан как file offer (даже если отклонён/дубликат). */
    private fun tryHandleFileOffer(expectedGroupId: String, payload: String): Boolean {
        val offer = parseFileOffer(payload) ?: return false
        if (expectedGroupId != offer.groupId) {
            Log.w(
                TAG,
                "File offer group mismatch: expected=$expectedGroupId got=${offer.groupId}"
            )
            return true
        }
        val self = selfEndpointId()
        if (self.isNotEmpty() && self == offer.senderId) {
            return true // своё предложение
        }
        val dedup = "gfile:" + offer.msgId
        val rowId = db.saveGroupFileMessage(
            offer.groupId, offer.senderId, offer.name,
            System.currentTimeMillis(), ChatDatabase.STATUS_DELIVERED, dedup,
            "", offer.size, offer.mime, offer.msgId
        )
        if (rowId < 0) {
            return true // дубликат
        }
        val stored = db.getGroupMessageByFileMsgId(offer.groupId, offer.msgId) ?: return true
        val gid = offer.groupId
        val l = listener
        if (l != null) {
            mainHandler.post { l.onGroupMessage(gid, stored) }
        }
        val fl = fileListener
        if (fl != null) {
            mainHandler.post { fl.onFileOffer(gid, stored) }
        }
        if (!GroupChatActivity.isActiveFor(gid)) {
            UnreadCounter.getInstance(appContext).increment(GroupChatActivity.groupKey(gid))
            var groupName = gid
            try {
                val g = db.getGroupById(gid)
                if (g != null && g.name.trim().isNotEmpty()) {
                    groupName = g.name.trim()
                }
            } catch (_: Throwable) {
            }
            NotificationHelper.showGroupMessageNotification(appContext, gid, groupName, offer.name)
        }
        return true
    }

    private fun broadcast(topicId: String, json: String) {
        val sub = subscriptions[topicId]
        if (sub == null) {
            Log.w(TAG, "broadcast: no subscription for $topicId")
            return
        }
        try {
            IrohIo.broadcastTopicMessage(sub, json.toByteArray(StandardCharsets.UTF_8))
        } catch (t: Throwable) {
            Log.w(TAG, "broadcast failed for $topicId", t)
        }
    }

    private fun announceGroupToRadar(group: Group?) {
        val g = group ?: return
        ioExec.execute {
            try {
                val payload = buildGroupAnnounce(g)
                irohNode.broadcastOnGlobalTopic(payload)
            } catch (t: Throwable) {
                Log.w(TAG, "announceGroupToRadar failed", t)
            }
        }
    }

    private fun selfEndpointId(): String {
        return try {
            val id = irohNode.endpointId
            id?.trim() ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    class ParsedMessage(
        @JvmField val groupId: String,
        @JvmField val senderId: String,
        @JvmField val text: String,
        @JvmField val timestamp: Long
    )

    class ParsedFileOffer(
        @JvmField val groupId: String,
        @JvmField val msgId: String,
        @JvmField val senderId: String,
        @JvmField val name: String,
        @JvmField val size: Long,
        @JvmField val mime: String,
        @JvmField val sha256: String
    )

    class ParsedFileRequest(
        @JvmField val groupId: String,
        @JvmField val msgId: String
    )
}
