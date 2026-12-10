package com.triger.poc;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

public final class ChatDatabase extends SQLiteOpenHelper {

    public static final String SENDER_SELF = "me";

    public static final int STATUS_SENDING = 0;
    public static final int STATUS_DELIVERED = 1;
    public static final int STATUS_FAILED = 2;
    /** Исходящее сообщение прочитано собеседником (read receipt). */
    public static final int STATUS_READ = 3;

    /** Обычное текстовое сообщение. */
    public static final String TYPE_TEXT = "text";
    /** Голосовое сообщение: содержимое в audioPath. */
    public static final String TYPE_AUDIO = "audio";
    /** Файловое сообщение: метаданные/путь в file_* колонках. */
    public static final String TYPE_FILE = "file";

    private static final String DB_NAME = "chat_history.db";
    private static final int DB_VERSION = 10;

    private static final String TABLE_MESSAGES = "messages";
    private static final String TABLE_NEWS = "news";
    private static final String TABLE_PEER_PROFILES = "peer_profiles";
    private static final String TABLE_GROUPS = "groups";
    private static final String TABLE_GROUP_MESSAGES = "group_messages";
    private static final String NEWS_AUTHOR_ADDRESS = "authorAddress";
    private static final String NEWS_AUTHOR_NICKNAME = "authorNickname";
    private static final String NEWS_SIGNATURE = "signature";
    private static final int MAX_NEWS = 100;
    private static final String COL_ID = "id";
    private static final String COL_PEER_ID = "peerId";
    private static final String COL_SENDER_ID = "senderId";
    private static final String COL_TEXT = "text";
    private static final String COL_TIMESTAMP = "timestamp";
    private static final String COL_IS_READ = "is_read";
    private static final String COL_STATUS = "status";
    private static final String COL_REPLY_TO_ID = "reply_to_id";
    private static final String COL_REPLY_PREVIEW = "reply_preview";
    private static final String COL_MESSAGE_TYPE = "messageType";
    private static final String COL_AUDIO_PATH = "audioPath";
    private static final String COL_ORIGINAL_TEXT = "original_text";
    private static final String COL_SOURCE_LANG = "source_lang";
    private static final String COL_TRANSLATED = "translated";
    private static final String COL_USERNAME = "username";
    private static final String COL_WALLET_ADDRESS = "walletAddress";
    private static final String COL_FRAME = "frame";
    private static final String COL_AVATAR = "avatar";
    private static final String COL_UPDATED_AT = "updatedAt";

    private static final String COL_GROUP_ID = "group_id";
    private static final String COL_GROUP_NAME = "name";
    private static final String COL_TOPIC_ID = "topic_id";
    private static final String COL_CREATED_AT = "created_at";
    private static final String COL_MSG_DEDUP = "dedup_key";
    private static final String COL_FILE_PATH = "file_path";
    private static final String COL_FILE_SIZE = "file_size";
    private static final String COL_FILE_MIME = "file_mime";
    private static final String COL_FILE_MSG_ID = "file_msg_id";

    private static volatile ChatDatabase instance;

