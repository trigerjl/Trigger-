package com.triger.poc;

import androidx.annotation.NonNull;

/** Метаданные файлового сообщения (байты хранятся на диске, не в БД). */
public final class FileMessage {
    public static final long MAX_FILE_BYTES = 10L * 1024L * 1024L;
    public static final int CHUNK_SIZE = 64 * 1024;

    public final String msgId;
    public final String name;
    public final long size;
    public final String mime;
    public final String sha256;
    public final String localPath;

    public FileMessage(String msgId, String name, long size, String mime,
                       String sha256, String localPath) {
        this.msgId = msgId == null ? "" : msgId;
        this.name = name == null ? "" : name;
        this.size = Math.max(0L, size);
        this.mime = mime == null ? "" : mime;
        this.sha256 = sha256 == null ? "" : sha256;
        this.localPath = localPath == null ? "" : localPath;
    }

    public boolean isValidSize() {
        return size > 0L && size <= MAX_FILE_BYTES;
    }

    @NonNull
    @Override
    public String toString() {
        return "FileMessage{" + msgId + "," + name + "," + size + "," + mime + "}";
    }
}
