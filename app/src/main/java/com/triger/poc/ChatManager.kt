package com.triger.poc

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.Base64
import android.util.Log
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/**
 * Логика сообщений чата: отправка, приём, статусы доставки/прочтения,
 * read-receipt и индикатор набора текста.
 */
class ChatManager(context: Context?, peerId: String?) {
    /** События для Activity: сообщения, статусы, прочтение, набор и голос. */
    interface OnMessageListener {
        fun onIncomingMessage(fromPeerId: String, text: String, replyPreview: String?)

        fun onMessageStatusChanged(messageId: Long, status: Int)

        fun onReadReceipt(fromPeerId: String, upToTimestamp: Long)

        fun onTypingChanged(fromPeerId: String, typing: Boolean)

        fun onVoiceRecordingChanged(recording: Boolean)

        fun onVoiceSendResult(
            messageId: Long,
            audioPath: String?,
            replyToId: Long,
            replyPreview: String?,
            result: Int
        )

        fun onAudioPlaybackChanged(messageId: Long, playing: Boolean)
    }

    private val context: Context? = context?.applicationContext
    private val database: ChatDatabase? = this.context?.let { ChatDatabase.getInstance(it) }
    private val irohNode: IrohNode = IrohNode.getInstance()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var peerId: String = peerId?.trim().orEmpty()

    @Volatile
    private var listener: OnMessageListener? = null

    private var lastReadReceiptAt: Long = 0L
    private var typingReported: Boolean = false
    private var lastTypingSentAt: Long = 0L
    private var voiceRecorder: MediaRecorder? = null
    private var voiceRecordingPath: String? = null
    private var voiceRecordingStartedAt: Long = 0L
    private var pendingReplyToId: Long = 0L
    private var pendingReplyPreview: String = ""
    private var audioPlayer: MediaPlayer? = null
    private var playingMessageId: Long = -1L
    private val sendErrors = ConcurrentHashMap<Long, String>()

    fun setListener(listener: OnMessageListener?) {
        this.listener = listener
    }

    fun getPeerId(): String = peerId

    fun attach() {
        irohNode.setOnChatMessageListener { from, text, replyToId, replyPreview, msgId, timestamp ->
            onIncomingMessage(from, text, replyToId, replyPreview, msgId, timestamp)
        }
        irohNode.setOnReadReceiptListener { from, upTo ->
            mainHandler.post {
                listener?.onReadReceipt(from, upTo)
            }
        }
        irohNode.setOnTypingListener(object : IrohNode.OnTypingListener {
            override fun onTypingStart(fromEndpointId: String?) {
                dispatchTyping(fromEndpointId, true)
            }

            override fun onTypingStop(fromEndpointId: String?) {
                dispatchTyping(fromEndpointId, false)
            }
        })
        irohNode.setFileTransferListener(object : IrohNode.FileTransferListener {
            override fun onProgress(msgId: String?, bytesDone: Long, totalBytes: Long) {
                // progress can be surfaced via DB status updates by sender; receiver updates on completion
            }

            override fun onFileReceived(
                fromEndpointId: String?,
                filePath: String?,
                meta: FileTransferManager.FileHeader?
            ) {
                onIncomingFile(fromEndpointId, filePath, meta)
            }

            override fun onError(msgId: String?, error: String?) {
                Log.w(TAG, "file transfer error: $msgId $error")
                val db = database
                if (db != null && !msgId.isNullOrEmpty()) {
                    val m = db.getFileMessageByMsgId(msgId)
                    if (m != null) {
                        updateMessageStatus(m.id, ChatDatabase.STATUS_FAILED)
                    }
                }
            }
        })
    }

    fun detach() {
        cancelVoiceRecording()
        stopAudioPlayback()
        irohNode.setOnChatMessageListener(null)
        irohNode.setOnReadReceiptListener(null)
        irohNode.setOnTypingListener(null)
        irohNode.setFileTransferListener(null)
        listener = null
        mainHandler.removeCallbacksAndMessages(null)
        sendErrors.clear()
    }

    fun sendTextMessage(text: String?, replyToId: String?, replyPreview: String?): Long {
        return sendTextMessage(text, parseLong(replyToId), replyPreview)
    }

