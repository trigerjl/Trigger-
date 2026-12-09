package com.triger.poc;

import android.Manifest;
import android.animation.ValueAnimator;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.UnderlineSpan;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.view.animation.LinearInterpolator;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChatActivity extends AppCompatActivity implements ChatManager.OnMessageListener {

    private static final String TAG = "ChatActivity";
    private static final String PREF_HAS_SEEN_SWIPE_HINT = "has_seen_swipe_hint";
    private static final String KEY_DRAFT_PREFIX = "draft_";
    private static final int SEARCH_RESULT_LIMIT = 50;
    private static final int REQUEST_MIC_PERMISSION = 1203;
    private static final long TYPING_TIMEOUT_MS = 3000L;
    private static final Pattern WALLET_ADDRESS_PATTERN =
            Pattern.compile("(?i)0x[a-f0-9]{40}");

    private interface AddressClickListener {
        void onAddressClick(String address);
    }

    private interface QuoteClickListener {
        void onQuoteClick(long replyToId, String replyPreview);
    }

    private interface MessageLongClickListener {
        void onMessageLongClick(ChatMessage message);
    }

    private interface AudioPlayClickListener {
        void onAudioPlayClick(ChatMessage message);
    }

    private interface FileOpenClickListener {
        void onFileOpenClick(ChatMessage message);
    }

    private interface FailedMessageClickListener {
        void onFailedMessageClick(ChatMessage message);
    }

    public static final String EXTRA_PEER_ID = "peer_id";

    private static volatile boolean active = false;
    private static volatile String activePeerId = "";
    private static final int REQUEST_PICK_FILE = 2201;

    public static boolean isActive() {
        return active;
    }

    public static boolean isActiveFor(String peerId) {
        return active && peerId != null && peerId.equals(activePeerId);
    }

    private String peerId = "";
    private RecyclerView recyclerMessages;
    private EditText etInput;
    private View replyComposeBar;
    private TextView replyComposeText;
    private ChatMessage replyingTo;
    private MessageAdapter adapter;
    private ChatDatabase chatDatabase;
    private ChatManager chatManager;
    private TextView titleView;
    private TextView peerLabelView;
    private ImageView ivChatAvatar;
    private ImageView ivChatFrame;
    private View typingDotsContainer;
    private View typingDot1;
    private View typingDot2;
    private View typingDot3;
    private ValueAnimator typingAnimator;
    private Bitmap ownAvatar;
    private String headerStatus = "";
    private final IrohNode irohNode = IrohNode.getInstance();
    private final IrohNode.OnProfileListener profileListener = peer -> runOnUiThread(() -> {
        if (peer != null && peer.equals(peerId)) {
            updateTitle();
        }
    });
    private final Handler profileHandler = new Handler(Looper.getMainLooper());
    private final Handler typingHandler = new Handler(Looper.getMainLooper());
    private boolean peerTyping;
    private ImageButton btnMic;
    private final Runnable clearPeerTyping = () -> {
        peerTyping = false;
        updateTitle();
    };
    private final Runnable profileRefresh = new Runnable() {
        @Override
        public void run() {
            updateTitle();
            profileHandler.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        setTheme(SettingsActivity.themeRes(this));

        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        findViewById(R.id.btn_chat_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_chat_search).setOnClickListener(v -> showSearchDialog());
        findViewById(R.id.btn_chat_more).setOnClickListener(this::showChatMenu);

        peerId = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_PEER_ID);
        if (peerId == null) {
            peerId = "";
        }
        if (!TextUtils.isEmpty(peerId)) {
            headerStatus = getString(R.string.chat_status_connecting);
        }

        titleView = findViewById(R.id.tv_chat_title);
        peerLabelView = findViewById(R.id.tv_chat_peer);
        ivChatAvatar = findViewById(R.id.iv_chat_avatar);
        CosmeticManager.applyCircleClip(ivChatAvatar);
        ivChatFrame = findViewById(R.id.iv_chat_frame);
        typingDotsContainer = findViewById(R.id.ll_typing_dots);
        typingDot1 = findViewById(R.id.typing_dot_1);
        typingDot2 = findViewById(R.id.typing_dot_2);
        typingDot3 = findViewById(R.id.typing_dot_3);
        refreshOwnAvatar();
        updateTitle();
        renderPeerLabel();
        updateAvatar();

        recyclerMessages = findViewById(R.id.recycler_messages);
        etInput = findViewById(R.id.et_chat_input);
        restoreDraft();
        replyComposeBar = findViewById(R.id.ll_reply_compose);
        replyComposeText = findViewById(R.id.tv_reply_compose_text);
        findViewById(R.id.btn_reply_cancel).setOnClickListener(v -> clearReply());
        View btnSend = findViewById(R.id.btn_chat_send);

        chatDatabase = ChatDatabase.getInstance(this);
        chatManager = new ChatManager(this, peerId);
        chatManager.setListener(this);
        adapter = new MessageAdapter(peerId, ownAvatar, loadHistory(peerId),
                this::showAddressActions, this::scrollToQuoteTarget, this::showMessageActions,
                this::onAudioPlayClick, this::showFailedMessageDialog, this::openFileMessage);
        LinearLayoutManager lm = new LinearLayoutManager(this);
        lm.setStackFromEnd(true);
        recyclerMessages.setLayoutManager(lm);
        recyclerMessages.setAdapter(adapter);
        maybeShowSwipeHint();
        new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.RIGHT) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView,
                                  @NonNull RecyclerView.ViewHolder viewHolder,
                                  @NonNull RecyclerView.ViewHolder target) {
                return false;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                int position = viewHolder.getAdapterPosition();
                if (position == RecyclerView.NO_POSITION) {
                    return;
                }
                ChatMessage message = adapter.getItem(position);
                adapter.notifyItemChanged(position);
                if (message != null) {
                    setReplyTo(message);
                }
            }
        }).attachToRecyclerView(recyclerMessages);

        btnSend.setOnClickListener(v -> sendCurrent());
        View btnAttach = findViewById(R.id.btn_chat_attach);
        if (btnAttach != null) {
            btnAttach.setOnClickListener(v -> pickFileToSend());
        }
        btnMic = findViewById(R.id.btn_chat_mic);
        btnMic.setOnClickListener(v -> toggleVoiceRecording());
        etInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (TextUtils.isEmpty(s == null ? "" : s.toString().trim())) {
                    stopTyping();
                } else {
                    notifyTypingStarted();
                }
            }

            @Override
            public void afterTextChanged(Editable s) {
                saveDraft(s == null ? "" : s.toString());
            }
        });

        irohNode.start(getApplicationContext());
        irohNode.startDiscovery();
        irohNode.connectKnownPeersForChat();
        irohNode.connectPeerForChat(peerId);
        chatManager.attach();
        irohNode.addOnProfileListener(profileListener);
        Log.i(TAG, "Chat opened: peerId=" + peerId + ", connected="
                + irohNode.getConnectedPeers().contains(peerId));
        profileHandler.post(profileRefresh);
    }

    private void setHeaderStatus(String status) {
        headerStatus = status == null ? "" : status;
        updateTitle();
    }

    private void updateTitle() {
        if (titleView == null) {
            return;
        }
        String title = TextUtils.isEmpty(peerId)
                ? getString(R.string.chat_iroh_title)
                : irohNode.getPeerDisplayName(peerId);
        titleView.setText(title);

        String status;
        if (peerTyping) {
            status = getString(R.string.chat_status_typing);
        } else if (!TextUtils.isEmpty(peerId)
                && irohNode.getConnectedPeers().contains(peerId)) {
            status = getString(R.string.chat_status_online);
        } else {
            status = headerStatus;
        }
        if (peerLabelView != null) {
            peerLabelView.setText(status);
            peerLabelView.setVisibility(TextUtils.isEmpty(status) ? View.GONE : View.VISIBLE);
        }
        if (peerTyping) {
            if (typingDotsContainer != null) {
                typingDotsContainer.setVisibility(View.VISIBLE);
            }
            startTypingAnimation();
        } else {
            if (typingDotsContainer != null) {
                typingDotsContainer.setVisibility(View.GONE);
            }
            stopTypingAnimation();
        }
        updateAvatar();
    }

    private void startTypingAnimation() {
        if (typingAnimator != null && typingAnimator.isRunning()) {
            return;
        }
        typingAnimator = ValueAnimator.ofFloat(0f, 1f);
        typingAnimator.setDuration(900L);
        typingAnimator.setRepeatCount(ValueAnimator.INFINITE);
        typingAnimator.setInterpolator(new LinearInterpolator());
        typingAnimator.addUpdateListener(animation -> {
            float phase = (float) animation.getAnimatedValue();
            setTypingDotAlpha(typingDot1, phase, 0f);
            setTypingDotAlpha(typingDot2, phase, 0.33f);
            setTypingDotAlpha(typingDot3, phase, 0.66f);
        });
        typingAnimator.start();
    }

    private void setTypingDotAlpha(View dot, float phase, float offset) {
        if (dot == null) {
            return;
        }
        float local = (phase - offset + 1f) % 1f;
        dot.setAlpha(0.25f + 0.75f * (float) Math.abs(Math.sin(local * Math.PI)));
    }

    private void stopTypingAnimation() {
        if (typingAnimator != null) {
            typingAnimator.cancel();
            typingAnimator = null;
        }
        if (typingDot1 != null) {
            typingDot1.setAlpha(1f);
        }
        if (typingDot2 != null) {
            typingDot2.setAlpha(1f);
        }
        if (typingDot3 != null) {
            typingDot3.setAlpha(1f);
        }
    }

    private void refreshOwnAvatar() {
        Bitmap custom = AvatarStore.load(this);
        if (custom != null) {
            ownAvatar = custom;
            return;
        }
        String equippedAvatar = CosmeticManager.getEquippedAvatar(this);
        if (!TextUtils.isEmpty(equippedAvatar)) {
            ownAvatar = CosmeticManager.createAvatarBitmap(this, equippedAvatar, 128);
            return;
        }
        String self = irohNode.getSelfEndpointId();
        if (TextUtils.isEmpty(self)) {
            self = irohNode.getEndpointId();
        }
        ownAvatar = generateAvatar(TextUtils.isEmpty(self) ? "triger" : self);
    }

    private void updateAvatar() {
        if (ivChatAvatar == null) {
            return;
        }
        String seed = TextUtils.isEmpty(peerId) ? "triger" : peerId;
        Bitmap bmp = TextUtils.isEmpty(peerId) ? null : irohNode.getPeerAvatar(peerId);
        if (bmp == null) {
            bmp = generateAvatar(seed);
        }
        ivChatAvatar.setImageBitmap(bmp);
        CosmeticManager.applyFrame(ivChatFrame, irohNode.getPeerFrame(peerId));
    }

    private Bitmap generateAvatar(String seed) {
        int size = 128;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        int color = colorFromSeed(seed);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(size * 0.32f);
        textPaint.setTextAlign(Paint.Align.CENTER);
        String initials = getInitials(seed);
        canvas.drawText(initials, size / 2f, size / 2f + textPaint.getTextSize() / 3f, textPaint);
        return bitmap;
    }

    private int colorFromSeed(String seed) {
        byte[] hash = sha256(seed);
        int r = hash[0] & 0xFF;
        int g = hash[1] & 0xFF;
        int b = hash[2] & 0xFF;
        r = (r % 200) + 55;
        g = (g % 200) + 55;
        b = (b % 200) + 55;
        return Color.rgb(r, g, b);
    }

    private String getInitials(String seed) {
        String s = seed.replaceAll("[^A-Za-zА-Яа-я0-9]", " ").trim();
        if (s.isEmpty()) {
            return "TR";
        }
        String[] parts = s.split("\\s+");
        if (parts.length >= 2) {
            String a = parts[0].length() > 0 ? parts[0].substring(0, 1) : "T";
            String b = parts[1].length() > 0 ? parts[1].substring(0, 1) : "R";
            return (a + b).toUpperCase(Locale.ROOT);
        }
        if (parts[0].length() >= 2) {
            return parts[0].substring(0, 2).toUpperCase(Locale.ROOT);
        }
        String a = parts[0].length() > 0 ? parts[0].substring(0, 1) : "T";
        return (a + "X").toUpperCase(Locale.ROOT);
    }

    private byte[] sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return digest.digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new byte[]{(byte) 90, (byte) 140, (byte) 200};
        }
    }

    private void renderPeerLabel() {
        updateTitle();
    }

    private void notifyTypingStarted() {
        if (chatManager != null) {
            chatManager.notifyTypingStarted();
        }
    }

    private void stopTyping() {
        if (chatManager != null) {
            chatManager.stopTyping();
        }
    }

    private void onPeerTypingStart(String fromEndpointId) {
        String sender = fromEndpointId == null ? "" : fromEndpointId;
        runOnUiThread(() -> {
            if (TextUtils.isEmpty(peerId) || !sender.equals(peerId)) {
                return;
            }
            if (!peerTyping) {
                headerStatus = getString(R.string.chat_status_online);
            }
            peerTyping = true;
            updateTitle();
            typingHandler.removeCallbacks(clearPeerTyping);
            typingHandler.postDelayed(clearPeerTyping, TYPING_TIMEOUT_MS);
        });
    }

    private void onPeerTypingStop(String fromEndpointId) {
        String sender = fromEndpointId == null ? "" : fromEndpointId;
        runOnUiThread(() -> {
            if (!sender.equals(peerId)) {
                return;
            }
            typingHandler.removeCallbacks(clearPeerTyping);
            if (peerTyping) {
                peerTyping = false;
                updateTitle();
            }
        });
    }

    private void showAddressActions(String address) {
        final String normalized = TransferManager.normalizeAddress(address);
        if (!TransferManager.isValidAddress(normalized)) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(shortAddress(normalized))
                .setItems(new String[]{
                        getString(R.string.wallet_copy_address),
                        getString(R.string.chat_send_transfer)
                }, (dialog, which) -> {
                    if (which == 0) {
                        copyAddress(normalized);
                    } else {
                        Intent intent = new Intent(this, TransferActivity.class);
                        intent.putExtra(TransferActivity.EXTRA_RECIPIENT_ADDRESS, normalized);
                        startActivity(intent);
                    }
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void copyAddress(String address) {
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("wallet_address", address));
        Toast.makeText(this, R.string.toast_address_copied, Toast.LENGTH_SHORT).show();
    }

    private String shortAddress(String address) {
        String value = address == null ? "" : address.trim();
        if (value.length() <= 12) {
            return value;
        }
        return value.substring(0, 6) + "..." + value.substring(value.length() - 4);
    }

    private void maybeShowSwipeHint() {
        if (adapter == null || adapter.getItemCount() == 0) {
            return;
        }
        SharedPreferences prefs = getSharedPreferences(SettingsActivity.PREFS_NAME,
                MODE_PRIVATE);
        if (prefs.getBoolean(PREF_HAS_SEEN_SWIPE_HINT, false)) {
            return;
        }
        prefs.edit().putBoolean(PREF_HAS_SEEN_SWIPE_HINT, true).apply();
        Toast.makeText(this, R.string.chat_swipe_hint, Toast.LENGTH_LONG).show();
    }

    private void showFailedMessageDialog(ChatMessage message) {
        if (message == null || isFinishing() || isDestroyed()) {
            return;
        }
        String reason = chatManager == null ? "" : chatManager.getSendError(message.dbId);
        if (TextUtils.isEmpty(reason)) {
            reason = getString(R.string.chat_send_error_unknown);
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.chat_retry_title)
                .setMessage(getString(R.string.chat_retry_message, reason))
                .setPositiveButton(R.string.chat_retry_action,
                        (dialog, which) -> retryFailedMessage(message))
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void retryFailedMessage(ChatMessage message) {
        if (message == null || chatManager == null || isFinishing() || isDestroyed()) {
            return;
        }
        boolean queued;
        if (message.isAudio() && !TextUtils.isEmpty(message.audioPath)) {
            queued = chatManager.retryVoiceMessage(message.dbId, message.audioPath,
                    message.replyToId, message.replyPreview);
        } else {
            queued = chatManager.retryTextMessage(message.dbId, message.text,
                    message.replyToId, message.replyPreview);
        }
        if (!queued) {
            Toast.makeText(this, R.string.chat_retry_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        if (adapter != null) {
            adapter.updateStatus(message, ChatMessage.STATUS_SENDING);
        }
    }

    private void showMessageActions(ChatMessage message) {
        if (message == null || isFinishing()) {
            return;
        }
        String text = message.text == null ? "" : message.text;
        new AlertDialog.Builder(this)
                .setTitle(R.string.chat_message_actions_title)
                .setItems(new CharSequence[]{
                        getString(R.string.chat_action_reply),
                        getString(R.string.chat_action_copy_text)
                }, (dialog, which) -> {
                    if (which == 0) {
                        setReplyTo(message);
                    } else {
                        copyMessageText(text);
                    }
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void copyMessageText(String text) {
        if (TextUtils.isEmpty(text)) {
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("message", text));
        }
        Toast.makeText(this, R.string.chat_text_copied, Toast.LENGTH_SHORT).show();
    }

    private void setReplyTo(ChatMessage message) {
        if (message == null) {
            return;
        }
        replyingTo = message;
        if (replyComposeBar != null) {
            replyComposeBar.setVisibility(View.VISIBLE);
        }
        if (replyComposeText != null) {
            replyComposeText.setText(replySnippet(message.text));
        }
        if (etInput != null) {
            etInput.requestFocus();
            etInput.post(() -> {
                InputMethodManager imm = (InputMethodManager)
                        getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(etInput, InputMethodManager.SHOW_IMPLICIT);
                }
            });
        }
    }

    private void clearReply() {
        replyingTo = null;
        if (replyComposeBar != null) {
            replyComposeBar.setVisibility(View.GONE);
        }
        if (replyComposeText != null) {
            replyComposeText.setText("");
        }
    }

    private String replySnippet(String text) {
        String preview = text == null ? "" : text.trim().replace('\n', ' ');
        if (preview.isEmpty()) {
            return getString(R.string.chat_reply_empty);
        }
        if (preview.length() > 80) {
            return preview.substring(0, 80) + "…";
        }
        return preview;
    }

    private void scrollToQuoteTarget(long replyToId, String replyPreview) {
        if (adapter == null) {
            return;
        }
        int position = adapter.findPositionByDbId(replyToId);
        if (position < 0) {
            position = adapter.findPositionByText(replyPreview);
        }
        if (position >= 0) {
            recyclerMessages.smoothScrollToPosition(position);
        }
    }

    private void showSearchDialog() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_chat_search, null);
        EditText queryInput = content.findViewById(R.id.et_chat_search_query);
        LinearLayout results = content.findViewById(R.id.ll_chat_search_results);
        TextView emptyView = content.findViewById(R.id.tv_chat_search_empty);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.chat_search_hint)
                .setView(content)
                .setNegativeButton(R.string.action_close, null)
                .show();
        queryInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                renderSearchResults(dialog, s == null ? "" : s.toString(), results, emptyView);
            }
        });
        queryInput.requestFocus();
        queryInput.post(() -> {
            InputMethodManager imm = (InputMethodManager)
                    getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(queryInput, InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private void renderSearchResults(AlertDialog dialog, String query,
                                     LinearLayout container, TextView emptyView) {
        if (container == null || isFinishing() || isDestroyed()) {
            return;
        }
        container.removeAllViews();
        if (chatDatabase == null || TextUtils.isEmpty(query)
                || TextUtils.isEmpty(query.trim())) {
            if (emptyView != null) {
                emptyView.setVisibility(View.GONE);
            }
            return;
        }
        List<ChatDatabase.Message> found = new ArrayList<>();
        for (ChatDatabase.Message message : chatDatabase.searchMessages(peerId, query.trim())) {
            if (message != null && !message.isAudio() && ChatManager.isTechnicalChatText(message.text)) {
                continue;
            }
            found.add(message);
        }
        if (found.isEmpty()) {
            if (emptyView != null) {
                emptyView.setVisibility(View.VISIBLE);
            }
            return;
        }
        if (emptyView != null) {
            emptyView.setVisibility(View.GONE);
        }
        SimpleDateFormat metaFormat = new SimpleDateFormat("d MMM · HH:mm", Locale.getDefault());
        LayoutInflater inflater = LayoutInflater.from(this);
        int limit = Math.min(found.size(), SEARCH_RESULT_LIMIT);
        for (int i = 0; i < limit; i++) {
            ChatDatabase.Message message = found.get(i);
            View row = inflater.inflate(R.layout.item_chat_search_result, container, false);
            TextView text = row.findViewById(R.id.tv_search_result_text);
            TextView meta = row.findViewById(R.id.tv_search_result_meta);
            text.setText(message.text);
            String sender = message.isOutgoing()
                    ? getString(R.string.chat_self) : getString(R.string.chat_peer);
            meta.setText(sender + " · " + metaFormat.format(new Date(message.timestamp)));
            row.setOnClickListener(v -> {
                dialog.dismiss();
                if (adapter == null) {
                    return;
                }
                int position = adapter.findPositionByDbId(message.id);
                if (position >= 0) {
                    recyclerMessages.smoothScrollToPosition(position);
                }
            });
            container.addView(row);
        }
    }

    private String draftKey() {
        return KEY_DRAFT_PREFIX + (peerId == null ? "" : peerId);
    }

    private void restoreDraft() {
        if (etInput == null) {
            return;
        }
        String draft = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
                .getString(draftKey(), "");
        if (!TextUtils.isEmpty(draft)) {
            etInput.setText(draft);
            etInput.setSelection(draft.length());
        }
    }

    private void saveDraft(String text) {
        getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putString(draftKey(), text == null ? "" : text)
                .apply();
    }

    private void clearDraft() {
        getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
                .edit()
                .remove(draftKey())
                .apply();
    }

    private List<ChatMessage> loadHistory(String chatPeerId) {
        List<ChatMessage> history = new ArrayList<>();
        if (chatDatabase == null) {
            return history;
        }
        for (ChatDatabase.Message message : chatDatabase.getMessages(chatPeerId)) {
            if (!message.isAudio() && !message.isFile()
                    && ChatManager.isTechnicalChatText(message.text)) {
                continue;
            }
            String text = message.isAudio() ? "" : message.text;
            if (message.isFile() && (text == null || text.trim().isEmpty())) {
                text = message.filePath == null ? "" : new File(message.filePath).getName();
            }
            history.add(new ChatMessage(message.id, message.peerId, text,
                    message.isOutgoing(), message.timestamp, message.status,
                    message.replyToId, message.replyPreview,
                    message.messageType, message.audioPath,
                    message.filePath, message.fileSize, message.fileMime, message.fileMsgId));
        }
        return history;
    }

    private void showChatMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, R.string.chat_export);
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                exportChat();
                return true;
            }
            return false;
        });
        menu.show();
    }

    private void exportChat() {
        if (chatDatabase == null) {
            Toast.makeText(this, R.string.chat_export_error, Toast.LENGTH_SHORT).show();
            return;
        }
        String peerName = TextUtils.isEmpty(peerId)
                ? getString(R.string.chat_peer) : irohNode.getPeerDisplayName(peerId);
        if (TextUtils.isEmpty(peerName)) {
            peerName = getString(R.string.chat_peer);
        }
        SimpleDateFormat lineFormat = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault());
        StringBuilder content = new StringBuilder();
        content.append(getString(R.string.chat_export_header_format, peerName,
                lineFormat.format(new Date())));
        List<ChatDatabase.Message> messages = chatDatabase.getMessages(peerId);
        for (ChatDatabase.Message message : messages) {
            if (!message.isAudio() && ChatManager.isTechnicalChatText(message.text)) {
                continue;
            }
            String text = message.isAudio()
                    ? getString(R.string.chat_voice_message)
                    : (message.text == null ? "" : message.text);
            String sender = message.isOutgoing() ? getString(R.string.chat_self) : peerName;
            content.append('[').append(lineFormat.format(new Date(message.timestamp))).append("] ")
                    .append(sender).append(": ").append(text).append('\n');
        }

        File directory = new File(getCacheDir(), "exports");
        if (!directory.exists() && !directory.mkdirs()) {
            Toast.makeText(this, R.string.chat_export_error, Toast.LENGTH_SHORT).show();
            return;
        }
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date());
        File file = new File(directory, "chat_" + safeFileName(peerName) + "_" + timestamp + ".txt");
        try {
            Files.write(file.toPath(), content.toString().getBytes(StandardCharsets.UTF_8));
            Uri uri = FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_SUBJECT,
                    getString(R.string.chat_export_subject_format, peerName));
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.setClipData(ClipData.newRawUri("chat_export", uri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent,
                    getString(R.string.chat_export_share)));
        } catch (Throwable t) {
            Log.w(TAG, "chat export failed", t);
            Toast.makeText(this, R.string.chat_export_error, Toast.LENGTH_SHORT).show();
        }
    }

    private static String safeFileName(String value) {
        if (value == null) {
            return "chat";
        }
        String safe = value.replaceAll("[^\\p{L}\\p{N}_-]+", "_");
        if (safe.length() > 32) {
            safe = safe.substring(0, 32);
        }
        return safe.isEmpty() ? "chat" : safe;
    }

    private void sendCurrent() {
        String text = etInput.getText() == null ? "" : etInput.getText().toString().trim();
        if (TextUtils.isEmpty(text)) {
            return;
        }
        if (TextUtils.isEmpty(peerId)) {
            Toast.makeText(this, R.string.toast_no_peer_selected, Toast.LENGTH_SHORT).show();
            return;
        }
        String target = peerId;
        ChatMessage replyTarget = replyingTo;
        long replyToId = replyTarget == null ? 0 : replyTarget.dbId;
        String replyPreview = replyTarget == null ? "" : replyTarget.text;
        stopTyping();
        Log.i(TAG, "User sent: len=" + (text == null ? 0 : text.length())
                + ", time=" + System.currentTimeMillis());
        long messageId = chatManager.sendTextMessage(text, replyToId, replyPreview);
        if (messageId < 0) {
            return;
        }
        ChatMessage message = new ChatMessage(messageId, target, text, true,
                System.currentTimeMillis(), ChatMessage.STATUS_SENDING,
                replyToId, replyPreview, ChatDatabase.TYPE_TEXT, "");
        adapter.add(message);
        etInput.setText("");
        clearDraft();
        clearReply();
        scrollToBottom();
    }

    // ---------- Файлы ----------

    private void pickFileToSend() {
        if (TextUtils.isEmpty(peerId)) {
            Toast.makeText(this, R.string.toast_no_peer_selected, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(Intent.createChooser(intent, getString(R.string.chat_attach_file)),
                    REQUEST_PICK_FILE);
        } catch (Throwable t) {
            Toast.makeText(this, R.string.chat_export_error, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK_FILE || resultCode != RESULT_OK || data == null) {
            return;
        }
        Uri uri = data.getData();
        if (uri == null) return;
        handlePickedFile(uri);
    }

    private void handlePickedFile(Uri uri) {
        try {
            String name = queryDisplayName(uri);
            long size = querySize(uri);
            if (size > FileMessage.MAX_FILE_BYTES) {
                Toast.makeText(this, R.string.chat_file_too_large, Toast.LENGTH_LONG).show();
                return;
            }
            File dir = new File(getFilesDir(), "outgoing_files");
            if (!dir.exists() && !dir.mkdirs()) {
                Toast.makeText(this, R.string.chat_export_error, Toast.LENGTH_SHORT).show();
                return;
            }
            String safe = FileTransferManager.sanitizeFileName(name);
            File out = new File(dir, System.currentTimeMillis() + "_" + safe);
            try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                 java.io.OutputStream os = new java.io.FileOutputStream(out)) {
                if (in == null) throw new java.io.IOException("no input");
                byte[] buf = new byte[8192];
                int n;
                long total = 0;
                while ((n = in.read(buf)) >= 0) {
                    if (n > 0) {
                        os.write(buf, 0, n);
                        total += n;
                        if (total > FileMessage.MAX_FILE_BYTES) {
                            try { os.close(); } catch (Throwable ignored) {}
                            out.delete();
                            Toast.makeText(this, R.string.chat_file_too_large, Toast.LENGTH_LONG).show();
                            return;
                        }
                    }
                }
                os.flush();
            }
            long messageId = chatManager == null ? -1L : chatManager.sendFile(peerId, out);
            if (messageId < 0) {
                Toast.makeText(this, R.string.chat_send_failed, Toast.LENGTH_SHORT).show();
                return;
            }
            reloadMessages();
            scrollToBottom();
            Toast.makeText(this, R.string.chat_file_sending, Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Log.w(TAG, "file pick failed", t);
            Toast.makeText(this, R.string.chat_export_error, Toast.LENGTH_SHORT).show();
        }
    }

    private String queryDisplayName(Uri uri) {
        String name = "file";
        android.database.Cursor c = null;
        try {
            c = getContentResolver().query(uri,
                    new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String v = c.getString(idx);
                    if (v != null && !v.trim().isEmpty()) name = v.trim();
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) {}
        }
        return name;
    }

    private long querySize(Uri uri) {
        android.database.Cursor c = null;
        try {
            c = getContentResolver().query(uri,
                    new String[]{android.provider.OpenableColumns.SIZE}, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(android.provider.OpenableColumns.SIZE);
                if (idx >= 0 && !c.isNull(idx)) return c.getLong(idx);
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) {}
        }
        return -1L;
    }

    // ---------- Голосовые сообщения ----------

    private void toggleVoiceRecording() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (chatManager != null && chatManager.isRecording()) {
            chatManager.stopVoiceRecordingAndSend();
            return;
        }
        if (TextUtils.isEmpty(peerId)) {
            Toast.makeText(this, R.string.toast_no_peer_selected, Toast.LENGTH_SHORT).show();
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                    REQUEST_MIC_PERMISSION);
            return;
        }
        startVoiceRecording();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_MIC_PERMISSION) {
            return;
        }
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startVoiceRecording();
        } else {
            Toast.makeText(this, R.string.chat_mic_permission_denied, Toast.LENGTH_LONG)
                    .show();
        }
    }

    private void startVoiceRecording() {
        ChatMessage replyTarget = replyingTo;
        long replyToId = replyTarget == null ? 0 : replyTarget.dbId;
        String replyPreview = replyTarget == null ? "" : replyTarget.text;
        if (chatManager == null
                || !chatManager.startVoiceRecording(replyToId, replyPreview)) {
            Toast.makeText(this, R.string.chat_mic_permission_denied,
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void updateMicButton(boolean recording) {
        if (btnMic == null) {
            return;
        }
        btnMic.setImageResource(recording ? R.drawable.ic_voice_stop : R.drawable.ic_mic);
        btnMic.setImageTintList(recording
                ? ColorStateList.valueOf(Color.parseColor("#FF5252"))
                : null);
    }

    // ---------- Воспроизведение голосовых ----------

    private void onAudioPlayClick(ChatMessage message) {
        if (message == null || isFinishing() || chatManager == null) {
            return;
        }
        chatManager.toggleVoicePlayback(message.dbId, message.audioPath);
    }

    private void openFileMessage(ChatMessage message) {
        if (message == null || isFinishing()) return;
        if (message.outgoing && message.sendStatus == ChatMessage.STATUS_FAILED) {
            showFailedMessageDialog(message);
            return;
        }
        String path = message.filePath;
        if (TextUtils.isEmpty(path)) {
            Toast.makeText(this, R.string.chat_export_error, Toast.LENGTH_SHORT).show();
            return;
        }
        File f = new File(path);
        if (!f.exists()) {
            Toast.makeText(this, R.string.chat_export_error, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            String mime = message.fileMime == null || message.fileMime.isEmpty()
                    ? "*/*" : message.fileMime;
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mime);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, getString(R.string.chat_file_open)));
        } catch (Throwable t) {
            Toast.makeText(this, R.string.chat_export_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void stopAudioPlayback() {
        if (chatManager != null) {
            chatManager.stopAudioPlayback();
        }
    }

    // ---------- ChatManager callbacks ----------

    @Override
    public void onMessageStatusChanged(long messageId, int status) {
        runOnUiThread(() -> {
            if (adapter == null) {
                return;
            }
            int position = adapter.findPositionByDbId(messageId);
            if (position >= 0) {
                adapter.updateStatus(adapter.getItem(position), status);
            }
        });
    }

    @Override
    public void onReadReceipt(String from, long upTo) {
        String sender = from == null ? "" : from;
        runOnUiThread(() -> {
            if (!active || !sender.equals(peerId)) {
                return;
            }
            reloadMessages();
        });
    }

    @Override
    public void onIncomingMessage(String from, String text, String replyPreview) {
        String sender = from == null ? "" : from;
        runOnUiThread(() -> {
            if (!active) {
                return;
            }
            if (TextUtils.isEmpty(peerId) && !TextUtils.isEmpty(sender)) {
                peerId = sender;
                activePeerId = peerId;
                renderPeerLabel();
                setHeaderStatus(getString(R.string.chat_status_online));
                updateAvatar();
                reloadMessages();
                scrollToBottom();
            } else if (!TextUtils.isEmpty(sender) && sender.equals(peerId)) {
                typingHandler.removeCallbacks(clearPeerTyping);
                peerTyping = false;
                setHeaderStatus(getString(R.string.chat_status_online));
                markChatRead();
                reloadMessages();
                scrollToBottom();
            } else if (!TextUtils.isEmpty(sender)) {
                Toast.makeText(this, getString(R.string.toast_message_from_format,
                        irohNode.getPeerDisplayName(sender)), Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override
    public void onTypingChanged(String from, boolean typing) {
        if (typing) {
            onPeerTypingStart(from);
        } else {
            onPeerTypingStop(from);
        }
    }

    @Override
    public void onVoiceRecordingChanged(boolean recording) {
        updateMicButton(recording);
    }

    @Override
    public void onVoiceSendResult(long messageId, String audioPath, long replyToId,
                                  String replyPreview, int result) {
        runOnUiThread(() -> {
            if (result != ChatManager.VOICE_RESULT_OK || messageId < 0) {
                Toast.makeText(this, R.string.chat_voice_too_short,
                        Toast.LENGTH_SHORT).show();
                return;
            }
            ChatMessage message = new ChatMessage(messageId, peerId, "", true,
                    System.currentTimeMillis(), ChatMessage.STATUS_SENDING,
                    replyToId, replyPreview, ChatDatabase.TYPE_AUDIO, audioPath);
            if (adapter != null) {
                adapter.add(message);
            }
            clearReply();
            scrollToBottom();
        });
    }

    @Override
    public void onAudioPlaybackChanged(long messageId, boolean playing) {
        if (adapter != null) {
            adapter.setPlaying(playing ? messageId : -1L);
        }
    }

    private void reloadMessages() {
        if (adapter == null) {
            return;
        }
        adapter.setMessages(loadHistory(peerId));
        maybeShowSwipeHint();
    }

    private void markChatRead() {
        if (chatManager != null) {
            chatManager.markChatRead();
        }
    }

    private void scrollToBottom() {
        if (adapter != null && adapter.getItemCount() > 0) {
            recyclerMessages.scrollToPosition(adapter.getItemCount() - 1);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        activePeerId = peerId == null ? "" : peerId;
        active = true;
        markChatRead();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reloadMessages();
        scrollToBottom();
        updateTitle();
    }

    @Override
    protected void onStop() {
        stopTyping();
        stopTypingAnimation();
        String currentPeer = peerId == null ? "" : peerId;
        if (currentPeer.equals(activePeerId)) {
            active = false;
            activePeerId = "";
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        stopTyping();
        stopTypingAnimation();
        profileHandler.removeCallbacksAndMessages(null);
        typingHandler.removeCallbacksAndMessages(null);
        if (chatManager != null) {
            chatManager.detach();
        }
        irohNode.removeOnProfileListener(profileListener);
        super.onDestroy();
    }

    // ---------- Message model + adapter ----------

    static final class ChatMessage {
        static final int STATUS_SENDING = ChatDatabase.STATUS_SENDING;
        static final int STATUS_DELIVERED = ChatDatabase.STATUS_DELIVERED;
        static final int STATUS_FAILED = ChatDatabase.STATUS_FAILED;
        static final int STATUS_READ = ChatDatabase.STATUS_READ;

        final long dbId;
        final String peerId;
        final String text;
        final boolean outgoing;
        final long timestamp;
        final long replyToId;
        final String replyPreview;
        final String messageType;
        final String audioPath;
        final String filePath;
        final long fileSize;
        final String fileMime;
        final String fileMsgId;
        int sendStatus;

        ChatMessage(long dbId, String peerId, String text, boolean outgoing, long timestamp,
                    int sendStatus, long replyToId, String replyPreview,
                    String messageType, String audioPath) {
            this(dbId, peerId, text, outgoing, timestamp, sendStatus, replyToId, replyPreview,
                    messageType, audioPath, "", 0L, "", "");
        }

        ChatMessage(long dbId, String peerId, String text, boolean outgoing, long timestamp,
                    int sendStatus, long replyToId, String replyPreview,
                    String messageType, String audioPath,
                    String filePath, long fileSize, String fileMime, String fileMsgId) {
            this.dbId = dbId;
            this.peerId = peerId;
            this.text = text;
            this.outgoing = outgoing;
            this.timestamp = timestamp;
            this.sendStatus = sendStatus;
            this.replyToId = replyToId;
            this.replyPreview = replyPreview == null ? "" : replyPreview;
            if (ChatDatabase.TYPE_AUDIO.equals(messageType)) {
                this.messageType = ChatDatabase.TYPE_AUDIO;
            } else if (ChatDatabase.TYPE_FILE.equals(messageType)) {
                this.messageType = ChatDatabase.TYPE_FILE;
            } else {
                this.messageType = ChatDatabase.TYPE_TEXT;
            }
            this.audioPath = audioPath == null ? "" : audioPath;
            this.filePath = filePath == null ? "" : filePath;
            this.fileSize = Math.max(0L, fileSize);
            this.fileMime = fileMime == null ? "" : fileMime;
            this.fileMsgId = fileMsgId == null ? "" : fileMsgId;
        }

        boolean isAudio() {
            return ChatDatabase.TYPE_AUDIO.equals(messageType);
        }

        boolean isFile() {
            return ChatDatabase.TYPE_FILE.equals(messageType);
        }
    }

    private static final class MessageAdapter extends RecyclerView.Adapter<MessageAdapter.VH> {

        private final SimpleDateFormat timeFormat =
                new SimpleDateFormat("HH:mm", Locale.getDefault());

        private final List<ChatMessage> messages = new ArrayList<>();
        private final String peerId;
        private final Bitmap ownAvatar;
        private final AddressClickListener addressClickListener;
        private final QuoteClickListener quoteClickListener;
        private final MessageLongClickListener messageLongClickListener;
        private final AudioPlayClickListener audioPlayClickListener;
        private final FailedMessageClickListener failedMessageClickListener;
        private final FileOpenClickListener fileOpenClickListener;
        private long playingDbId = -1L;

        MessageAdapter(String peerId, Bitmap ownAvatar, List<ChatMessage> initialMessages,
                       AddressClickListener addressClickListener,
                       QuoteClickListener quoteClickListener,
                       MessageLongClickListener messageLongClickListener,
                       AudioPlayClickListener audioPlayClickListener,
                       FailedMessageClickListener failedMessageClickListener,
                       FileOpenClickListener fileOpenClickListener) {
            this.peerId = peerId;
            this.ownAvatar = ownAvatar;
            this.addressClickListener = addressClickListener;
            this.quoteClickListener = quoteClickListener;
            this.messageLongClickListener = messageLongClickListener;
            this.audioPlayClickListener = audioPlayClickListener;
            this.failedMessageClickListener = failedMessageClickListener;
            this.fileOpenClickListener = fileOpenClickListener;
            if (initialMessages != null) {
                messages.addAll(initialMessages);
            }
        }

        ChatMessage getItem(int position) {
            if (position < 0 || position >= messages.size()) {
                return null;
            }
            return messages.get(position);
        }

        int findPositionByDbId(long dbId) {
            if (dbId <= 0) {
                return -1;
            }
            for (int i = 0; i < messages.size(); i++) {
                if (messages.get(i).dbId == dbId) {
                    return i;
                }
            }
            return -1;
        }

        int findPositionByText(String text) {
            if (TextUtils.isEmpty(text)) {
                return -1;
            }
            for (int i = messages.size() - 1; i >= 0; i--) {
                if (text.equals(messages.get(i).text)) {
                    return i;
                }
            }
            return -1;
        }

        void add(ChatMessage msg) {
            messages.add(msg);
            notifyItemInserted(messages.size() - 1);
        }

        void updateStatus(ChatMessage msg, int status) {
            msg.sendStatus = status;
            for (int i = 0; i < messages.size(); i++) {
                ChatMessage current = messages.get(i);
                if (current == msg || (msg.dbId >= 0 && current.dbId == msg.dbId)) {
                    current.sendStatus = status;
                    notifyItemChanged(i);
                    return;
                }
            }
        }

        void setMessages(List<ChatMessage> newMessages) {
            messages.clear();
            if (newMessages != null) {
                messages.addAll(newMessages);
            }
            notifyDataSetChanged();
        }

        void setPlaying(long dbId) {
            int oldPosition = findPositionByDbId(playingDbId);
            playingDbId = dbId;
            if (oldPosition >= 0) {
                notifyItemChanged(oldPosition);
            }
            int newPosition = findPositionByDbId(dbId);
            if (newPosition >= 0) {
                notifyItemChanged(newPosition);
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_chat_message, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            ChatMessage msg = messages.get(position);
            bindReply(holder, msg);
            bindContent(holder, msg);
            String meta = (msg.outgoing
                    ? holder.itemView.getContext().getString(R.string.chat_self)
                    : holder.itemView.getContext().getString(R.string.chat_peer)) + " · "
                    + timeFormat.format(new Date(msg.timestamp));
            holder.meta.setText(meta);
            holder.bubble.setBackgroundResource(msg.outgoing
                    ? R.drawable.bg_chat_bubble_out
                    : R.drawable.bg_chat_bubble_in);
            LinearLayout row = holder.row;
            row.setGravity(msg.outgoing ? Gravity.END : Gravity.START);
            bindStatus(holder, msg);
            if (msg.outgoing && ownAvatar != null) {
                holder.avatar.setVisibility(View.VISIBLE);
                holder.avatar.setImageBitmap(ownAvatar);
            } else {
                holder.avatar.setVisibility(View.GONE);
            }
            holder.itemView.setOnLongClickListener(v -> {
                if (messageLongClickListener != null) {
                    messageLongClickListener.onMessageLongClick(msg);
                }
                return true;
            });
            holder.itemView.setOnClickListener(v -> {
                if (msg.sendStatus == ChatMessage.STATUS_FAILED
                        && failedMessageClickListener != null) {
                    failedMessageClickListener.onFailedMessageClick(msg);
                }
            });
        }

        private void bindContent(VH holder, ChatMessage msg) {
            if (msg.isAudio()) {
                holder.text.setVisibility(View.GONE);
                holder.audioContainer.setVisibility(View.VISIBLE);
                holder.fileContainer.setVisibility(View.GONE);
                holder.audioPlay.setImageResource(
                        msg.dbId == playingDbId ? R.drawable.ic_voice_stop
                                : R.drawable.ic_audio_play);
                holder.audioPlay.setOnClickListener(v -> {
                    if (audioPlayClickListener != null) {
                        audioPlayClickListener.onAudioPlayClick(msg);
                    }
                });
                return;
            }
            if (msg.isFile()) {
                holder.text.setVisibility(View.GONE);
                holder.audioContainer.setVisibility(View.GONE);
                holder.fileContainer.setVisibility(View.VISIBLE);
                String name = TextUtils.isEmpty(msg.text)
                        ? holder.itemView.getContext().getString(R.string.chat_file)
                        : msg.text;
                holder.fileName.setText(name);
                holder.fileSize.setText(formatSize(msg.fileSize));
                boolean sending = msg.outgoing && msg.sendStatus == ChatMessage.STATUS_SENDING;
                boolean failed = msg.outgoing && msg.sendStatus == ChatMessage.STATUS_FAILED;
                holder.fileProgress.setVisibility(sending ? View.VISIBLE : View.GONE);
                if (failed) {
                    holder.fileOpen.setText(R.string.chat_send_failed);
                    holder.fileOpen.setVisibility(View.VISIBLE);
                } else if (sending) {
                    holder.fileOpen.setText(R.string.chat_file_sending);
                    holder.fileOpen.setVisibility(View.VISIBLE);
                } else {
                    holder.fileOpen.setText(R.string.chat_file_open);
                    holder.fileOpen.setVisibility(View.VISIBLE);
                }
                holder.fileOpen.setOnClickListener(v -> {
                    if (fileOpenClickListener != null && !sending) {
                        fileOpenClickListener.onFileOpenClick(msg);
                    }
                });
                holder.fileContainer.setOnClickListener(v -> {
                    if (fileOpenClickListener != null && !sending) {
                        fileOpenClickListener.onFileOpenClick(msg);
                    }
                });
                return;
            }
            holder.text.setVisibility(View.VISIBLE);
            holder.audioContainer.setVisibility(View.GONE);
            holder.fileContainer.setVisibility(View.GONE);
            holder.audioPlay.setOnClickListener(null);
            holder.text.setText(linkifyAddresses(holder.itemView.getContext(), msg.text,
                    msg.outgoing));
            holder.text.setMovementMethod(LinkMovementMethod.getInstance());
        }

        private static String formatSize(long bytes) {
            if (bytes <= 0) return "";
            if (bytes < 1024) return bytes + " B";
            if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024f);
            return String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f));
        }

        private void bindReply(VH holder, ChatMessage msg) {
            boolean hasReply = msg.replyToId > 0 || !TextUtils.isEmpty(msg.replyPreview);
            holder.replyContainer.setVisibility(hasReply ? View.VISIBLE : View.GONE);
            if (!hasReply) {
                holder.replyText.setText("");
                holder.replyContainer.setOnClickListener(null);
                return;
            }
            ChatMessage target = findReplyTarget(msg);
            String preview = target != null && !TextUtils.isEmpty(target.text)
                    ? target.text
                    : msg.replyPreview;
            if (TextUtils.isEmpty(preview)) {
                preview = holder.itemView.getContext().getString(R.string.chat_reply_empty);
            }
            holder.replyText.setText(preview.trim().replace('\n', ' '));
            final long targetId = target == null ? 0 : target.dbId;
            final String targetPreview = preview;
            holder.replyContainer.setOnClickListener(v -> {
                if (quoteClickListener != null) {
                    quoteClickListener.onQuoteClick(targetId, targetPreview);
                }
            });
        }

        private ChatMessage findReplyTarget(ChatMessage msg) {
            ChatMessage byId = findById(msg.replyToId);
            if (byId != null && (TextUtils.isEmpty(msg.replyPreview)
                    || msg.replyPreview.equals(byId.text))) {
                return byId;
            }
            return findByText(msg.replyPreview);
        }

        private ChatMessage findById(long dbId) {
            int position = findPositionByDbId(dbId);
            return position < 0 ? null : messages.get(position);
        }

        private ChatMessage findByText(String text) {
            int position = findPositionByText(text);
            return position < 0 ? null : messages.get(position);
        }

        private CharSequence linkifyAddresses(Context context, String text, boolean outgoing) {
            if (TextUtils.isEmpty(text)) {
                return "";
            }
            SpannableString spannable = new SpannableString(text);
            Matcher matcher = WALLET_ADDRESS_PATTERN.matcher(text);
            final int linkColor = outgoing
                    ? Color.WHITE
                    : ContextCompat.getColor(context, R.color.accent_purple);
            while (matcher.find()) {
                final String address = matcher.group();
                int start = matcher.start();
                int end = matcher.end();
                spannable.setSpan(new ForegroundColorSpan(linkColor), start, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                spannable.setSpan(new UnderlineSpan(), start, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                spannable.setSpan(new ClickableSpan() {
                    @Override
                    public void onClick(View widget) {
                        if (addressClickListener != null) {
                            addressClickListener.onAddressClick(address);
                        }
                    }

                    @Override
                    public void updateDrawState(TextPaint ds) {
                        ds.setColor(linkColor);
                        ds.setUnderlineText(true);
                    }
                }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return spannable;
        }

        private void bindStatus(VH holder, ChatMessage msg) {
            if (!msg.outgoing) {
                holder.status.setVisibility(View.GONE);
                return;
            }
            holder.status.setVisibility(View.VISIBLE);
            int color;
            int icon;
            int description;
            if (msg.sendStatus == ChatMessage.STATUS_FAILED) {
                icon = R.drawable.ic_error;
                color = Color.parseColor("#FCA5A5");
                description = R.string.chat_send_failed;
            } else if (msg.sendStatus == ChatMessage.STATUS_READ) {
                icon = R.drawable.ic_done_all;
                color = ContextCompat.getColor(
                        holder.itemView.getContext(), R.color.accent_cyan);
                description = R.string.chat_status_read;
            } else if (msg.sendStatus == ChatMessage.STATUS_DELIVERED) {
                icon = R.drawable.ic_check;
                color = Color.WHITE;
                description = R.string.chat_delivered;
            } else {
                icon = R.drawable.ic_timer;
                color = Color.parseColor("#B3FFFFFF");
                description = R.string.chat_sending;
            }
            holder.status.setImageResource(icon);
            holder.status.setImageTintList(ColorStateList.valueOf(color));
            holder.status.setContentDescription(
                    holder.itemView.getContext().getString(description));
        }

        @Override
        public int getItemCount() {
            return messages.size();
        }

        static final class VH extends RecyclerView.ViewHolder {
            final LinearLayout row;
            final LinearLayout replyContainer;
            final LinearLayout bubble;
            final TextView replyText;
            final TextView text;
            final LinearLayout audioContainer;
            final ImageView audioPlay;
            final TextView audioLabel;
            final LinearLayout fileContainer;
            final TextView fileName;
            final TextView fileSize;
            final TextView fileOpen;
            final android.widget.ProgressBar fileProgress;
            final TextView meta;
            final ImageView avatar;
            final ImageView status;

            VH(@NonNull View itemView) {
                super(itemView);
                row = (LinearLayout) itemView;
                replyContainer = itemView.findViewById(R.id.ll_msg_reply);
                bubble = itemView.findViewById(R.id.ll_msg_bubble);
                replyText = itemView.findViewById(R.id.tv_msg_reply_text);
                text = itemView.findViewById(R.id.tv_msg_text);
                audioContainer = itemView.findViewById(R.id.ll_msg_audio);
                audioPlay = itemView.findViewById(R.id.btn_msg_audio_play);
                audioLabel = itemView.findViewById(R.id.tv_msg_audio_label);
                fileContainer = itemView.findViewById(R.id.ll_msg_file);
                fileName = itemView.findViewById(R.id.tv_msg_file_name);
                fileSize = itemView.findViewById(R.id.tv_msg_file_size);
                fileOpen = itemView.findViewById(R.id.btn_msg_file_open);
                fileProgress = itemView.findViewById(R.id.pb_msg_file);
                meta = itemView.findViewById(R.id.tv_msg_meta);
                avatar = itemView.findViewById(R.id.iv_msg_avatar);
                status = itemView.findViewById(R.id.iv_msg_status);
            }
        }
    }
}
