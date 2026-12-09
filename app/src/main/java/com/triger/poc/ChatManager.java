package com.triger.poc;

import android.content.Context;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Log;

import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Логика сообщений чата: отправка, приём, статусы доставки/прочтения,
 * read-receipt и индикатор набора текста.
 */
public class ChatManager {
    private static final String TAG = "ChatManager";
    private static final long TYPING_SEND_INTERVAL_MS = 1000L;
    private static final long MIN_VOICE_DURATION_MS = 1000L;
    private static final long MAX_VOICE_DURATION_MS = 60_000L;

    public static final int VOICE_RESULT_OK = 0;
    public static final int VOICE_RESULT_TOO_SHORT = 1;
    public static final int VOICE_RESULT_FAILED = 2;

    /** Технические сетевые сообщения, которые не должны попадать в чат. */
    public static boolean isTechnicalChatText(String text) {
        if (TextUtils.isEmpty(text)) {
            return false;
        }
        if (TransferManager.isTechnicalTransferPayload(text)) {
            return true;
        }
        String value = text.trim();
        return value.contains("REQUEST_CHAIN")
                || value.contains("GET_LAST_BLOCK")
                || value.contains("__triger_chain_req__")
                || value.contains("__triger_chain_resp__")
                || value.contains("__triger_ping__")
                || value.contains("__triger_pong__")
                || value.equalsIgnoreCase("PING")
                || value.equalsIgnoreCase("PONG");
    }

    /** События для Activity: сообщения, статусы, прочтение, набор и голос. */
    public interface OnMessageListener {
        void onIncomingMessage(String fromPeerId, String text, String replyPreview);

        void onMessageStatusChanged(long messageId, int status);

        void onReadReceipt(String fromPeerId, long upToTimestamp);

        void onTypingChanged(String fromPeerId, boolean typing);

        void onVoiceRecordingChanged(boolean recording);

        void onVoiceSendResult(long messageId, String audioPath, long replyToId,
                               String replyPreview, int result);

        void onAudioPlaybackChanged(long messageId, boolean playing);
    }

    private final Context context;
    private final ChatDatabase database;
    private final IrohNode irohNode;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile String peerId;
    private volatile OnMessageListener listener;
    private long lastReadReceiptAt;
    private boolean typingReported;
    private long lastTypingSentAt;
    private MediaRecorder voiceRecorder;
    private String voiceRecordingPath;
    private long voiceRecordingStartedAt;
    private long pendingReplyToId;
    private String pendingReplyPreview = "";
    private MediaPlayer audioPlayer;
    private long playingMessageId = -1L;
    private final ConcurrentHashMap<Long, String> sendErrors = new ConcurrentHashMap<>();

    public ChatManager(Context context, String peerId) {
        this.context = context == null ? null : context.getApplicationContext();
        this.database = this.context == null ? null
                : ChatDatabase.getInstance(this.context);
        this.irohNode = IrohNode.getInstance();
        this.peerId = peerId == null ? "" : peerId.trim();
    }

    public void setListener(OnMessageListener listener) {
        this.listener = listener;
    }

    public String getPeerId() {
        return peerId;
    }

    public void attach() {
        irohNode.setOnChatMessageListener((from, text, replyToId, replyPreview,
                                           msgId, timestamp) ->
                onIncomingMessage(from, text, replyToId, replyPreview, msgId, timestamp));
        irohNode.setOnReadReceiptListener((from, upTo) -> mainHandler.post(() -> {
            OnMessageListener current = listener;
            if (current != null) {
                current.onReadReceipt(from, upTo);
            }
        }));
        irohNode.setOnTypingListener(new IrohNode.OnTypingListener() {
            @Override
            public void onTypingStart(String fromEndpointId) {
                dispatchTyping(fromEndpointId, true);
            }

            @Override
            public void onTypingStop(String fromEndpointId) {
                dispatchTyping(fromEndpointId, false);
            }
        });
        irohNode.setFileTransferListener(new IrohNode.FileTransferListener() {
            @Override
            public void onProgress(String msgId, long bytesDone, long totalBytes) {
                // progress can be surfaced via DB status updates by sender; receiver updates on completion
            }

            @Override
            public void onFileReceived(String fromEndpointId, String filePath,
                                       FileTransferManager.FileHeader meta) {
                onIncomingFile(fromEndpointId, filePath, meta);
            }

            @Override
            public void onError(String msgId, String error) {
                Log.w(TAG, "file transfer error: " + msgId + " " + error);
                if (database != null && msgId != null && !msgId.isEmpty()) {
                    ChatDatabase.Message m = database.getFileMessageByMsgId(msgId);
                    if (m != null) {
                        updateMessageStatus(m.id, ChatDatabase.STATUS_FAILED);
                    }
                }
            }
        });
    }