    fun sendTextMessage(text: String?, replyToId: Long, replyPreview: String?): Long {
        val peer = currentPeer()
        val payload = text?.trim().orEmpty()
        val db = database
        if (db == null || peer.isEmpty() || payload.isEmpty()) {
            return -1L
        }
        val messageId = db.saveMessage(
            peer,
            ChatDatabase.SENDER_SELF,
            payload,
            ChatDatabase.STATUS_SENDING,
            replyToId,
            replyPreview
        )
        irohNode.sendMessage(peer, payload, replyToId, replyPreview, statusCallback(messageId))
        return messageId
    }

    fun sendVoiceMessage(audioPath: String?, replyToId: String?, replyPreview: String?): Long {
        return sendVoiceMessage(audioPath, parseLong(replyToId), replyPreview)
    }

    fun sendVoiceMessage(audioPath: String?, replyToId: Long, replyPreview: String?): Long {
        val peer = currentPeer()
        val db = database
        if (db == null || peer.isEmpty() || audioPath.isNullOrEmpty()) {
            return -1L
        }
        val audio = try {
            Files.readAllBytes(File(audioPath).toPath())
        } catch (t: Throwable) {
            Log.w(TAG, "failed to read voice recording", t)
            return -1L
        }
        if (audio.isEmpty()) {
            return -1L
        }
        val messageId = db.saveAudioMessage(
            peer,
            ChatDatabase.SENDER_SELF,
            audioPath,
            ChatDatabase.STATUS_SENDING,
            replyToId,
            replyPreview
        )
        val base64 = Base64.encodeToString(audio, Base64.NO_WRAP)
        irohNode.sendAudioMessage(peer, base64, replyToId, replyPreview, statusCallback(messageId))
        return messageId
    }

    fun sendFile(peerId: String?, file: File?): Long {
        val peer = peerId?.trim().orEmpty()
        val db = database
        if (db == null || peer.isEmpty() || file == null || !file.exists()) {
            return -1L
        }
        val state = FileTransferManager.prepareOutgoing(file, peer)
        if (state.status == FileTransferManager.Status.FAILED) {
            val failedId = db.saveFileMessage(
                peer,
                ChatDatabase.SENDER_SELF,
                state.name,
                ChatDatabase.STATUS_FAILED,
                0,
                "",
                file.absolutePath,
                file.length(),
                guessMime(file),
                state.msgId
            )
            updateMessageStatus(failedId, ChatDatabase.STATUS_FAILED)
            return failedId
        }
        val messageId = db.saveFileMessage(
            peer,
            ChatDatabase.SENDER_SELF,
            state.name,
            ChatDatabase.STATUS_SENDING,
            0,
            "",
            file.absolutePath,
            state.size,
            guessMime(file),
            state.msgId
        )
        irohNode.sendFileToPeer(peer, file, state.msgId, object : IrohNode.FileTransferListener {
            override fun onProgress(msgId: String?, bytesDone: Long, totalBytes: Long) {
                if (totalBytes > 0 && bytesDone >= totalBytes) {
                    updateMessageStatus(messageId, ChatDatabase.STATUS_DELIVERED)
                } else {
                    updateMessageStatus(messageId, ChatDatabase.STATUS_SENDING)
                }
            }

            override fun onFileReceived(
                fromEndpointId: String?,
                filePath: String?,
                meta: FileTransferManager.FileHeader?
            ) {
                // not used on sender side
            }

            override fun onError(msgId: String?, error: String?) {
                sendErrors[messageId] = error.orEmpty()
                updateMessageStatus(messageId, ChatDatabase.STATUS_FAILED)
            }
        })
        return messageId
    }

    fun isRecording(): Boolean = voiceRecorder != null

