package com.triger.poc;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class GroupChatActivity extends AppCompatActivity {

    public static final String EXTRA_GROUP_ID = "group_id";
    public static final String EXTRA_GROUP_NAME = "group_name";

    private static final int REQ_PICK_FILE = 1001;

    private static volatile String activeGroupId = "";

    public static boolean isActiveFor(String groupId) {
        return groupId != null && groupId.equals(activeGroupId);
    }

    private String groupId = "";
    private String selfId = "";
    private ChatDatabase chatDb;
    private GroupManager groupManager;
    private MsgAdapter adapter;
    private RecyclerView rv;
    private View emptyView;
    private EditText etInput;

    private final GroupManager.GroupMessageListener messageListener = (gid, message) -> {
        if (gid == null || !gid.equals(groupId)) return;
        runOnUiThread(() -> {
            if (message != null) {
                adapter.add(message);
                rv.scrollToPosition(Math.max(0, adapter.getItemCount() - 1));
                updateEmpty();
            }
        });
    };

    private final GroupManager.GroupFileListener fileListener = new GroupManager.GroupFileListener() {
        @Override
        public void onFileOffer(String gid, ChatDatabase.GroupMessage message) {
            // Новый оффер уже приходит через GroupMessageListener (onGroupMessage).
        }

        @Override
        public void onFileProgress(String gid, String msgId, long bytesDone, long totalBytes) {
            if (!groupId.equals(gid)) return;
            runOnUiThread(() -> adapter.setProgress(msgId, bytesDone, totalBytes));
        }

        @Override
        public void onFileDownloaded(String gid, String msgId, String filePath) {
            if (!groupId.equals(gid)) return;
            runOnUiThread(() -> {
                adapter.clearProgress(msgId);
                loadHistory();
            });
        }

        @Override
        public void onFileError(String gid, String msgId, int errorCode) {
            if (!groupId.equals(gid)) return;
            runOnUiThread(() -> {
                adapter.clearProgress(msgId);
                int res = errorCode == GroupManager.FILE_ERROR_OFFLINE
                        ? R.string.group_file_sender_offline : R.string.group_file_error;
                Toast.makeText(GroupChatActivity.this, res, Toast.LENGTH_LONG).show();
            });
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LanguageActivity.wrap(newBase));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        setTheme(SettingsActivity.themeRes(this));
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_group_chat);

        groupId = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_GROUP_ID);
        String name = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_GROUP_NAME);
        if (groupId == null) groupId = "";
        if (TextUtils.isEmpty(name)) name = groupId;
        try {
            selfId = IrohNode.getInstance().getEndpointId();
        } catch (Throwable ignored) {
            selfId = "";
        }
        if (selfId == null) selfId = "";

        chatDb = ChatDatabase.getInstance(this);
        groupManager = GroupManager.getInstance(this);

        TextView title = findViewById(R.id.tv_group_title);
        title.setText(name);
        findViewById(R.id.btn_group_back).setOnClickListener(v -> finish());
        ImageButton btnMembers = findViewById(R.id.btn_group_members);
        if (btnMembers != null) btnMembers.setOnClickListener(v -> showMembersDialog());
        View btnAttach = findViewById(R.id.btn_group_attach);
        if (btnAttach != null) btnAttach.setOnClickListener(v -> pickFileToSend());

        rv = findViewById(R.id.rv_group_messages);
        emptyView = findViewById(R.id.tv_group_empty);
        etInput = findViewById(R.id.et_group_input);
        View btnSend = findViewById(R.id.btn_group_send);

        adapter = new MsgAdapter(selfId, this::onFileAction);
        LinearLayoutManager lm = new LinearLayoutManager(this);
        lm.setStackFromEnd(true);
        rv.setLayoutManager(lm);
        rv.setAdapter(adapter);

        btnSend.setOnClickListener(v -> sendCurrent());
        etInput.setOnEditorActionListener((v, actionId, event) -> {
            sendCurrent();
            return true;
        });

        loadHistory();
        groupManager.setListener(messageListener);
        groupManager.setFileListener(fileListener);
        // ensure subscribed
        Group g = chatDb.getGroupById(groupId);
        if (g != null) {
            groupManager.subscribeGroup(g);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activeGroupId = groupId;
        UnreadCounter.getInstance(this).clear(groupKey(groupId));
    }

    @Override
    protected void onPause() {
        if (groupId.equals(activeGroupId)) activeGroupId = "";
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (groupId.equals(activeGroupId)) activeGroupId = "";
        super.onDestroy();
        groupManager.setFileListener(null);
        groupManager.setListener(null);
    }

    static String groupKey(String groupId) {
        return "group:" + (groupId == null ? "" : groupId);
    }

    private void showMembersDialog() {
        if (chatDb == null) return;
        List<String> members = chatDb.getGroupMemberIds(groupId);
        String self = "";
        try { self = IrohNode.getInstance().getEndpointId(); } catch (Throwable ignored) {}
        if (self == null) self = "";
        self = self.trim();
        boolean hasSelf = false;
        List<String> display = new ArrayList<>();
        for (String m : members) {
            if (m == null || m.trim().isEmpty()) continue;
            String t = m.trim();
            if (ChatDatabase.SENDER_SELF.equals(t) || (!self.isEmpty() && t.equals(self))) {
                if (!hasSelf) {
                    display.add(getString(R.string.group_member_you) + (self.isEmpty() ? "" : " (" + shortId(self) + ")"));
                    hasSelf = true;
                }
            } else {
                display.add(shortId(t));
            }
        }
        if (!hasSelf) {
            display.add(0, getString(R.string.group_member_you) + (self.isEmpty() ? "" : " (" + shortId(self) + ")"));
        }
        String title = getString(R.string.group_members) + " (" + display.size() + ")";
        if (display.isEmpty()) {
            Toast.makeText(this, R.string.group_no_members, Toast.LENGTH_SHORT).show();
            return;
        }
        CharSequence[] items = display.toArray(new CharSequence[0]);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(items, null)
                .setPositiveButton(R.string.action_close, null)
                .show();
    }

    private static String shortId(String id) {
        if (id == null) return "";
        String t = id.trim();
        return t.length() <= 12 ? t : t.substring(0, 6) + "…" + t.substring(t.length() - 4);
    }

    private void loadHistory() {
        if (chatDb == null) return;
        List<ChatDatabase.GroupMessage> msgs = chatDb.getGroupMessages(groupId, 0);
        adapter.setItems(msgs);
        if (adapter.getItemCount() > 0) {
            rv.scrollToPosition(adapter.getItemCount() - 1);
        }
        updateEmpty();
    }

    private void sendCurrent() {
        String text = etInput.getText() == null ? "" : etInput.getText().toString().trim();
        if (TextUtils.isEmpty(text) || groupId.isEmpty()) return;
        long rowId = groupManager.sendGroupMessage(groupId, text);
        if (rowId > 0) {
            etInput.setText("");
            loadHistory();
        }
    }

    private void updateEmpty() {
        boolean empty = adapter.getItemCount() == 0;
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
    }

    private void pickFileToSend() {
        if (groupId.isEmpty()) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(Intent.createChooser(intent, getString(R.string.group_attach_file)),
                    REQ_PICK_FILE);
        } catch (Throwable t) {
            Toast.makeText(this, R.string.group_file_error, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_FILE && resultCode == RESULT_OK && data != null) {
            handlePickedFile(data.getData());
        }
    }

    private void handlePickedFile(Uri uri) {
        if (uri == null || groupId.isEmpty()) return;
        try {
            long size = -1L;
            String name = "file";
            try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    int si = c.getColumnIndex(OpenableColumns.SIZE);
                    if (ni >= 0) {
                        String n = c.getString(ni);
                        if (n != null && !n.trim().isEmpty()) name = n;
                    }
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si);
                }
            }
            if (size > FileMessage.MAX_FILE_BYTES) {
                Toast.makeText(this, R.string.group_file_too_large, Toast.LENGTH_LONG).show();
                return;
            }
            File dir = new File(getFilesDir(), "outgoing_files");
            if (!dir.exists() && !dir.mkdirs()) {
                Toast.makeText(this, R.string.group_file_error, Toast.LENGTH_SHORT).show();
                return;
            }
            String safe = FileTransferManager.sanitizeFileName(name);
            File out = new File(dir, System.currentTimeMillis() + "_" + safe);
            long copied = 0L;
            try (InputStream in = getContentResolver().openInputStream(uri);
                 OutputStream os = new FileOutputStream(out)) {
                if (in == null) throw new java.io.IOException("no stream");
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    copied += n;
                    if (copied > FileMessage.MAX_FILE_BYTES) {
                        try { out.delete(); } catch (Throwable ignored) {}
                        Toast.makeText(this, R.string.group_file_too_large, Toast.LENGTH_LONG).show();
                        return;
                    }
                    os.write(buffer, 0, n);
                }
                os.flush();
            }
            if (copied <= 0L) {
                try { out.delete(); } catch (Throwable ignored) {}
                Toast.makeText(this, R.string.group_file_error, Toast.LENGTH_SHORT).show();
                return;
            }
            long rowId = groupManager.sendFileOffer(groupId, out);
            if (rowId > 0) {
                loadHistory();
            } else {
                Toast.makeText(this, R.string.group_file_too_large, Toast.LENGTH_LONG).show();
            }
        } catch (Throwable t) {
            Toast.makeText(this, R.string.group_file_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void onFileAction(ChatDatabase.GroupMessage message) {
        if (message == null) return;
        if (message.filePath != null && !message.filePath.isEmpty()) {
            File f = new File(message.filePath);
            if (f.isFile()) {
                openFileMessage(message);
                return;
            }
        }
        boolean out = message.isOutgoing()
                || (!selfId.isEmpty() && selfId.equals(message.senderId));
        if (out) {
            Toast.makeText(this, R.string.group_file_error, Toast.LENGTH_SHORT).show();
            return;
        }
        groupManager.downloadFile(message.groupId, message.fileMsgId, message.senderId);
    }

    private void openFileMessage(ChatDatabase.GroupMessage message) {
        if (message == null) return;
        String path = message.filePath;
        if (TextUtils.isEmpty(path)) {
            Toast.makeText(this, R.string.group_file_error, Toast.LENGTH_SHORT).show();
            return;
        }
        File f = new File(path);
        if (!f.isFile()) {
            Toast.makeText(this, R.string.group_file_error, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", f);
            String mime = message.fileMime == null || message.fileMime.isEmpty()
                    ? "*/*" : message.fileMime;
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mime);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, getString(R.string.group_file_open)));
        } catch (Throwable t) {
            Toast.makeText(this, R.string.group_file_error, Toast.LENGTH_SHORT).show();
        }
    }

    private interface FileActionListener {
        void onFileAction(ChatDatabase.GroupMessage message);
    }

    private static final class MsgAdapter extends RecyclerView.Adapter<MsgAdapter.VH> {
        private final List<ChatDatabase.GroupMessage> items = new ArrayList<>();
        private final Map<String, long[]> progress = new HashMap<>();
        private final SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
        private final String selfId;
        private final FileActionListener fileActionListener;

        MsgAdapter(String selfId, FileActionListener fileActionListener) {
            this.selfId = selfId == null ? "" : selfId;
            this.fileActionListener = fileActionListener;
        }

        void setItems(List<ChatDatabase.GroupMessage> msgs) {
            items.clear();
            if (msgs != null) items.addAll(msgs);
            notifyDataSetChanged();
        }

        void add(ChatDatabase.GroupMessage m) {
            items.add(m);
            notifyItemInserted(items.size() - 1);
        }

        void setProgress(String msgId, long done, long total) {
            if (msgId == null) return;
            progress.put(msgId, new long[]{Math.max(0L, done), Math.max(0L, total)});
            notifyDataSetChanged();
        }

        void clearProgress(String msgId) {
            if (msgId == null) return;
            if (progress.remove(msgId) != null) {
                notifyDataSetChanged();
            }
        }

        private boolean isOutgoing(ChatDatabase.GroupMessage m) {
            return m.isOutgoing() || (!selfId.isEmpty() && selfId.equals(m.senderId));
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_group_message, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            ChatDatabase.GroupMessage m = items.get(position);
            boolean out = isOutgoing(m);
            h.sender.setText(out ? h.itemView.getContext().getString(R.string.group_member_you)
                    : shortId(m.senderId));
            h.time.setText(fmt.format(new Date(m.timestamp)));

            if (m.isFile()) {
                h.text.setVisibility(View.GONE);
                h.file.setVisibility(View.VISIBLE);
                h.file.setBackgroundResource(out
                        ? R.drawable.bg_chat_bubble_out : R.drawable.bg_chat_bubble_in);
                String name = m.text == null ? "" : m.text;
                if (name.trim().isEmpty()) name = h.itemView.getContext().getString(R.string.group_file);
                h.fileName.setText(name);
                h.fileSize.setText(formatSize(m.fileSize));

                boolean hasFile = m.filePath != null && !m.filePath.isEmpty()
                        && new File(m.filePath).isFile();
                long[] p = progress.get(m.fileMsgId);
                boolean downloading = p != null && !hasFile;
                if (downloading) {
                    h.fileProgress.setVisibility(View.VISIBLE);
                    int pct = p[1] > 0 ? (int) (p[0] * 100L / p[1]) : 0;
                    h.fileProgress.setProgress(pct);
                    h.fileAction.setText(h.itemView.getContext().getString(
                            R.string.group_file_downloading) + " " + pct + "%");
                    h.fileAction.setEnabled(false);
                    h.fileAction.setOnClickListener(null);
                } else {
                    h.fileProgress.setVisibility(View.GONE);
                    if (hasFile) {
                        h.fileAction.setText(out
                                ? R.string.group_file_sent : R.string.group_file_open);
                        h.fileAction.setEnabled(true);
                        h.fileAction.setOnClickListener(v -> {
                            if (fileActionListener != null) fileActionListener.onFileAction(m);
                        });
                    } else if (out) {
                        h.fileAction.setText(R.string.group_file_sent);
                        h.fileAction.setEnabled(false);
                        h.fileAction.setOnClickListener(null);
                    } else {
                        h.fileAction.setText(R.string.group_file_download);
                        h.fileAction.setEnabled(true);
                        h.fileAction.setOnClickListener(v -> {
                            if (fileActionListener != null) fileActionListener.onFileAction(m);
                        });
                    }
                }
                h.file.setOnClickListener(v -> {
                    if (hasFile && fileActionListener != null) fileActionListener.onFileAction(m);
                });
            } else {
                h.file.setVisibility(View.GONE);
                h.text.setVisibility(View.VISIBLE);
                h.text.setText(m.text == null ? "" : m.text);
                h.text.setBackgroundResource(out
                        ? R.drawable.bg_chat_bubble_out : R.drawable.bg_chat_bubble_in);
            }
        }

        private static String formatSize(long bytes) {
            if (bytes < 1024L) return bytes + " B";
            if (bytes < 1024L * 1024L) {
                return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
            }
            return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        }

        @Override
        public int getItemCount() { return items.size(); }

        static String shortId(String id) {
            if (id == null) return "";
            String t = id.trim();
            return t.length() <= 10 ? t : t.substring(0, 6) + "…" + t.substring(t.length() - 4);
        }

        static final class VH extends RecyclerView.ViewHolder {
            final View root;
            final TextView sender;
            final TextView text;
            final TextView time;
            final View file;
            final TextView fileName;
            final TextView fileSize;
            final TextView fileAction;
            final ProgressBar fileProgress;
            VH(@NonNull View itemView) {
                super(itemView);
                root = itemView.findViewById(R.id.ll_group_msg_root);
                sender = itemView.findViewById(R.id.tv_group_sender);
                text = itemView.findViewById(R.id.tv_group_text);
                time = itemView.findViewById(R.id.tv_group_time);
                file = itemView.findViewById(R.id.ll_group_msg_file);
                fileName = itemView.findViewById(R.id.tv_group_file_name);
                fileSize = itemView.findViewById(R.id.tv_group_file_size);
                fileAction = itemView.findViewById(R.id.btn_group_file_action);
                fileProgress = itemView.findViewById(R.id.pb_group_file);
            }
        }
    }
}
