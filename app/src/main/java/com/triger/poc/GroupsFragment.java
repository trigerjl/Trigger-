package com.triger.poc;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class GroupsFragment extends Fragment {

    private static final String PREFS = "groups_ui";
    private static final String KEY_JOINED = "joined_group_ids";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ChatDatabase chatDb;
    private GroupManager groupManager;

    private RecyclerView rvGroups;
    private RecyclerView rvDiscovered;
    private View emptyState;
    private View discoveredHeader;
    private GroupAdapter groupsAdapter;
    private GroupAdapter discoveredAdapter;
    // группы, найденные через радар в этой сессии (пока не вступили)
    private final Map<String, Group> discovered = new LinkedHashMap<>();

    private final GroupManager.GroupDiscoveryListener discoveryListener = group -> {
        if (!isAdded() || group == null) return;
        mainHandler.post(() -> {
            if (!isJoined(group.id)) {
                discovered.put(group.id, group);
            }
            refreshLists();
        });
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_groups, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        chatDb = ChatDatabase.getInstance(requireContext());
        groupManager = GroupManager.getInstance(requireContext());

        rvGroups = view.findViewById(R.id.rv_groups);
        rvDiscovered = view.findViewById(R.id.rv_discovered_groups);
        emptyState = view.findViewById(R.id.empty_groups);
        discoveredHeader = view.findViewById(R.id.tv_groups_discovered_header);

        groupsAdapter = new GroupAdapter(false, this::openGroup, null, this::showGroupMenu);
        discoveredAdapter = new GroupAdapter(true, null, this::joinGroup);

        rvGroups.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvGroups.setAdapter(groupsAdapter);
        rvDiscovered.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvDiscovered.setAdapter(discoveredAdapter);

        View fab = view.findViewById(R.id.fab_create_group);
        fab.setOnClickListener(v -> showCreateDialog());

        groupManager.setDiscoveryListener(discoveryListener);
        // привяжем радар: когда IrohNode видит GROUP_ANNOUNCE, передаём в GroupManager
        IrohNode.getInstance().setOnGroupDiscoveredListener((groupId, topicId, name) -> {
            groupManager.handleGroupDiscovered(groupId, topicId, name);
        });

        // подписываемся только на группы, в которые пользователь уже вступил/создал
        subscribeJoinedGroups();
        refreshLists();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshLists();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        IrohNode.getInstance().setOnGroupDiscoveredListener(null);
        groupManager.setDiscoveryListener(null);
    }

    private void subscribeJoinedGroups() {
        if (chatDb == null || groupManager == null) return;
        Set<String> joined = getJoinedIds();
        for (Group g : chatDb.listGroups()) {
            if (joined.contains(g.id)) {
                groupManager.subscribeGroup(g);
            }
        }
    }

    private Set<String> getJoinedIds() {
        SharedPreferences sp = requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new HashSet<>(sp.getStringSet(KEY_JOINED, new HashSet<>()));
    }

    private boolean isJoined(String groupId) {
        if (groupId == null) return false;
        return getJoinedIds().contains(groupId);
    }

    private void markJoined(String groupId) {
        if (groupId == null) return;
        SharedPreferences sp = requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> set = new HashSet<>(sp.getStringSet(KEY_JOINED, new HashSet<>()));
        set.add(groupId);
        sp.edit().putStringSet(KEY_JOINED, set).apply();
    }

    private void refreshLists() {
        if (!isAdded() || chatDb == null) return;
        Set<String> joined = getJoinedIds();
        List<Group> all = chatDb.listGroups();

        List<GroupRow> rows = new ArrayList<>();
        for (Group g : all) {
            if (joined.contains(g.id)) {
                rows.add(new GroupRow(g, lastMessagePreview(g), false));
            } else {
                // известна в БД (обнаружена ранее), но не вступили — показываем как discovered
                discovered.putIfAbsent(g.id, g);
            }
        }
        groupsAdapter.submit(rows);

        List<GroupRow> discRows = new ArrayList<>();
        for (Group g : discovered.values()) {
            if (!joined.contains(g.id)) {
                discRows.add(new GroupRow(g, getString(R.string.group_discovered), true));
            }
        }
        discoveredAdapter.submit(discRows);
        boolean hasDiscovered = !discRows.isEmpty();
        discoveredHeader.setVisibility(hasDiscovered ? View.VISIBLE : View.GONE);
        rvDiscovered.setVisibility(hasDiscovered ? View.VISIBLE : View.GONE);

        boolean empty = rows.isEmpty() && discRows.isEmpty();
        emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        rvGroups.setVisibility(rows.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private String lastMessagePreview(Group g) {
        if (chatDb == null || g == null) return "";
        List<ChatDatabase.GroupMessage> msgs = chatDb.getGroupMessages(g.id, 0);
        if (msgs.isEmpty()) return getString(R.string.group_messages_empty);
        ChatDatabase.GroupMessage last = msgs.get(msgs.size() - 1);
        String prefix = last.isOutgoing() ? getString(R.string.group_member_you) + ": " : "";
        return prefix + (last.text == null ? "" : last.text);
    }

    private void showCreateDialog() {
        if (!isAdded()) return;
        final EditText input = new EditText(requireContext());
        input.setHint(R.string.group_name_hint);
        input.setSingleLine(true);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad / 2, pad, pad / 2);
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.create_group)
                .setView(input)
                .setPositiveButton(R.string.action_create, (d, w) -> {
                    String name = input.getText() == null ? "" : input.getText().toString().trim();
                    if (TextUtils.isEmpty(name)) {
                        Toast.makeText(requireContext(), R.string.group_name_hint, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Group g = groupManager.createGroup(name);
                    markJoined(g.id);
                    discovered.remove(g.id);
                    refreshLists();
                    openGroup(g);
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void joinGroup(Group g) {
        if (g == null) return;
        // сохраняем и подписываемся (подписка по кнопке — без автоподписки)
        chatDb.upsertGroupFromDiscovery(g.id, g.name, g.topicId);
        groupManager.subscribeGroup(g);
        markJoined(g.id);
        discovered.remove(g.id);
        Toast.makeText(requireContext(), R.string.join_group, Toast.LENGTH_SHORT).show();
        refreshLists();
    }

    private void openGroup(Group g) {
        if (g == null || !isAdded()) return;
        // подписка при входе (идемпотентно), только если уже вступили/создали
        markJoined(g.id);
        groupManager.subscribeGroup(g);
        UnreadCounter.getInstance(requireContext()).clear(GroupChatActivity.groupKey(g.id));
        Intent i = new Intent(requireContext(), GroupChatActivity.class);
        i.putExtra(GroupChatActivity.EXTRA_GROUP_ID, g.id);
        i.putExtra(GroupChatActivity.EXTRA_GROUP_NAME, g.name);
        startActivity(i);
    }

    private void showGroupMenu(Group g) {
        if (g == null || !isAdded()) return;
        CharSequence[] items = new CharSequence[]{getString(R.string.group_leave)};
        new AlertDialog.Builder(requireContext())
                .setTitle(g.name == null || g.name.isEmpty() ? getString(R.string.groups_title) : g.name)
                .setItems(items, (d, which) -> {
                    if (which == 0) confirmLeaveGroup(g);
                })
                .show();
    }

    private void confirmLeaveGroup(Group g) {
        if (g == null || !isAdded()) return;
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.group_leave)
                .setMessage(R.string.group_leave_confirm)
                .setPositiveButton(R.string.group_leave, (d, w) -> leaveGroup(g))
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void leaveGroup(Group g) {
        if (g == null || !isAdded()) return;
        try { groupManager.shutdown(g.id); } catch (Throwable ignored) {}
        try {
            SharedPreferences sp = requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            Set<String> set = new HashSet<>(sp.getStringSet(KEY_JOINED, new HashSet<>()));
            set.remove(g.id);
            sp.edit().putStringSet(KEY_JOINED, set).apply();
        } catch (Throwable ignored) {}
        try { chatDb.deleteGroup(g.id); } catch (Throwable ignored) {}
        UnreadCounter.getInstance(requireContext()).clear(GroupChatActivity.groupKey(g.id));
        discovered.remove(g.id);
        refreshLists();
    }

    static final class GroupRow {
        final Group group;
        final String subtitle;
        final boolean showJoin;
        GroupRow(Group group, String subtitle, boolean showJoin) {
            this.group = group;
            this.subtitle = subtitle;
            this.showJoin = showJoin;
        }
    }

    interface OnGroupClick { void onClick(Group g); }
    interface OnGroupLongClick { void onLongClick(Group g); }

    private static final class GroupAdapter extends RecyclerView.Adapter<GroupAdapter.VH> {
        private final List<GroupRow> items = new ArrayList<>();
        private final boolean joinMode;
        private final OnGroupClick onClick;
        private final OnGroupClick onJoin;
        private final OnGroupLongClick onLongClick;

        GroupAdapter(boolean joinMode, OnGroupClick onClick, OnGroupClick onJoin) {
            this(joinMode, onClick, onJoin, null);
        }

        GroupAdapter(boolean joinMode, OnGroupClick onClick, OnGroupClick onJoin, OnGroupLongClick onLongClick) {
            this.joinMode = joinMode;
            this.onClick = onClick;
            this.onJoin = onJoin;
            this.onLongClick = onLongClick;
        }

        void submit(List<GroupRow> rows) {
            items.clear();
            items.addAll(rows);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_group, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            GroupRow row = items.get(position);
            h.name.setText(row.group.name == null || row.group.name.isEmpty() ? row.group.id : row.group.name);
            h.last.setText(row.subtitle == null ? "" : row.subtitle);
            h.itemView.setOnClickListener(v -> { if (onClick != null) onClick.onClick(row.group); });
            h.itemView.setOnLongClickListener(v -> {
                if (onLongClick != null) { onLongClick.onLongClick(row.group); return true; }
                return false;
            });
            if (joinMode) {
                h.btnJoin.setVisibility(View.VISIBLE);
                h.btnJoin.setOnClickListener(v -> { if (onJoin != null) onJoin.onClick(row.group); });
            } else {
                h.btnJoin.setVisibility(View.GONE);
                h.btnJoin.setOnClickListener(null);
            }
            int unread = 0;
            try {
                unread = UnreadCounter.getInstance(h.itemView.getContext())
                        .getUnread(GroupChatActivity.groupKey(row.group.id));
            } catch (Throwable ignored) {}
            if (!joinMode && unread > 0) {
                h.unread.setVisibility(View.VISIBLE);
                h.unread.setText(unread > 99 ? "99+" : String.valueOf(unread));
            } else {
                h.unread.setVisibility(View.GONE);
            }
        }

        @Override
        public int getItemCount() { return items.size(); }

        static final class VH extends RecyclerView.ViewHolder {
            final TextView name;
            final TextView last;
            final TextView unread;
            final com.google.android.material.button.MaterialButton btnJoin;
            VH(@NonNull View itemView) {
                super(itemView);
                name = itemView.findViewById(R.id.tv_group_name);
                last = itemView.findViewById(R.id.tv_group_last);
                unread = itemView.findViewById(R.id.tv_group_unread);
                btnJoin = itemView.findViewById(R.id.btn_join_group);
            }
        }
    }
}