    fun startVoiceRecording(replyToId: Long, replyPreview: String?): Boolean {
        val ctx = context ?: return false
        if (voiceRecorder != null) {
            return false
        }
        val dir = File(ctx.getExternalFilesDir(null), "voice")
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "failed to create voice directory")
            return false
        }
        val file = File(dir, "voice_${System.currentTimeMillis()}.aac")
        val recorder = MediaRecorder()
        try {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioSamplingRate(44100)
            recorder.setAudioEncodingBitRate(24000)
            recorder.setAudioChannels(1)
            recorder.setOutputFile(file.absolutePath)
            recorder.setMaxDuration(MAX_VOICE_DURATION_MS.toInt())
            recorder.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                    mainHandler.post { stopVoiceRecordingAndSend() }
                }
            }
            recorder.prepare()
            recorder.start()
        } catch (t: Throwable) {
            Log.w(TAG, "failed to start voice recording", t)
            releaseRecorder(recorder)
            deleteQuietly(file)
            return false
        }
        voiceRecorder = recorder
        voiceRecordingPath = file.absolutePath
        voiceRecordingStartedAt = SystemClock.elapsedRealtime()
        pendingReplyToId = replyToId
        pendingReplyPreview = replyPreview.orEmpty()
        dispatchVoiceRecordingChanged(true)
        return true
    }

    fun stopVoiceRecordingAndSend() {
        val recorder = voiceRecorder
        voiceRecorder = null
        val path = voiceRecordingPath
        voiceRecordingPath = null
        if (recorder == null) {
            return
        }
        dispatchVoiceRecordingChanged(false)
        val duration = SystemClock.elapsedRealtime() - voiceRecordingStartedAt
        try {
            recorder.stop()
        } catch (t: Throwable) {
            Log.w(TAG, "voice recorder stop failed", t)
        }
        releaseRecorder(recorder)
        val replyToId = pendingReplyToId
        val replyPreview = pendingReplyPreview
        pendingReplyToId = 0L
        pendingReplyPreview = ""
        if (duration < MIN_VOICE_DURATION_MS || path.isNullOrEmpty()) {
            deleteQuietly(path?.let { File(it) })
            dispatchVoiceSendResult(-1L, path, replyToId, replyPreview, VOICE_RESULT_TOO_SHORT)
            return
        }
        val messageId = sendVoiceMessage(path, replyToId, replyPreview)
        dispatchVoiceSendResult(
            messageId,
            path,
            replyToId,
            replyPreview,
            if (messageId >= 0L) VOICE_RESULT_OK else VOICE_RESULT_FAILED
        )
    }

    fun cancelVoiceRecording() {
        val recorder = voiceRecorder
        voiceRecorder = null
        val path = voiceRecordingPath
        voiceRecordingPath = null
        if (recorder == null) {
            return
        }
        try {
            recorder.stop()
        } catch (ignored: Throwable) {
            Log.e("ChatManager", "Ignored exception in ChatManager", ignored)
        }
        releaseRecorder(recorder)
        deleteQuietly(path?.let { File(it) })
        dispatchVoiceRecordingChanged(false)
    }

    fun toggleVoicePlayback(messageId: Long, audioPath: String?) {
        val wasPlayingSame = audioPlayer != null && playingMessageId == messageId
        stopAudioPlayback()
        if (wasPlayingSame || audioPath.isNullOrEmpty() || !File(audioPath).exists()) {
            return
        }
        try {
            val player = MediaPlayer()
            player.setDataSource(audioPath)
            player.setOnCompletionListener { stopAudioPlayback() }
            player.setOnPreparedListener { mp ->
                try {
                    mp.start()
                } catch (t: Throwable) {
                    Log.w(TAG, "voice playback failed", t)
                    stopAudioPlayback()
                }
            }
            player.setOnErrorListener { _, _, _ ->
                stopAudioPlayback()
                true
            }
            player.prepareAsync()
            audioPlayer = player
            playingMessageId = messageId
            dispatchAudioPlaybackChanged(messageId, true)
        } catch (t: Throwable) {
            Log.w(TAG, "voice playback failed", t)
            stopAudioPlayback()
        }
    }

    fun stopAudioPlayback() {
        val messageId = playingMessageId
        playingMessageId = -1L
        val player = audioPlayer
        audioPlayer = null
        if (player != null) {
            try {
                player.stop()
            } catch (ignored: Throwable) {
                Log.e("ChatManager", "Ignored exception in ChatManager", ignored)
            }
            try {
                player.release()
            } catch (ignored: Throwable) {
                Log.e("ChatManager", "Ignored exception in ChatManager", ignored)
            }
        }
        if (messageId >= 0L) {
            dispatchAudioPlaybackChanged(-1L, false)
        }
    }

    private fun releaseRecorder(recorder: MediaRecorder?) {
        if (recorder == null) return
        try {
            recorder.release()
        } catch (ignored: Throwable) {
            Log.e("ChatManager", "Ignored exception in ChatManager", ignored)
        }
    }

    private fun deleteQuietly(file: File?) {
        if (file == null) return
        try {
            Files.deleteIfExists(file.toPath())
        } catch (ignored: Throwable) {
            Log.e("ChatManager", "Ignored exception in ChatManager", ignored)
        }
    }

    fun onIncomingMessage(
        fromPeerId: String?,
        text: String?,
        replyToId: String?,
        replyPreview: String?,
        msgId: String?,
        timestamp: Long
    ) {
        onIncomingMessage(fromPeerId, text, parseLong(replyToId), replyPreview, msgId, timestamp)
    }

    fun onIncomingMessage(
        fromPeerId: String?,
        text: String?,
        replyToId: Long,
        replyPreview: String?,
        msgId: String?,
        timestamp: Long
    ) {
        val db = database ?: return
        if (text.isNullOrBlank()) return
        if (isTechnicalChatText(text)) return
        var peer = fromPeerId?.trim().orEmpty()
        if (peer.isEmpty()) {
            peer = currentPeer()
        }
        if (peer.isEmpty()) return
        val viewingPeer = ChatActivity.isActiveFor(peer) || (currentPeer().isEmpty() && ChatActivity.isActive())
        if (currentPeer().isEmpty()) {
            peerId = peer
        }
        val receivedAt = if (timestamp > 0L) timestamp else System.currentTimeMillis()
        db.saveIncomingMessage(peer, peer, text, replyToId, replyPreview, receivedAt)
        if (viewingPeer) {
            markChatRead()
        } else {
            val ctx = context
            if (ctx != null) {
                try {
                    UnreadCounter.getInstance(ctx).increment(peer)
                } catch (ignored: Throwable) {
                    Log.e("ChatManager", "Ignored exception in ChatManager", ignored)
                }
                NotificationHelper.showMessageNotification(
                    ctx,
                    peer,
                    irohNode.getPeerDisplayName(peer),
                    text
                )
            }
        }
        val sender = peer
        mainHandler.post {
            listener?.onIncomingMessage(sender, text, replyPreview)
        }
    }

    fun markChatRead() {
        val peer = currentPeer()
        val db = database ?: return
        if (peer.isEmpty()) return
        val unreadAt = db.getLastUnreadIncomingTimestamp(peer)
        db.markMessagesRead(peer)
        if (unreadAt > 0L && unreadAt > lastReadReceiptAt) {
            lastReadReceiptAt = unreadAt
            irohNode.sendReadReceipt(peer, unreadAt)
        }
        val ctx = context
        if (ctx != null) {
            try {
                UnreadCounter.getInstance(ctx).clear(peer)
            } catch (ignored: Throwable) {
                Log.e("ChatManager", "Ignored exception in ChatManager", ignored)
            }
            NotificationHelper.cancelMessageNotification(ctx, peer)
        }
    }

    fun notifyTypingStarted() {
        val peer = currentPeer()
        if (peer.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        if (typingReported && now - lastTypingSentAt < TYPING_SEND_INTERVAL_MS) {
            return
        }
        typingReported = true
        lastTypingSentAt = now
        irohNode.sendTypingStart(peer)
    }

    fun stopTyping() {
        if (!typingReported) return
        typingReported = false
        val peer = currentPeer()
        if (peer.isNotEmpty()) {
            irohNode.sendTypingStop(peer)
        }
    }

    private fun statusCallback(messageId: Long): IrohNode.SendCallback {
        return object : IrohNode.SendCallback {
            override fun onSent(endpointId: String?) {
                sendErrors.remove(messageId)
                updateMessageStatus(messageId, ChatDatabase.STATUS_DELIVERED)
            }

            override fun onError(endpointId: String?, error: String?) {
                sendErrors[messageId] = error?.trim().orEmpty()
                updateMessageStatus(messageId, ChatDatabase.STATUS_FAILED)
            }
        }
    }

    fun getSendError(messageId: Long): String {
        return sendErrors[messageId].orEmpty()
    }

    fun retryTextMessage(
        messageId: Long,
        text: String?,
        replyToId: Long,
        replyPreview: String?
    ): Boolean {
        val peer = currentPeer()
        val payload = text?.trim().orEmpty()
        val db = database
        if (db == null || peer.isEmpty() || payload.isEmpty() || messageId < 0) {
            return false
        }
        sendErrors.remove(messageId)
        updateMessageStatus(messageId, ChatDatabase.STATUS_SENDING)
        irohNode.sendMessage(peer, payload, replyToId, replyPreview, statusCallback(messageId))
        return true
    }

    fun retryVoiceMessage(
        messageId: Long,
        audioPath: String?,
        replyToId: Long,
        replyPreview: String?
    ): Boolean {
        val peer = currentPeer()
        val db = database
        if (db == null || peer.isEmpty() || audioPath.isNullOrEmpty() || messageId < 0) {
            return false
        }
        val audio = try {
            Files.readAllBytes(File(audioPath).toPath())
        } catch (t: Throwable) {
            Log.w(TAG, "failed to read voice recording", t)
            return false
        }
        if (audio.isEmpty()) {
            return false
        }
        sendErrors.remove(messageId)
        updateMessageStatus(messageId, ChatDatabase.STATUS_SENDING)
        val base64 = Base64.encodeToString(audio, Base64.NO_WRAP)
        irohNode.sendAudioMessage(peer, base64, replyToId, replyPreview, statusCallback(messageId))
        return true
    }

    private fun updateMessageStatus(messageId: Long, status: Int) {
        database?.updateMessageStatus(messageId, status)
        mainHandler.post {
            listener?.onMessageStatusChanged(messageId, status)
        }
    }

    private fun dispatchTyping(fromPeerId: String?, typing: Boolean) {
        val sender = fromPeerId.orEmpty()
        mainHandler.post {
            listener?.onTypingChanged(sender, typing)
        }
    }

    private fun dispatchVoiceRecordingChanged(recording: Boolean) {
        mainHandler.post {
            listener?.onVoiceRecordingChanged(recording)
        }
    }

    private fun dispatchVoiceSendResult(
        messageId: Long,
        audioPath: String?,
        replyToId: Long,
        replyPreview: String?,
        result: Int
    ) {
        mainHandler.post {
            listener?.onVoiceSendResult(messageId, audioPath, replyToId, replyPreview, result)
        }
    }

    private fun dispatchAudioPlaybackChanged(messageId: Long, playing: Boolean) {
        mainHandler.post {
            listener?.onAudioPlaybackChanged(messageId, playing)
        }
    }

    private fun onIncomingFile(
        fromPeerId: String?,
        filePath: String?,
        meta: FileTransferManager.FileHeader?
    ) {
        val db = database ?: return
        if (meta == null) return
        val from = fromPeerId?.trim().orEmpty()
        val name = meta.name ?: ""
        val messageId = db.saveIncomingFileMessage(
            from,
            from,
            name,
            0,
            "",
            filePath.orEmpty(),
            meta.size,
            meta.mime,
            meta.msgId
        )
        val idFinal = messageId
        mainHandler.post {
            // reuse existing callback to refresh UI; no dedicated file callback in interface
            listener?.onIncomingMessage(from, "[file] $name", "")
        }
        Log.i(TAG, "Incoming file saved: id=$idFinal name=$name from=$from")
    }

    private fun currentPeer(): String = peerId.trim()

    companion object {
        private const val TAG = "ChatManager"
        private const val TYPING_SEND_INTERVAL_MS = 1000L
        private const val MIN_VOICE_DURATION_MS = 1000L
        private const val MAX_VOICE_DURATION_MS = 60_000L

        const val VOICE_RESULT_OK = 0
        const val VOICE_RESULT_TOO_SHORT = 1
        const val VOICE_RESULT_FAILED = 2

        /** Технические сетевые сообщения, которые не должны попадать в чат. */
        @JvmStatic
        fun isTechnicalChatText(text: String?): Boolean {
            if (TextUtils.isEmpty(text)) {
                return false
            }
            if (TransferManager.isTechnicalTransferPayload(text)) {
                return true
            }
            val value = text!!.trim()
            return value.contains("REQUEST_CHAIN") ||
                value.contains("GET_LAST_BLOCK") ||
                value.contains("__triger_chain_req__") ||
                value.contains("__triger_chain_resp__") ||
                value.contains("__triger_ping__") ||
                value.contains("__triger_pong__") ||
                value.equals("PING", ignoreCase = true) ||
                value.equals("PONG", ignoreCase = true)
        }

        @JvmStatic
        private fun guessMime(file: File?): String {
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
        private fun parseLong(value: String?): Long {
            if (value == null) return 0L
            return try {
                max(0L, value.trim().toLong())
            } catch (_: Throwable) {
                0L
            }
        }
    }
}