    public void detach() {
        cancelVoiceRecording();
        stopAudioPlayback();
        irohNode.setOnChatMessageListener(null);
        irohNode.setOnReadReceiptListener(null);
        irohNode.setOnTypingListener(null);
        irohNode.setFileTransferListener(null);
        listener = null;
        mainHandler.removeCallbacksAndMessages(null);
        sendErrors.clear();
    }

    public long sendTextMessage(String text, String replyToId, String replyPreview) {
        return sendTextMessage(text, parseLong(replyToId), replyPreview);
    }

    public long sendTextMessage(String text, long replyToId, String replyPreview) {
        String peer = currentPeer();
        String payload = text == null ? "" : text.trim();
        if (database == null || peer.isEmpty() || payload.isEmpty()) {
            return -1L;
        }
        long messageId = database.saveMessage(peer, ChatDatabase.SENDER_SELF, payload,
                ChatDatabase.STATUS_SENDING, replyToId, replyPreview);
        irohNode.sendMessage(peer, payload, replyToId, replyPreview,
                statusCallback(messageId));
        return messageId;
    }

    public long sendVoiceMessage(String audioPath, String replyToId, String replyPreview) {
        return sendVoiceMessage(audioPath, parseLong(replyToId), replyPreview);
    }

    public long sendVoiceMessage(String audioPath, long replyToId, String replyPreview) {
        String peer = currentPeer();
        if (database == null || peer.isEmpty()
                || TextUtils.isEmpty(audioPath)) {
            return -1L;
        }
        byte[] audio;
        try {
            audio = Files.readAllBytes(new File(audioPath).toPath());
        } catch (Throwable t) {
            Log.w(TAG, "failed to read voice recording", t);
            return -1L;
        }
        if (audio.length == 0) {
            return -1L;
        }
        long messageId = database.saveAudioMessage(peer, ChatDatabase.SENDER_SELF,
                audioPath, ChatDatabase.STATUS_SENDING, replyToId, replyPreview);
        String base64 = Base64.encodeToString(audio, Base64.NO_WRAP);
        irohNode.sendAudioMessage(peer, base64, replyToId, replyPreview,
                statusCallback(messageId));
        return messageId;
    }

    public long sendFile(String peerId, File file) {
        String peer = peerId == null ? "" : peerId.trim();
        if (database == null || peer.isEmpty() || file == null || !file.exists()) {
            return -1L;
        }
        FileTransferManager.FileTransferState state = FileTransferManager.prepareOutgoing(file, peer);
        if (state.status == FileTransferManager.Status.FAILED) {
            long failedId = database.saveFileMessage(peer, ChatDatabase.SENDER_SELF,
                    state.name, ChatDatabase.STATUS_FAILED, 0, "",
                    file.getAbsolutePath(), file.length(), guessMime(file), state.msgId);
            updateMessageStatus(failedId, ChatDatabase.STATUS_FAILED);
            return failedId;
        }
        long messageId = database.saveFileMessage(peer, ChatDatabase.SENDER_SELF,
                state.name, ChatDatabase.STATUS_SENDING, 0, "",
                file.getAbsolutePath(), state.size, guessMime(file), state.msgId);
        irohNode.sendFileToPeer(peer, file, state.msgId, new IrohNode.FileTransferListener() {
            @Override
            public void onProgress(String msgId, long bytesDone, long totalBytes) {
                if (totalBytes > 0 && bytesDone >= totalBytes) {
                    updateMessageStatus(messageId, ChatDatabase.STATUS_DELIVERED);
                } else {
                    updateMessageStatus(messageId, ChatDatabase.STATUS_SENDING);
                }
            }

            @Override
            public void onFileReceived(String fromEndpointId, String filePath,
                                       FileTransferManager.FileHeader meta) {
                // not used on sender side
            }

            @Override
            public void onError(String msgId, String error) {
                sendErrors.put(messageId, error == null ? "" : error);
                updateMessageStatus(messageId, ChatDatabase.STATUS_FAILED);
            }
        });
        return messageId;
    }

