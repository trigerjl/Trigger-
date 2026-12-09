package com.triger.poc;

import androidx.annotation.NonNull;

/** Модель группового чата (P2P, gossip topic). */
public final class Group {
    public final String id;
    public final String name;
    public final String topicId;
    public final long createdAt;

    public Group(String id, String name, String topicId, long createdAt) {
        this.id = id == null ? "" : id;
        this.name = name == null ? "" : name;
        this.topicId = topicId == null ? "" : topicId;
        this.createdAt = createdAt;
    }

    @NonNull
    @Override
    public String toString() {
        return "Group{" + id + "," + name + "," + topicId + "}";
    }
}