    private ChatDatabase(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    public static ChatDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (ChatDatabase.class) {
                if (instance == null) {
                    instance = new ChatDatabase(context);
                }
            }
        }
        return instance;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_MESSAGES + " ("
                + COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + COL_PEER_ID + " TEXT NOT NULL, "
                + COL_SENDER_ID + " TEXT NOT NULL, "
                + COL_TEXT + " TEXT NOT NULL, "
                + COL_TIMESTAMP + " INTEGER NOT NULL, "
                + COL_IS_READ + " INTEGER NOT NULL DEFAULT 0, "
                + COL_STATUS + " INTEGER NOT NULL DEFAULT " + STATUS_DELIVERED + ", "
                + COL_REPLY_TO_ID + " INTEGER NOT NULL DEFAULT 0, "
                + COL_REPLY_PREVIEW + " TEXT NOT NULL DEFAULT '', "
                + COL_MESSAGE_TYPE + " TEXT NOT NULL DEFAULT '" + TYPE_TEXT + "', "
                + COL_AUDIO_PATH + " TEXT NOT NULL DEFAULT '', "
                + COL_FILE_PATH + " TEXT NOT NULL DEFAULT '', "
                + COL_FILE_SIZE + " INTEGER NOT NULL DEFAULT 0, "
                + COL_FILE_MIME + " TEXT NOT NULL DEFAULT '', "
                + COL_FILE_MSG_ID + " TEXT NOT NULL DEFAULT '', "
                + COL_ORIGINAL_TEXT + " TEXT NOT NULL DEFAULT '', "
                + COL_SOURCE_LANG + " TEXT NOT NULL DEFAULT '', "
                + COL_TRANSLATED + " INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX idx_messages_peer_time ON " + TABLE_MESSAGES
                + " (" + COL_PEER_ID + ", " + COL_TIMESTAMP + ")");
        createNewsTable(db);
        createPeerProfilesTable(db);
        createGroupsTable(db);
        createGroupMessagesTable(db);
    }

    private static void createGroupsTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_GROUPS + " ("
                + COL_ID + " TEXT PRIMARY KEY, "
                + COL_GROUP_NAME + " TEXT NOT NULL, "
                + COL_TOPIC_ID + " TEXT NOT NULL UNIQUE, "
                + COL_CREATED_AT + " INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_groups_topic ON " + TABLE_GROUPS
                + " (" + COL_TOPIC_ID + ")");
    }

    private static void createGroupMessagesTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_GROUP_MESSAGES + " ("
                + COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + COL_GROUP_ID + " TEXT NOT NULL, "
                + COL_SENDER_ID + " TEXT NOT NULL, "
                + COL_TEXT + " TEXT NOT NULL, "
                + COL_TIMESTAMP + " INTEGER NOT NULL, "
                + COL_STATUS + " INTEGER NOT NULL DEFAULT " + STATUS_DELIVERED + ", "
                + COL_MSG_DEDUP + " TEXT NOT NULL DEFAULT '', "
                + COL_MESSAGE_TYPE + " TEXT NOT NULL DEFAULT 'text', "
                + COL_FILE_PATH + " TEXT NOT NULL DEFAULT '', "
                + COL_FILE_SIZE + " INTEGER NOT NULL DEFAULT 0, "
                + COL_FILE_MIME + " TEXT NOT NULL DEFAULT '', "
                + COL_FILE_MSG_ID + " TEXT NOT NULL DEFAULT '')");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_group_messages_group_time ON "
                + TABLE_GROUP_MESSAGES + " (" + COL_GROUP_ID + ", " + COL_TIMESTAMP + ")");
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_group_messages_dedup ON "
                + TABLE_GROUP_MESSAGES + " (" + COL_GROUP_ID + ", " + COL_MSG_DEDUP + ") WHERE " + COL_MSG_DEDUP + " != '')");
    }

    private static void createPeerProfilesTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_PEER_PROFILES + " ("
                + COL_PEER_ID + " TEXT PRIMARY KEY, "
                + COL_USERNAME + " TEXT NOT NULL DEFAULT '', "
                + COL_WALLET_ADDRESS + " TEXT NOT NULL DEFAULT '', "
                + COL_FRAME + " TEXT NOT NULL DEFAULT '', "
                + COL_AVATAR + " TEXT NOT NULL DEFAULT '', "
                + COL_UPDATED_AT + " INTEGER NOT NULL DEFAULT 0)");
    }

    private static void createNewsTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_NEWS + " ("
                + COL_ID + " TEXT PRIMARY KEY, "
                + NEWS_AUTHOR_ADDRESS + " TEXT NOT NULL, "
                + NEWS_AUTHOR_NICKNAME + " TEXT NOT NULL DEFAULT '', "
                + COL_TEXT + " TEXT NOT NULL, "
                + COL_TIMESTAMP + " INTEGER NOT NULL, "
                + NEWS_SIGNATURE + " TEXT NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_news_time ON " + TABLE_NEWS
                + " (" + COL_TIMESTAMP + ")");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_IS_READ + " INTEGER NOT NULL DEFAULT 0");
            db.execSQL("UPDATE " + TABLE_MESSAGES + " SET " + COL_IS_READ + " = 1 WHERE "
                    + COL_SENDER_ID + " = '" + SENDER_SELF + "'");
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_STATUS + " INTEGER NOT NULL DEFAULT " + STATUS_DELIVERED);
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_REPLY_TO_ID + " INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_REPLY_PREVIEW + " TEXT NOT NULL DEFAULT ''");
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_MESSAGE_TYPE + " TEXT NOT NULL DEFAULT '" + TYPE_TEXT + "'");
            db.execSQL("ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_AUDIO_PATH + " TEXT NOT NULL DEFAULT ''");
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_ORIGINAL_TEXT + " TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_SOURCE_LANG + " TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_TRANSLATED + " INTEGER NOT NULL DEFAULT 0");
        }
        if (oldVersion < 7) {
            createNewsTable(db);
        }
        if (oldVersion < 8) {
            createPeerProfilesTable(db);
        }
        if (oldVersion < 9) {
            createGroupsTable(db);
            createGroupMessagesTable(db);
        }
        if (oldVersion < 10) {
            addColumnIfMissing(db, TABLE_MESSAGES, COL_FILE_PATH, "TEXT NOT NULL DEFAULT ''");
            addColumnIfMissing(db, TABLE_MESSAGES, COL_FILE_SIZE, "INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(db, TABLE_MESSAGES, COL_FILE_MIME, "TEXT NOT NULL DEFAULT ''");
            addColumnIfMissing(db, TABLE_MESSAGES, COL_FILE_MSG_ID, "TEXT NOT NULL DEFAULT ''");
            addColumnIfMissing(db, TABLE_GROUP_MESSAGES, COL_MESSAGE_TYPE, "TEXT NOT NULL DEFAULT 'text'");
            addColumnIfMissing(db, TABLE_GROUP_MESSAGES, COL_FILE_PATH, "TEXT NOT NULL DEFAULT ''");
            addColumnIfMissing(db, TABLE_GROUP_MESSAGES, COL_FILE_SIZE, "INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing(db, TABLE_GROUP_MESSAGES, COL_FILE_MIME, "TEXT NOT NULL DEFAULT ''");
            addColumnIfMissing(db, TABLE_GROUP_MESSAGES, COL_FILE_MSG_ID, "TEXT NOT NULL DEFAULT ''");
        }
    }

    private static void addColumnIfMissing(SQLiteDatabase db, String table, String column, String defSql) {
        try {
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + defSql);
        } catch (Throwable ignored) {
            // колонка уже есть
        }
    }


    /** Сохраняет профиль пира, пришедший в __triger_profile__. */
    public void savePeerProfile(String peerId, String username, String walletAddress,
                                String frame, String avatarBase64) {
        if (peerId == null || peerId.isEmpty()) {
            return;
        }
        ContentValues values = new ContentValues();
        values.put(COL_PEER_ID, peerId);
        values.put(COL_USERNAME, username == null ? "" : username);
        values.put(COL_WALLET_ADDRESS, walletAddress == null ? "" : walletAddress);
        values.put(COL_FRAME, frame == null ? "" : frame);
        values.put(COL_AVATAR, avatarBase64 == null ? "" : avatarBase64);
        values.put(COL_UPDATED_AT, System.currentTimeMillis());
        SQLiteDatabase db = getWritableDatabase();
        try {
            db.insertWithOnConflict(TABLE_PEER_PROFILES, null, values,
                    SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Throwable ignored) {
            android.util.Log.e("ChatDatabase", "Ignored exception in ChatDatabase", ignored);
        }
    }

    /** Base64 аватара пира из сохранённого профиля. */
    public String getPeerAvatarBase64(String peerId) {
        if (peerId == null || peerId.isEmpty()) {
            return "";
        }
        try {
            SQLiteDatabase db = getReadableDatabase();
            Cursor cursor = db.query(TABLE_PEER_PROFILES, new String[]{COL_AVATAR},
                    COL_PEER_ID + "=?", new String[]{peerId}, null, null, null);
            if (cursor == null) {
                return "";
            }
            try {
                return cursor.moveToFirst() ? cursor.getString(0) : "";
            } finally {
                cursor.close();
            }
        } catch (Throwable t) {
            return "";
        }
    }

    public long saveMessage(String peerId, String senderId, String text) {
        return saveMessage(peerId, senderId, text, STATUS_DELIVERED);
    }

    public long saveMessage(String peerId, String senderId, String text, int status) {
        return insert(peerId, senderId, text, true, status, 0, "", TYPE_TEXT, "");
    }

    public long saveMessage(String peerId, String senderId, String text, int status,
                            long replyToId, String replyPreview) {
        return insert(peerId, senderId, text, true, status, replyToId, replyPreview,
                TYPE_TEXT, "");
    }

    /** Сохраняет исходящее голосовое сообщение (файл уже записан по audioPath). */
    public long saveAudioMessage(String peerId, String senderId, String audioPath,
                                 int status, long replyToId, String replyPreview) {
        return insert(peerId, senderId, "", true, status, replyToId, replyPreview,
                TYPE_AUDIO, audioPath);
    }

    /** Сохраняет входящее сообщение как непрочитанное. */
    public long saveIncomingMessage(String peerId, String senderId, String text) {
        return saveIncomingMessage(peerId, senderId, text, 0, "");
    }

    public long saveIncomingMessage(String peerId, String senderId, String text,
                                    long replyToId, String replyPreview) {
        return insert(peerId, senderId, text, false, STATUS_DELIVERED,
                replyToId, replyPreview, TYPE_TEXT, "");
    }

    public long saveIncomingMessage(String peerId, String senderId, String text,
                                    long replyToId, String replyPreview, long timestamp) {
        return insertAt(peerId, senderId, text, false, STATUS_DELIVERED,
                replyToId, replyPreview, TYPE_TEXT, "", timestamp);
    }

    /** Сохраняет входящее голосовое сообщение как непрочитанное. */
    public long saveIncomingAudioMessage(String peerId, String senderId, String audioPath,
                                         long replyToId, String replyPreview) {
        return insert(peerId, senderId, "", false, STATUS_DELIVERED,
                replyToId, replyPreview, TYPE_AUDIO, audioPath);
    }

    /** Сохраняет исходящее файловое сообщение (файл уже скопирован в app storage). */
    public long saveFileMessage(String peerId, String senderId, String displayName,
                                int status, long replyToId, String replyPreview,
                                String filePath, long fileSize, String fileMime,
                                String fileMsgId) {
        return insertAt(peerId, senderId, displayName == null ? "" : displayName, true,
                status, replyToId, replyPreview, TYPE_FILE, "", System.currentTimeMillis(),
                filePath, fileSize, fileMime, fileMsgId);
    }

    /** Сохраняет входящее файловое сообщение (метаданные; байты могут прийти позже). */
    public long saveIncomingFileMessage(String peerId, String senderId, String displayName,
                                        long replyToId, String replyPreview,
                                        String filePath, long fileSize, String fileMime,
                                        String fileMsgId) {
        return insertAt(peerId, senderId, displayName == null ? "" : displayName, false,
                STATUS_DELIVERED, replyToId, replyPreview, TYPE_FILE, "",
                System.currentTimeMillis(), filePath, fileSize, fileMime, fileMsgId);
    }

    public Message getFileMessageByMsgId(String fileMsgId) {
        if (fileMsgId == null || fileMsgId.isEmpty()) {
            return null;
        }
        try (Cursor c = getReadableDatabase().query(TABLE_MESSAGES, null,
                COL_FILE_MSG_ID + " = ?", new String[]{fileMsgId},
                null, null, null, "1")) {
            if (!c.moveToFirst()) {
                return null;
            }
            return rowToMessage(c);
        }
    }

    public void updateFileLocalPath(long messageId, String localPath) {
        ContentValues values = new ContentValues();
        values.put(COL_FILE_PATH, localPath == null ? "" : localPath);
        getWritableDatabase().update(TABLE_MESSAGES, values,
                COL_ID + " = ?", new String[]{String.valueOf(messageId)});
    }

    public void updateFileLocalPathByMsgId(String fileMsgId, String localPath) {
        if (fileMsgId == null || fileMsgId.isEmpty()) return;
        ContentValues values = new ContentValues();
        values.put(COL_FILE_PATH, localPath == null ? "" : localPath);
        getWritableDatabase().update(TABLE_MESSAGES, values,
                COL_FILE_MSG_ID + " = ?", new String[]{fileMsgId});
    }

    private long insert(String peerId, String senderId, String text, boolean read,
                        int status, long replyToId, String replyPreview,
                        String messageType, String audioPath) {
        return insertAt(peerId, senderId, text, read, status, replyToId,
                replyPreview, messageType, audioPath, System.currentTimeMillis());
    }

    private long insertAt(String peerId, String senderId, String text, boolean read,
                          int status, long replyToId, String replyPreview,
                          String messageType, String audioPath, long timestamp) {
        return insertAt(peerId, senderId, text, read, status, replyToId, replyPreview,
                messageType, audioPath, timestamp, "", 0L, "", "");
    }

    private long insertAt(String peerId, String senderId, String text, boolean read,
                          int status, long replyToId, String replyPreview,
                          String messageType, String audioPath, long timestamp,
                          String filePath, long fileSize, String fileMime, String fileMsgId) {
        if (TYPE_TEXT.equals(messageType) && ChatManager.isTechnicalChatText(text)) {
            return -1L;
        }
        ContentValues values = new ContentValues();
        values.put(COL_PEER_ID, peerId == null ? "" : peerId);
        values.put(COL_SENDER_ID, senderId == null ? "" : senderId);
        values.put(COL_TEXT, text == null ? "" : text);
        values.put(COL_TIMESTAMP, timestamp > 0L ? timestamp : System.currentTimeMillis());
        values.put(COL_IS_READ, read ? 1 : 0);
        values.put(COL_STATUS, status);
        values.put(COL_REPLY_TO_ID, Math.max(replyToId, 0));
        values.put(COL_REPLY_PREVIEW, replyPreview == null ? "" : replyPreview);
        values.put(COL_MESSAGE_TYPE, normalizeMessageType(messageType));
        values.put(COL_AUDIO_PATH, audioPath == null ? "" : audioPath);
        values.put(COL_FILE_PATH, filePath == null ? "" : filePath);
        values.put(COL_FILE_SIZE, Math.max(0L, fileSize));
        values.put(COL_FILE_MIME, fileMime == null ? "" : fileMime);
        values.put(COL_FILE_MSG_ID, fileMsgId == null ? "" : fileMsgId);
        return getWritableDatabase().insert(TABLE_MESSAGES, null, values);
    }

    public int updateMessageStatus(long messageId, int status) {
        ContentValues values = new ContentValues();
        values.put(COL_STATUS, status);
        return getWritableDatabase().update(TABLE_MESSAGES, values,
                COL_ID + " = ?", new String[]{String.valueOf(messageId)});
    }

    /** Помечает все сообщения чата прочитанными. */
    public int markMessagesRead(String peerId) {
        if (peerId == null || peerId.isEmpty()) {
            return 0;
        }
        ContentValues values = new ContentValues();
        values.put(COL_IS_READ, 1);
        return getWritableDatabase().update(TABLE_MESSAGES, values,
                COL_PEER_ID + " = ? AND " + COL_IS_READ + " = 0",
                new String[]{peerId});
    }

    @NonNull
    public List<Message> getMessages(String peerId) {
        List<Message> result = new ArrayList<>();
        String where = COL_PEER_ID + " = ?";
        String[] args = new String[]{peerId == null ? "" : peerId};
        String order = COL_TIMESTAMP + " ASC, " + COL_ID + " ASC";
        try (Cursor cursor = getReadableDatabase().query(TABLE_MESSAGES, null,
                where, args, null, null, order)) {
            while (cursor.moveToNext()) {
                result.add(rowToMessage(cursor));
            }
        }
        return result;
    }

    @NonNull
    public List<Message> getAllMessages() {
        List<Message> result = new ArrayList<>();
        String order = COL_TIMESTAMP + " ASC, " + COL_ID + " ASC";
        try (Cursor cursor = getReadableDatabase().query(TABLE_MESSAGES, null,
                null, null, null, null, order)) {
            while (cursor.moveToNext()) {
                result.add(rowToMessage(cursor));
            }
        }
        return result;
    }

    /** Поиск по тексту сообщений чата (LIKE, без учёта регистра SQLite). */
    @NonNull
    public List<Message> searchMessages(String peerId, String query) {
        List<Message> result = new ArrayList<>();
        if (query == null || query.trim().isEmpty()) {
            return result;
        }
        String escaped = query.trim()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        String where = COL_PEER_ID + " = ? AND " + COL_TEXT + " LIKE ? ESCAPE '\\'";
        String[] args = new String[]{
                peerId == null ? "" : peerId,
                "%" + escaped + "%"};
        String order = COL_TIMESTAMP + " DESC, " + COL_ID + " DESC";
        try (Cursor cursor = getReadableDatabase().query(TABLE_MESSAGES, null,
                where, args, null, null, order)) {
            while (cursor.moveToNext()) {
                result.add(rowToMessage(cursor));
            }
        }
        return result;
    }

    private static String normalizeMessageType(String messageType) {
        if (TYPE_AUDIO.equals(messageType)) return TYPE_AUDIO;
        if (TYPE_FILE.equals(messageType)) return TYPE_FILE;
        return TYPE_TEXT;
    }

    private static String safeColumnString(Cursor cursor, String column, String fallback) {
        int idx = cursor.getColumnIndex(column);
        if (idx < 0 || cursor.isNull(idx)) return fallback;
        String v = cursor.getString(idx);
        return v == null ? fallback : v;
    }

    private static long safeColumnLong(Cursor cursor, String column, long fallback) {
        int idx = cursor.getColumnIndex(column);
        if (idx < 0 || cursor.isNull(idx)) return fallback;
        return cursor.getLong(idx);
    }

    @NonNull
    private static Message rowToMessage(Cursor cursor) {
        return new Message(
                cursor.getLong(cursor.getColumnIndexOrThrow(COL_ID)),
                cursor.getString(cursor.getColumnIndexOrThrow(COL_PEER_ID)),
                cursor.getString(cursor.getColumnIndexOrThrow(COL_SENDER_ID)),
                cursor.getString(cursor.getColumnIndexOrThrow(COL_TEXT)),
                cursor.getLong(cursor.getColumnIndexOrThrow(COL_TIMESTAMP)),
                cursor.getInt(cursor.getColumnIndexOrThrow(COL_IS_READ)) != 0,
                cursor.getInt(cursor.getColumnIndexOrThrow(COL_STATUS)),
                cursor.getLong(cursor.getColumnIndexOrThrow(COL_REPLY_TO_ID)),
                cursor.getString(cursor.getColumnIndexOrThrow(COL_REPLY_PREVIEW)),
                cursor.getString(cursor.getColumnIndexOrThrow(COL_MESSAGE_TYPE)),
                cursor.getString(cursor.getColumnIndexOrThrow(COL_AUDIO_PATH)),
                safeColumnString(cursor, COL_FILE_PATH, ""),
                safeColumnLong(cursor, COL_FILE_SIZE, 0L),
                safeColumnString(cursor, COL_FILE_MIME, ""),
                safeColumnString(cursor, COL_FILE_MSG_ID, ""));
    }

    public void replaceAllMessages(List<Message> messages) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(TABLE_MESSAGES, null, null);
            if (messages != null) {
                for (Message message : messages) {
                    if (message == null || (!message.isAudio()
                            && ChatManager.isTechnicalChatText(message.text))) {
                        continue;
                    }
                    ContentValues values = new ContentValues();
                    values.put(COL_ID, Math.max(message.id, 0));
                    values.put(COL_PEER_ID, message.peerId == null ? "" : message.peerId);
                    values.put(COL_SENDER_ID, message.senderId == null ? "" : message.senderId);
                    values.put(COL_TEXT, message.text == null ? "" : message.text);
                    values.put(COL_TIMESTAMP, message.timestamp);
                    values.put(COL_IS_READ, message.isRead ? 1 : 0);
                    values.put(COL_STATUS, message.status);
                    values.put(COL_REPLY_TO_ID, Math.max(message.replyToId, 0));
                    values.put(COL_REPLY_PREVIEW,
                            message.replyPreview == null ? "" : message.replyPreview);
                    values.put(COL_MESSAGE_TYPE, normalizeMessageType(message.messageType));
                    values.put(COL_AUDIO_PATH, message.audioPath == null ? "" : message.audioPath);
                    values.put(COL_FILE_PATH, message.filePath == null ? "" : message.filePath);
                    values.put(COL_FILE_SIZE, Math.max(0L, message.fileSize));
                    values.put(COL_FILE_MIME, message.fileMime == null ? "" : message.fileMime);
                    values.put(COL_FILE_MSG_ID, message.fileMsgId == null ? "" : message.fileMsgId);
                    db.insertWithOnConflict(TABLE_MESSAGES, null, values,
                            SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public Message getLastMessage(String peerId) {
        String where = COL_PEER_ID + " = ?";
        String[] args = new String[]{peerId == null ? "" : peerId};
        String order = COL_TIMESTAMP + " DESC, " + COL_ID + " DESC";
        try (Cursor cursor = getReadableDatabase().query(TABLE_MESSAGES, null,
                where, args, null, null, order, "1")) {
            if (!cursor.moveToFirst()) {
                return null;
            }
            return rowToMessage(cursor);
        }
    }

    /** Последнее сообщение, которое можно показать в предпросмотре чата. */
    public Message getLastDisplayMessage(String peerId) {
        String where = COL_PEER_ID + " = ?";
        String[] args = new String[]{peerId == null ? "" : peerId};
        String order = COL_TIMESTAMP + " DESC, " + COL_ID + " DESC";
        try (Cursor cursor = getReadableDatabase().query(TABLE_MESSAGES, null,
                where, args, null, null, order, "20")) {
            while (cursor.moveToNext()) {
                Message message = rowToMessage(cursor);
                if (!message.isAudio() && ChatManager.isTechnicalChatText(message.text)) {
                    continue;
                }
                return message;
            }
        }
        return null;
    }

    /**
     * Помечает исходящие сообщения (до момента upTo включительно) прочитанными
     * собеседником. Возвращает число обновлённых строк.
     */
    public int markOutgoingMessagesRead(String peerId, long upToTimestamp) {
        if (peerId == null || peerId.isEmpty() || upToTimestamp <= 0) {
            return 0;
        }
        ContentValues values = new ContentValues();
        values.put(COL_STATUS, STATUS_READ);
        return getWritableDatabase().update(TABLE_MESSAGES, values,
                COL_PEER_ID + " = ? AND " + COL_SENDER_ID + " = ? AND "
                        + COL_TIMESTAMP + " <= ? AND " + COL_STATUS + " IN ("
                        + STATUS_SENDING + ", " + STATUS_DELIVERED + ")",
                new String[]{peerId, SENDER_SELF, String.valueOf(upToTimestamp)});
    }

    public int deleteChat(String peerId) {
        if (peerId == null || peerId.isEmpty()) {
            return 0;
        }
        return getWritableDatabase().delete(TABLE_MESSAGES,
                COL_PEER_ID + " = ?", new String[]{peerId});
    }

    /** Метка времени последнего непрочитанного входящего сообщения чата (0 — нет таких). */
    public long getLastUnreadIncomingTimestamp(String peerId) {
        if (peerId == null || peerId.isEmpty()) {
            return 0L;
        }
        String sql = "SELECT MAX(" + COL_TIMESTAMP + ") FROM " + TABLE_MESSAGES
                + " WHERE " + COL_PEER_ID + " = ? AND " + COL_IS_READ + " = 0"
                + " AND " + COL_SENDER_ID + " != ?";
        try (Cursor cursor = getReadableDatabase().rawQuery(sql,
                new String[]{peerId, SENDER_SELF})) {
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getLong(0);
            }
        }
        return 0L;
    }

    @NonNull
    public List<String> getConversationPeerIds() {
        List<String> result = new ArrayList<>();
        String sql = "SELECT " + COL_PEER_ID + ", MAX(" + COL_TIMESTAMP + ") AS last_ts"
                + " FROM " + TABLE_MESSAGES
                + " WHERE " + COL_PEER_ID + " IS NOT NULL AND " + COL_PEER_ID + " != ''"
                + " GROUP BY " + COL_PEER_ID
                + " ORDER BY last_ts DESC";
        try (Cursor cursor = getReadableDatabase().rawQuery(sql, null)) {
            int peerIndex = cursor.getColumnIndexOrThrow(COL_PEER_ID);
            while (cursor.moveToNext()) {
                String peer = cursor.getString(peerIndex);
                if (peer != null && !peer.isEmpty()) {
                    result.add(peer);
                }
            }
        }
        return result;
    }

    public void saveNews(NewsItem item) {
        if (item == null || item.getId().isEmpty() || item.getText().isEmpty()) {
            return;
        }
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_ID, item.getId());
        values.put(NEWS_AUTHOR_ADDRESS, item.getAuthorAddress());
        values.put(NEWS_AUTHOR_NICKNAME, item.getAuthorNickname());
        values.put(COL_TEXT, item.getText());
        values.put(COL_TIMESTAMP, item.getTimestamp());
        values.put(NEWS_SIGNATURE, item.getSignature());
        db.insertWithOnConflict(TABLE_NEWS, null, values, SQLiteDatabase.CONFLICT_IGNORE);
        db.execSQL("DELETE FROM " + TABLE_NEWS + " WHERE " + COL_ID + " NOT IN ("
                + "SELECT " + COL_ID + " FROM " + TABLE_NEWS
                + " ORDER BY " + COL_TIMESTAMP + " DESC, " + COL_ID + " DESC LIMIT "
                + MAX_NEWS + ")");
    }

    public boolean hasNews(String id) {
        if (id == null || id.isEmpty()) {
            return false;
        }
        try (Cursor cursor = getReadableDatabase().query(TABLE_NEWS,
                new String[]{COL_ID}, COL_ID + " = ?", new String[]{id},
                null, null, null, "1")) {
            return cursor.moveToFirst();
        }
    }

    @NonNull
    public List<NewsItem> getRecentNews(int limit) {
        List<NewsItem> result = new ArrayList<>();
        int safeLimit = Math.max(1, Math.min(limit, MAX_NEWS));
        String order = COL_TIMESTAMP + " DESC, " + COL_ID + " DESC";
        try (Cursor cursor = getReadableDatabase().query(TABLE_NEWS, null,
                null, null, null, null, order, String.valueOf(safeLimit))) {
            while (cursor.moveToNext()) {
                result.add(new NewsItem(
                        cursor.getString(cursor.getColumnIndexOrThrow(COL_ID)),
                        cursor.getString(cursor.getColumnIndexOrThrow(NEWS_AUTHOR_ADDRESS)),
                        cursor.getString(cursor.getColumnIndexOrThrow(NEWS_AUTHOR_NICKNAME)),
                        cursor.getString(cursor.getColumnIndexOrThrow(COL_TEXT)),
                        cursor.getLong(cursor.getColumnIndexOrThrow(COL_TIMESTAMP)),
                        cursor.getString(cursor.getColumnIndexOrThrow(NEWS_SIGNATURE))));
            }
        }
        return result;
    }

    // ==================== Groups ====================

    public void createGroup(Group group) {
        if (group == null || group.id.isEmpty()) {
            return;
        }
        ContentValues values = new ContentValues();
        values.put(COL_ID, group.id);
        values.put(COL_GROUP_NAME, group.name == null ? "" : group.name);
        values.put(COL_TOPIC_ID, group.topicId == null ? "" : group.topicId);
        values.put(COL_CREATED_AT, group.createdAt);
        getWritableDatabase().insertWithOnConflict(TABLE_GROUPS, null, values,
                SQLiteDatabase.CONFLICT_IGNORE);
    }

    public Group getGroupById(String groupId) {
        if (groupId == null || groupId.isEmpty()) {
            return null;
        }
        try (Cursor c = getReadableDatabase().query(TABLE_GROUPS, null,
                COL_ID + " = ?", new String[]{groupId}, null, null, null, "1")) {
            if (!c.moveToFirst()) {
                return null;
            }
            return rowToGroup(c);
        }
    }

    public Group getGroupByTopicId(String topicId) {
        if (topicId == null || topicId.isEmpty()) {
            return null;
        }
        try (Cursor c = getReadableDatabase().query(TABLE_GROUPS, null,
                COL_TOPIC_ID + " = ?", new String[]{topicId}, null, null, null, "1")) {
            if (!c.moveToFirst()) {
                return null;
            }
            return rowToGroup(c);
        }
    }

    @NonNull
    public List<Group> listGroups() {
        List<Group> result = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query(TABLE_GROUPS, null,
                null, null, null, null, COL_CREATED_AT + " DESC")) {
            while (c.moveToNext()) {
                result.add(rowToGroup(c));
            }
        }
        return result;
    }

    /** Вставляет/обновляет группу, обнаруженную через радар (без автоподписки). */
    public void upsertGroupFromDiscovery(String groupId, String name, String topicId) {
        Group existing = getGroupById(groupId);
        Group resolved = GroupManager.groupForDiscovery(existing, groupId, name, topicId,
                System.currentTimeMillis());
        if (resolved == null) {
            return;
        }
        if (existing == null) {
            createGroup(resolved);
        } else {
            updateGroupName(resolved.id, resolved.name);
        }
    }

    public void updateGroupName(String groupId, String name) {
        if (groupId == null || groupId.isEmpty()) {
            return;
        }
        ContentValues values = new ContentValues();
        values.put(COL_GROUP_NAME, name == null ? "" : name);
        getWritableDatabase().update(TABLE_GROUPS, values,
                COL_ID + " = ?", new String[]{groupId});
    }

    public void deleteGroup(String groupId) {
        if (groupId == null || groupId.isEmpty()) {
            return;
        }
        SQLiteDatabase db = getWritableDatabase();
        db.delete(TABLE_GROUP_MESSAGES, COL_GROUP_ID + " = ?", new String[]{groupId});
        db.delete(TABLE_GROUPS, COL_ID + " = ?", new String[]{groupId});
    }

    @NonNull
    public List<String> getGroupMemberIds(String groupId) {
        List<String> result = new ArrayList<>();
        if (groupId == null || groupId.isEmpty()) {
            return result;
        }
        try (Cursor c = getReadableDatabase().query(true, TABLE_GROUP_MESSAGES,
                new String[]{COL_SENDER_ID},
                COL_GROUP_ID + " = ?", new String[]{groupId},
                null, null, COL_SENDER_ID + " ASC", null)) {
            while (c.moveToNext()) {
                String sid = c.getString(c.getColumnIndexOrThrow(COL_SENDER_ID));
                if (sid != null && !sid.trim().isEmpty()) {
                    result.add(sid.trim());
                }
            }
        } catch (Throwable ignored) {
        }
        return result;
    }


    @NonNull
    private static Group rowToGroup(Cursor c) {
        return new Group(
                c.getString(c.getColumnIndexOrThrow(COL_ID)),
                c.getString(c.getColumnIndexOrThrow(COL_GROUP_NAME)),
                c.getString(c.getColumnIndexOrThrow(COL_TOPIC_ID)),
                c.getLong(c.getColumnIndexOrThrow(COL_CREATED_AT)));
    }

    /** Сохраняет сообщение группы. Возвращает rowId или -1 при дубликате/ошибке. */
    public long saveGroupMessage(String groupId, String senderId, String text,
                                 long timestamp, int status, String dedupKey) {
        if (groupId == null || groupId.isEmpty() || text == null || text.isEmpty()) {
            return -1L;
        }
        String dedup = dedupKey == null ? "" : dedupKey;
        if (!dedup.isEmpty() && hasGroupMessageDedup(groupId, dedup)) {
            return -1L;
        }
        ContentValues values = new ContentValues();
        values.put(COL_GROUP_ID, groupId);
        values.put(COL_SENDER_ID, senderId == null ? "" : senderId);
        values.put(COL_TEXT, text);
        values.put(COL_TIMESTAMP, timestamp > 0L ? timestamp : System.currentTimeMillis());
        values.put(COL_STATUS, status);
        values.put(COL_MSG_DEDUP, dedup);
        try {
            return getWritableDatabase().insertOrThrow(TABLE_GROUP_MESSAGES, null, values);
        } catch (Throwable ignored) {
            // уникальный индекс (group_id, dedup_key) ловит гонки
            return -1L;
        }
    }

    /** Сохраняет файловое сообщение группы (метаданные; filePath может быть пустым). */
    public long saveGroupFileMessage(String groupId, String senderId, String displayName,
                                     long timestamp, int status, String dedupKey,
                                     String filePath, long fileSize, String fileMime,
                                     String fileMsgId) {
        if (groupId == null || groupId.isEmpty()
                || fileMsgId == null || fileMsgId.isEmpty()) {
            return -1L;
        }
        String dedup = dedupKey == null ? "" : dedupKey;
        if (!dedup.isEmpty() && hasGroupMessageDedup(groupId, dedup)) {
            return -1L;
        }
        ContentValues values = new ContentValues();
        values.put(COL_GROUP_ID, groupId);
        values.put(COL_SENDER_ID, senderId == null ? "" : senderId);
        values.put(COL_TEXT, displayName == null ? "" : displayName);
        values.put(COL_TIMESTAMP, timestamp > 0L ? timestamp : System.currentTimeMillis());
        values.put(COL_STATUS, status);
        values.put(COL_MSG_DEDUP, dedup);
        values.put(COL_MESSAGE_TYPE, TYPE_FILE);
        values.put(COL_FILE_PATH, filePath == null ? "" : filePath);
        values.put(COL_FILE_SIZE, Math.max(0L, fileSize));
        values.put(COL_FILE_MIME, fileMime == null ? "" : fileMime);
        values.put(COL_FILE_MSG_ID, fileMsgId);
        try {
            return getWritableDatabase().insertOrThrow(TABLE_GROUP_MESSAGES, null, values);
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    public GroupMessage getGroupMessageByFileMsgId(String groupId, String fileMsgId) {
        if (groupId == null || groupId.isEmpty()
                || fileMsgId == null || fileMsgId.isEmpty()) {
            return null;
        }
        try (Cursor c = getReadableDatabase().query(TABLE_GROUP_MESSAGES, null,
                COL_GROUP_ID + " = ? AND " + COL_FILE_MSG_ID + " = ?",
                new String[]{groupId, fileMsgId}, null, null, null, "1")) {
            if (!c.moveToFirst()) {
                return null;
            }
            return rowToGroupMessage(c);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public int updateGroupFileLocalPath(String groupId, String fileMsgId, String localPath) {
        if (groupId == null || groupId.isEmpty()
                || fileMsgId == null || fileMsgId.isEmpty()) {
            return 0;
        }
        ContentValues values = new ContentValues();
        values.put(COL_FILE_PATH, localPath == null ? "" : localPath);
        try {
            return getWritableDatabase().update(TABLE_GROUP_MESSAGES, values,
                    COL_GROUP_ID + " = ? AND " + COL_FILE_MSG_ID + " = ?",
                    new String[]{groupId, fileMsgId});
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public boolean hasGroupMessageDedup(String groupId, String dedupKey) {
        if (groupId == null || groupId.isEmpty()
                || dedupKey == null || dedupKey.isEmpty()) {
            return false;
        }
        try (Cursor c = getReadableDatabase().query(TABLE_GROUP_MESSAGES,
                new String[]{COL_ID},
                COL_GROUP_ID + " = ? AND " + COL_MSG_DEDUP + " = ?",
                new String[]{groupId, dedupKey}, null, null, null, "1")) {
            return c.moveToFirst();
        } catch (Throwable ignored) {
            return false;
        }
    }

    @NonNull
    public List<GroupMessage> getGroupMessages(String groupId, int limit) {
        List<GroupMessage> result = new ArrayList<>();
        if (groupId == null || groupId.isEmpty()) {
            return result;
        }
        String order = COL_TIMESTAMP + " ASC, " + COL_ID + " ASC";
        String lim = limit > 0 ? String.valueOf(limit) : null;
        try (Cursor c = getReadableDatabase().query(TABLE_GROUP_MESSAGES, null,
                COL_GROUP_ID + " = ?", new String[]{groupId}, null, null, order, lim)) {
            while (c.moveToNext()) {
                result.add(rowToGroupMessage(c));
            }
        }
        return result;
    }

    @NonNull
    private static GroupMessage rowToGroupMessage(Cursor c) {
        return new GroupMessage(
                c.getLong(c.getColumnIndexOrThrow(COL_ID)),
                c.getString(c.getColumnIndexOrThrow(COL_GROUP_ID)),
                c.getString(c.getColumnIndexOrThrow(COL_SENDER_ID)),
                c.getString(c.getColumnIndexOrThrow(COL_TEXT)),
                c.getLong(c.getColumnIndexOrThrow(COL_TIMESTAMP)),
                c.getInt(c.getColumnIndexOrThrow(COL_STATUS)),
                safeColumnString(c, COL_MESSAGE_TYPE, TYPE_TEXT),
                safeColumnString(c, COL_FILE_PATH, ""),
                safeColumnLong(c, COL_FILE_SIZE, 0L),
                safeColumnString(c, COL_FILE_MIME, ""),
                safeColumnString(c, COL_FILE_MSG_ID, ""));
    }

    public static final class GroupMessage {
        public final long id;
        public final String groupId;
        public final String senderId;
        public final String text;
        public final long timestamp;
        public final int status;
        public final String messageType;
        public final String filePath;
        public final long fileSize;
        public final String fileMime;
        public final String fileMsgId;

        GroupMessage(long id, String groupId, String senderId, String text,
                     long timestamp, int status) {
            this(id, groupId, senderId, text, timestamp, status,
                    TYPE_TEXT, "", 0L, "", "");
        }

        GroupMessage(long id, String groupId, String senderId, String text,
                     long timestamp, int status, String messageType,
                     String filePath, long fileSize, String fileMime, String fileMsgId) {
            this.id = id;
            this.groupId = groupId;
            this.senderId = senderId;
            this.text = text;
            this.timestamp = timestamp;
            this.status = status;
            this.messageType = normalizeMessageType(messageType);
            this.filePath = filePath == null ? "" : filePath;
            this.fileSize = Math.max(0L, fileSize);
            this.fileMime = fileMime == null ? "" : fileMime;
            this.fileMsgId = fileMsgId == null ? "" : fileMsgId;
        }

        public boolean isOutgoing() {
            return SENDER_SELF.equals(senderId);
        }

        public boolean isFile() {
            return TYPE_FILE.equals(messageType);
        }
    }

    public static final class Message {
        public final long id;
        public final String peerId;
        public final String senderId;
        public final String text;
        public final long timestamp;
        public final boolean isRead;
        public final int status;
        public final long replyToId;
        public final String replyPreview;
        public final String messageType;
        public final String audioPath;
        public final String filePath;
        public final long fileSize;
        public final String fileMime;
        public final String fileMsgId;

        Message(long id, String peerId, String senderId, String text, long timestamp,
                boolean isRead, int status, long replyToId, String replyPreview,
                String messageType, String audioPath) {
            this(id, peerId, senderId, text, timestamp, isRead, status, replyToId, replyPreview,
                    messageType, audioPath, "", 0L, "", "");
        }

        Message(long id, String peerId, String senderId, String text, long timestamp,
                boolean isRead, int status, long replyToId, String replyPreview,
                String messageType, String audioPath,
                String filePath, long fileSize, String fileMime, String fileMsgId) {
            this.id = id;
            this.peerId = peerId;
            this.senderId = senderId;
            this.text = text;
            this.timestamp = timestamp;
            this.isRead = isRead;
            this.status = status;
            this.replyToId = replyToId;
            this.replyPreview = replyPreview == null ? "" : replyPreview;
            this.messageType = normalizeMessageType(messageType);
            this.audioPath = audioPath == null ? "" : audioPath;
            this.filePath = filePath == null ? "" : filePath;
            this.fileSize = Math.max(0L, fileSize);
            this.fileMime = fileMime == null ? "" : fileMime;
            this.fileMsgId = fileMsgId == null ? "" : fileMsgId;
        }

        public boolean isOutgoing() {
            return SENDER_SELF.equals(senderId);
        }

        public boolean isAudio() {
            return TYPE_AUDIO.equals(messageType);
        }

        public boolean isFile() {
            return TYPE_FILE.equals(messageType);
        }
    }
}