    public boolean isRecording() {
        return voiceRecorder != null;
    }

    public boolean startVoiceRecording(long replyToId, String replyPreview) {
        if (context == null || voiceRecorder != null) {
            return false;
        }
        File dir = new File(context.getExternalFilesDir(null), "voice");
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "failed to create voice directory");
            return false;
        }
        File file = new File(dir, "voice_" + System.currentTimeMillis() + ".aac");
        MediaRecorder recorder = new MediaRecorder();
        try {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);
            recorder.setAudioEncodingBitRate(24000);
            recorder.setAudioChannels(1);
            recorder.setOutputFile(file.getAbsolutePath());
            recorder.setMaxDuration((int) MAX_VOICE_DURATION_MS);
            recorder.setOnInfoListener((mr, what, extra) -> {
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                    mainHandler.post(this::stopVoiceRecordingAndSend);
                }
            });
            recorder.prepare();
            recorder.start();
        } catch (Throwable t) {
            Log.w(TAG, "failed to start voice recording", t);
            releaseRecorder(recorder);
            deleteQuietly(file);
            return false;
        }
        voiceRecorder = recorder;
        voiceRecordingPath = file.getAbsolutePath();
        voiceRecordingStartedAt = SystemClock.elapsedRealtime();
        pendingReplyToId = replyToId;
        pendingReplyPreview = replyPreview == null ? "" : replyPreview;
        dispatchVoiceRecordingChanged(true);
        return true;
    }

    public void stopVoiceRecordingAndSend() {
        MediaRecorder recorder = voiceRecorder;
        voiceRecorder = null;
        String path = voiceRecordingPath;
        voiceRecordingPath = null;
        if (recorder == null) {
            return;
        }
        dispatchVoiceRecordingChanged(false);
        long duration = SystemClock.elapsedRealtime() - voiceRecordingStartedAt;
        try {
            recorder.stop();
        } catch (Throwable t) {
            Log.w(TAG, "voice recorder stop failed", t);
        }
        releaseRecorder(recorder);
        long replyToId = pendingReplyToId;
        String replyPreview = pendingReplyPreview;
        pendingReplyToId = 0L;
        pendingReplyPreview = "";
        if (duration < MIN_VOICE_DURATION_MS || TextUtils.isEmpty(path)) {
            deleteQuietly(path == null ? null : new File(path));
            dispatchVoiceSendResult(-1L, path, replyToId, replyPreview,
                    VOICE_RESULT_TOO_SHORT);
            return;
        }
        long messageId = sendVoiceMessage(path, replyToId, replyPreview);
        dispatchVoiceSendResult(messageId, path, replyToId, replyPreview,
                messageId >= 0L ? VOICE_RESULT_OK : VOICE_RESULT_FAILED);
    }

    public void cancelVoiceRecording() {
        MediaRecorder recorder = voiceRecorder;
        voiceRecorder = null;
        String path = voiceRecordingPath;
        voiceRecordingPath = null;
        if (recorder == null) {
            return;
        }
        try {
            recorder.stop();
        } catch (Throwable ignored) {
            android.util.Log.e("ChatManager", "Ignored exception in ChatManager", ignored);
        }
        releaseRecorder(recorder);
        deleteQuietly(path == null ? null : new File(path));
        dispatchVoiceRecordingChanged(false);
    }

    public void toggleVoicePlayback(long messageId, String audioPath) {
        boolean wasPlayingSame = audioPlayer != null && playingMessageId == messageId;
        stopAudioPlayback();
        if (wasPlayingSame || TextUtils.isEmpty(audioPath)
                || !new File(audioPath).exists()) {
            return;
        }
        try {
            MediaPlayer player = new MediaPlayer();
            player.setDataSource(audioPath);
            player.setOnCompletionListener(mp -> stopAudioPlayback());
            player.setOnPreparedListener(mp -> {
                try {
                    mp.start();
                } catch (Throwable t) {
                    Log.w(TAG, "voice playback failed", t);
                    stopAudioPlayback();
                }
            });
            player.setOnErrorListener((mp, what, extra) -> {
                stopAudioPlayback();
                return true;
            });
            player.prepareAsync();
            audioPlayer = player;
            playingMessageId = messageId;
            dispatchAudioPlaybackChanged(messageId, true);
        } catch (Throwable t) {
            Log.w(TAG, "voice playback failed", t);
            stopAudioPlayback();
        }
    }

    public void stopAudioPlayback() {
        long messageId = playingMessageId;
        playingMessageId = -1L;
        MediaPlayer player = audioPlayer;
        audioPlayer = null;
        if (player != null) {
            try {
                player.stop();
            } catch (Throwable ignored) {
                android.util.Log.e("ChatManager", "Ignored exception in ChatManager", ignored);
            }
            try {
                player.release();
            } catch (Throwable ignored) {
                android.util.Log.e("ChatManager", "Ignored exception in ChatManager", ignored);
            }
        }
        if (messageId >= 0L) {
            dispatchAudioPlaybackChanged(-1L, false);
        }
    }

    private void releaseRecorder(MediaRecorder recorder) {
        if (recorder == null) {
            return;
        }
        try {
            recorder.release();
        } catch (Throwable ignored) {
            android.util.Log.e("ChatManager", "Ignored exception in ChatManager", ignored);
        }
    }

    private void deleteQuietly(File file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file.toPath());
        } catch (Throwable ignored) {
            android.util.Log.e("ChatManager", "Ignored exception in ChatManager", ignored);
        }
    }

    public void onIncomingMessage(String fromPeerId, String text, String replyToId,
                                  String replyPreview, String msgId, long timestamp) {
        onIncomingMessage(fromPeerId, text, parseLong(replyToId), replyPreview,
                msgId, timestamp);
    }

    public void onIncomingMessage(String fromPeerId, String text, long replyToId,
                                  String replyPreview, String msgId, long timestamp) {
        if (database == null || text == null || text.trim().isEmpty()) {
            return;
        }
        if (isTechnicalChatText(text)) {
            return;
        }
        String peer = fromPeerId == null ? "" : fromPeerId.trim();
        if (peer.isEmpty()) {
            peer = currentPeer();
        }
        if (peer.isEmpty()) {
            return;
        }
        boolean viewingPeer = ChatActivity.isActiveFor(peer)
                || (currentPeer().isEmpty() && ChatActivity.isActive());
        if (currentPeer().isEmpty()) {
            peerId = peer;
        }
        long receivedAt = timestamp > 0L ? timestamp : System.currentTimeMillis();
        database.saveIncomingMessage(peer, peer, text, replyToId, replyPreview,
                receivedAt);
        if (viewingPeer) {
            markChatRead();
        } else if (context != null) {
            try {
                UnreadCounter.getInstance(context).increment(peer);
            } catch (Throwable ignored) {
                android.util.Log.e("ChatManager", "Ignored exception in ChatManager", ignored);
            }
            NotificationHelper.showMessageNotification(context, peer,
                    irohNode.getPeerDisplayName(peer), text);
        }
        final String sender = peer;
        mainHandler.post(() -> {
            OnMessageListener current = listener;
            if (current != null) {
                current.onIncomingMessage(sender, text, replyPreview);
            }
        });
    }

    public void markChatRead() {
        String peer = currentPeer();
        if (database == null || peer.isEmpty()) {
            return;
        }
        long unreadAt = database.getLastUnreadIncomingTimestamp(peer);
        database.markMessagesRead(peer);
        if (unreadAt > 0L && unreadAt > lastReadReceiptAt) {
            lastReadReceiptAt = unreadAt;
            irohNode.sendReadReceipt(peer, unreadAt);
        }
        if (context != null) {
            try {
                UnreadCounter.getInstance(context).clear(peer);
            } catch (Throwable ignored) {
                android.util.Log.e("ChatManager", "Ignored exception in ChatManager", ignored);
            }
            NotificationHelper.cancelMessageNotification(context, peer);
        }
    }

    public void notifyTypingStarted() {
        String peer = currentPeer();
        if (peer.isEmpty()) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (typingReported && now - lastTypingSentAt < TYPING_SEND_INTERVAL_MS) {
            return;
        }
        typingReported = true;
        lastTypingSentAt = now;
        irohNode.sendTypingStart(peer);
    }

    public void stopTyping() {
        if (!typingReported) {
            return;
        }
        typingReported = false;
        String peer = currentPeer();
        if (!peer.isEmpty()) {
            irohNode.sendTypingStop(peer);
        }
    }

    private IrohNode.SendCallback statusCallback(long messageId) {
        return new IrohNode.SendCallback() {
            @Override
            public void onSent(String endpointId) {
                sendErrors.remove(messageId);
                updateMessageStatus(messageId, ChatDatabase.STATUS_DELIVERED);
            }

            @Override
            public void onError(String endpointId, String error) {
                sendErrors.put(messageId,
                        error == null ? "" : error.trim());
                updateMessageStatus(messageId, ChatDatabase.STATUS_FAILED);
            }
        };
    }

    public String getSendError(long messageId) {
        String error = sendErrors.get(messageId);
        return error == null ? "" : error;
    }

    public boolean retryTextMessage(long messageId, String text, long replyToId,
                                    String replyPreview) {
        String peer = currentPeer();
        String payload = text == null ? "" : text.trim();
        if (database == null || peer.isEmpty() || payload.isEmpty() || messageId < 0) {
            return false;
        }
        sendErrors.remove(messageId);
        updateMessageStatus(messageId, ChatDatabase.STATUS_SENDING);
        irohNode.sendMessage(peer, payload, replyToId, replyPreview,
                statusCallback(messageId));
        return true;
    }

    public boolean retryVoiceMessage(long messageId, String audioPath, long replyToId,
                                     String replyPreview) {
        String peer = currentPeer();
        if (database == null || peer.isEmpty()
                || TextUtils.isEmpty(audioPath) || messageId < 0) {
            return false;
        }
        byte[] audio;
        try {
            audio = Files.readAllBytes(new File(audioPath).toPath());
        } catch (Throwable t) {
            Log.w(TAG, "failed to read voice recording", t);
            return false;
        }
        if (audio.length == 0) {
            return false;
        }
        sendErrors.remove(messageId);
        updateMessageStatus(messageId, ChatDatabase.STATUS_SENDING);
        String base64 = Base64.encodeToString(audio, Base64.NO_WRAP);
        irohNode.sendAudioMessage(peer, base64, replyToId, replyPreview,
                statusCallback(messageId));
        return true;
    }

    private void updateMessageStatus(long messageId, int status) {
        if (database != null) {
            database.updateMessageStatus(messageId, status);
        }
        mainHandler.post(() -> {
            OnMessageListener current = listener;
            if (current != null) {
                current.onMessageStatusChanged(messageId, status);
            }
        });
    }

    private void dispatchTyping(String fromPeerId, boolean typing) {
        String sender = fromPeerId == null ? "" : fromPeerId;
        mainHandler.post(() -> {
            OnMessageListener current = listener;
            if (current != null) {
                current.onTypingChanged(sender, typing);
            }
        });
    }

    private void dispatchVoiceRecordingChanged(boolean recording) {
        mainHandler.post(() -> {
            OnMessageListener current = listener;
            if (current != null) {
                current.onVoiceRecordingChanged(recording);
            }
        });
    }

    private void dispatchVoiceSendResult(long messageId, String audioPath,
                                         long replyToId, String replyPreview,
                                         int result) {
        mainHandler.post(() -> {
            OnMessageListener current = listener;
            if (current != null) {
                current.onVoiceSendResult(messageId, audioPath, replyToId,
                        replyPreview, result);
            }
        });
    }

    private void dispatchAudioPlaybackChanged(long messageId, boolean playing) {
        mainHandler.post(() -> {
            OnMessageListener current = listener;
            if (current != null) {
                current.onAudioPlaybackChanged(messageId, playing);
            }
        });
    }

    private void onIncomingFile(String fromPeerId, String filePath,
                                FileTransferManager.FileHeader meta) {
        if (database == null || meta == null) return;
        String from = fromPeerId == null ? "" : fromPeerId.trim();
        String name = meta.name == null ? "" : meta.name;
        long messageId = database.saveIncomingFileMessage(from, from, name, 0, "",
                filePath == null ? "" : filePath, meta.size, meta.mime, meta.msgId);
        final long idFinal = messageId;
        mainHandler.post(() -> {
            OnMessageListener current = listener;
            if (current != null) {
                // reuse existing callback to refresh UI; no dedicated file callback in interface
                current.onIncomingMessage(from, "[file] " + name, "");
            }
        });
        Log.i(TAG, "Incoming file saved: id=" + idFinal + " name=" + name + " from=" + from);
    }

    private static String guessMime(File file) {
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

    private String currentPeer() {
        return peerId == null ? "" : peerId.trim();
    }

    private static long parseLong(String value) {
        if (value == null) {
            return 0L;
        }
        try {
            return Math.max(0L, Long.parseLong(value.trim()));
        } catch (Throwable ignored) {
            return 0L;
        }
    }
}
