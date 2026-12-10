package com.triger.poc;

import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class GroupChatActivity extends AppCompatActivity {

    public static final String EXTRA_GROUP_ID = "group_id";
    public static final String EXTRA_GROUP_NAME = "group_name";

    private static volatile String activeGroupId = "";

    public static boolean isActiveFor(String groupId) {
        return groupId != null && groupId.equals(activeGroupId);
    }

    private String groupId = "";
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

        chatDb = ChatDatabase.getInstance(this);
        groupManager = GroupManager.getInstance(this);

        TextView title = findViewById(R.id.tv_group_title);
        title.setText(name);
        findViewById(R.id.btn_group_back).setOnClickListener(v -> finish());
        ImageButton btnMembers = findViewById(R.id.btn_group_members);
        if (btnMembers != null) btnMembers.setOnClickListener(v -> showMembersDialog());

        rv = findViewById(R.id.rv_group_messages);
        emptyView = findViewById(R.id.tv_group_empty);
        etInput = findViewById(R.id.et_group_input);
        View btnSend = findViewById(R.id.btn_group_send);

        adapter = new MsgAdapter();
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
            // добавим из БД/локально
            List<ChatDatabase.GroupMessage> msgs = chatDb.getGroupMessages(groupId, 0);
            adapter.setItems(msgs);
            rv.scrollToPosition(Math.max(0, adapter.getItemCount() - 1));
            updateEmpty();
        }
    }

    private void updateEmpty() {
        boolean empty = adapter.getItemCount() == 0;
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
    }

    private static final class MsgAdapter extends RecyclerView.Adapter<MsgAdapter.VH> {
        private final List<ChatDatabase.GroupMessage> items = new ArrayList<>();
        private final SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.getDefault());

        void setItems(List<ChatDatabase.GroupMessage> msgs) {
            items.clear();
            if (msgs != null) items.addAll(msgs);
            notifyDataSetChanged();
        }

        void add(ChatDatabase.GroupMessage m) {
            items.add(m);
            notifyItemInserted(items.size() - 1);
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
            boolean out = m.isOutgoing();
            h.sender.setText(out ? h.itemView.getContext().getString(R.string.group_member_you)
                    : shortId(m.senderId));
            h.text.setText(m.text == null ? "" : m.text);
            h.time.setText(fmt.format(new Date(m.timestamp)));
            h.text.setBackgroundResource(out ? R.drawable.bg_chat_bubble_out : R.drawable.bg_chat_bubble_in);
            ViewGroup.LayoutParams lp = h.root.getLayoutParams();
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                // no-op; alignment kept simple
            }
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
            VH(@NonNull View itemView) {
                super(itemView);
                root = itemView.findViewById(R.id.ll_group_msg_root);
                sender = itemView.findViewById(R.id.tv_group_sender);
                text = itemView.findViewById(R.id.tv_group_text);
                time = itemView.findViewById(R.id.tv_group_time);
            }
        }
    }
}
