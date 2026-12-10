package com.triger.poc;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.UUID;

import org.json.JSONObject;

/**
 * Логика передачи файлов (без сети): валидация, чанки, SHA-256.
 * Работает с абстрактными InputStream/OutputStream.
 */
public final class FileTransferManager {

    public enum Status {
        PENDING,
        SENDING,
        RECEIVING,
        DONE,
        FAILED
    }

    public static final class FileTransferState {
        public final String msgId;
        public final String name;
        public final long size;
        public final long bytesDone;
        public final Status status;
        public final String sha256;
        public final String peerOrGroup;
        public final String localPath;

        public FileTransferState(String msgId, String name, long size, long bytesDone,
                                 Status status, String sha256, String peerOrGroup,
                                 String localPath) {
            this.msgId = msgId == null ? "" : msgId;
            this.name = name == null ? "" : name;
            this.size = Math.max(0L, size);
            this.bytesDone = Math.max(0L, bytesDone);
            this.status = status == null ? Status.FAILED : status;
            this.sha256 = sha256 == null ? "" : sha256;
            this.peerOrGroup = peerOrGroup == null ? "" : peerOrGroup;
            this.localPath = localPath == null ? "" : localPath;
        }

        public FileTransferState withStatus(Status newStatus, long newBytesDone) {
            return new FileTransferState(msgId, name, size, newBytesDone, newStatus, sha256,
                    peerOrGroup, localPath);
        }

        public FileTransferState withLocalPath(String path) {
            return new FileTransferState(msgId, name, size, bytesDone, status, sha256,
                    peerOrGroup, path);
        }

        public int totalChunks(int chunkSize) {
            if (chunkSize <= 0 || size <= 0L) return 0;
            return (int) ((size + chunkSize - 1L) / chunkSize);
        }
    }

    private FileTransferManager() {
    }

    /** Валидирует размер (<= 10 MiB), вычисляет SHA-256, возвращает состояние (PENDING). */
    public static FileTransferState prepareOutgoing(File file, String peerOrGroup) {
        String msgId = UUID.randomUUID().toString();
        String name = file == null ? "" : file.getName();
        String path = file == null ? "" : file.getAbsolutePath();
        if (file == null || !file.exists() || !file.isFile()) {
            return new FileTransferState(msgId, name, 0L, 0L, Status.FAILED, "", peerOrGroup, path);
        }
        long size = file.length();
        if (size <= 0L || size > FileMessage.MAX_FILE_BYTES) {
            return new FileTransferState(msgId, name, size, 0L, Status.FAILED, "", peerOrGroup, path);
        }
        try {
            String sha256 = computeSha256(file);
            return new FileTransferState(msgId, name, size, 0L, Status.PENDING, sha256,
                    peerOrGroup, path);
        } catch (Exception e) {
            return new FileTransferState(msgId, name, size, 0L, Status.FAILED, "", peerOrGroup, path);
        }
    }

    /** Читает чанк файла и пишет в поток. */
    public static void writeChunkToStream(OutputStream out, File file, int chunkIndex, int chunkSize)
            throws IOException {
        if (out == null) throw new IOException("OutputStream is null");
        if (file == null) throw new IOException("File is null");
        if (chunkIndex < 0) throw new IOException("chunkIndex < 0");
        if (chunkSize <= 0) throw new IOException("chunkSize <= 0");

        long offset = (long) chunkIndex * (long) chunkSize;
        long fileSize = file.length();
        if (offset >= fileSize) {
            return;
        }
        int toRead = (int) Math.min((long) chunkSize, fileSize - offset);
        byte[] buffer = new byte[Math.min(toRead, 8192)];
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            raf.seek(offset);
            int remaining = toRead;
            while (remaining > 0) {
                int n = raf.read(buffer, 0, Math.min(buffer.length, remaining));
                if (n < 0) {
                    throw new IOException("Unexpected EOF");
                }
                out.write(buffer, 0, n);
                remaining -= n;
            }
        }
        out.flush();
    }

    /** Пишет чанк из потока в файл (seek по offset). Возвращает true при успехе. */
    public static boolean receiveChunkToFile(InputStream in, File targetFile, long offset, int chunkSize) {
        if (in == null || targetFile == null || offset < 0 || chunkSize < 0) {
            return false;
        }
        File parent = targetFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.exists()) {
            return false;
        }
        byte[] buffer = new byte[Math.min(Math.max(chunkSize, 1), 8192)];
        try (RandomAccessFile raf = new RandomAccessFile(targetFile, "rw")) {
            raf.seek(offset);
            int remaining = chunkSize;
            while (remaining > 0) {
                int n = in.read(buffer, 0, Math.min(buffer.length, remaining));
                if (n < 0) {
                    return false;
                }
                raf.write(buffer, 0, n);
                remaining -= n;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Читает чанк файла в массив (для отправки через framed transport). */
    public static byte[] readChunk(File file, int chunkIndex, int chunkSize) throws IOException {
        if (file == null) throw new IOException("File is null");
        if (chunkIndex < 0 || chunkSize <= 0) throw new IOException("bad chunk args");
        long offset = (long) chunkIndex * (long) chunkSize;
        long fileSize = file.length();
        if (offset >= fileSize) return new byte[0];
        int toRead = (int) Math.min((long) chunkSize, fileSize - offset);
        byte[] out = new byte[toRead];
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            raf.seek(offset);
            int off = 0;
            while (off < toRead) {
                int n = raf.read(out, off, toRead - off);
                if (n < 0) throw new IOException("Unexpected EOF");
                off += n;
            }
        }
        return out;
    }

    /** Пишет байты чанка в файл по offset. */
    public static boolean writeChunkBytes(File targetFile, long offset, byte[] data, int len) {
        if (targetFile == null || data == null || offset < 0 || len < 0 || len > data.length) {
            return false;
        }
        File parent = targetFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.exists()) {
            return false;
        }
        try (RandomAccessFile raf = new RandomAccessFile(targetFile, "rw")) {
            raf.seek(offset);
            raf.write(data, 0, len);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** SHA-256 файла в hex (lowercase). */
    public static String computeSha256(File file) throws IOException {
        if (file == null) throw new IOException("File is null");
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 unavailable", e);
        }
        byte[] buffer = new byte[8192];
        try (FileInputStream fis = new FileInputStream(file)) {
            int n;
            while ((n = fis.read(buffer)) >= 0) {
                if (n > 0) {
                    digest.update(buffer, 0, n);
                }
            }
        }
        return toHex(digest.digest());
    }

    public static String toHex(byte[] bytes) {
        if (bytes == null) return "";
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b & 0xff));
        }
        return sb.toString();
    }

    public static final class FileHeader {
        public final String msgId;
        public final String name;
        public final long size;
        public final String mime;
        public final String sha256;
        public final int chunks;
        public final int chunkSize;
        /** Непустой только для файлов групповых чатов; для DM всегда "". */
        public final String groupId;

        public FileHeader(String msgId, String name, long size, String mime,
                          String sha256, int chunks, int chunkSize) {
            this(msgId, name, size, mime, sha256, chunks, chunkSize, "");
        }

        public FileHeader(String msgId, String name, long size, String mime,
                          String sha256, int chunks, int chunkSize, String groupId) {
            this.msgId = msgId == null ? "" : msgId;
            this.name = name == null ? "" : name;
            this.size = size;
            this.mime = mime == null ? "" : mime;
            this.sha256 = sha256 == null ? "" : sha256;
            this.chunks = chunks;
            this.chunkSize = chunkSize;
            this.groupId = groupId == null ? "" : groupId;
        }
    }

    public static String buildFileHeader(FileTransferState state, String mime, int chunkSize) {
        return buildFileHeader(state, mime, chunkSize, "");
    }

    public static String buildFileHeader(FileTransferState state, String mime, int chunkSize,
                                         String groupId) {
        int chunks = state == null ? 0 : state.totalChunks(chunkSize);
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("type", "file");
            o.put("msgId", state == null ? "" : state.msgId);
            o.put("name", state == null ? "" : state.name);
            o.put("size", state == null ? 0L : state.size);
            o.put("mime", mime == null ? "" : mime);
            o.put("sha256", state == null ? "" : state.sha256);
            o.put("chunks", chunks);
            o.put("chunkSize", chunkSize);
            o.put("groupId", groupId == null ? "" : groupId);
            return o.toString();
        } catch (Throwable t) {
            return "{}";
        }
    }

    public static boolean isFileHeader(String json) {
        if (json == null || json.isEmpty()) return false;
        try {
            JSONObject o = new JSONObject(json);
            return "file".equals(o.optString("type", ""));
        } catch (Throwable t) {
            return false;
        }
    }

    public static FileHeader parseFileHeader(String json) {
        try {
            JSONObject o = new JSONObject(json);
            if (!"file".equals(o.optString("type", ""))) return null;
            String msgId = o.optString("msgId", "").trim();
            String name = o.optString("name", "").trim();
            long size = o.optLong("size", -1L);
            String mime = o.optString("mime", "");
            String sha256 = o.optString("sha256", "").trim();
            int chunks = o.optInt("chunks", -1);
            int chunkSize = o.optInt("chunkSize", -1);
            String groupId = o.optString("groupId", "").trim();
            if (msgId.isEmpty() || name.isEmpty() || size <= 0L || size > FileMessage.MAX_FILE_BYTES) return null;
            if (chunks <= 0 || chunkSize <= 0 || chunkSize > FileMessage.CHUNK_SIZE) return null;
            long expectedChunks = (size + chunkSize - 1L) / chunkSize;
            if (chunks != expectedChunks) return null;
            return new FileHeader(msgId, name, size, mime, sha256, chunks, chunkSize, groupId);
        } catch (Throwable t) {
            return null;
        }
    }

    public static String sanitizeFileName(String name) {
        if (name == null) return "file";
        String s = name.trim();
        if (s.isEmpty()) return "file";
        s = s.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (s.length() > 120) s = s.substring(s.length() - 120);
        return s.isEmpty() ? "file" : s;
    }
}
