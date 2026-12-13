package com.triger.poc

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.ArrayList

class ChatDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    companion object {
        const val SENDER_SELF = "me"

        const val STATUS_SENDING = 0
        const val STATUS_DELIVERED = 1
        const val STATUS_FAILED = 2

        /** Исходящее сообщение прочитано собеседником (read receipt). */
        const val STATUS_READ = 3

        /** Обычное текстовое сообщение. */
        const val TYPE_TEXT = "text"

        /** Голосовое сообщение: содержимое в audioPath. */
        const val TYPE_AUDIO = "audio"

        /** Файловое сообщение: метаданные/путь в file_* колонках. */
        const val TYPE_FILE = "file"

        private const val DB_NAME = "chat_history.db"
        private const val DB_VERSION = 11

        private const val TABLE_MESSAGES = "messages"
        private const val TABLE_NEWS = "news"
        private const val TABLE_PEER_PROFILES = "peer_profiles"
        private const val TABLE_GROUPS = "groups"
        private const val TABLE_GROUP_MESSAGES = "group_messages"
        private const val TABLE_REFERRALS = "referrals"
        private const val NEWS_AUTHOR_ADDRESS = "authorAddress"
        private const val NEWS_AUTHOR_NICKNAME = "authorNickname"
        private const val NEWS_SIGNATURE = "signature"
        private const val MAX_NEWS = 100
        private const val COL_ID = "id"
        private const val COL_PEER_ID = "peerId"
        private const val COL_SENDER_ID = "senderId"
        private const val COL_TEXT = "text"
        private const val COL_TIMESTAMP = "timestamp"
        private const val COL_IS_READ = "is_read"
        private const val COL_STATUS = "status"
        private const val COL_REPLY_TO_ID = "reply_to_id"
        private const val COL_REPLY_PREVIEW = "reply_preview"
        private const val COL_MESSAGE_TYPE = "messageType"
        private const val COL_AUDIO_PATH = "audioPath"
        private const val COL_ORIGINAL_TEXT = "original_text"
        private const val COL_SOURCE_LANG = "source_lang"
        private const val COL_TRANSLATED = "translated"
        private const val COL_USERNAME = "username"
        private const val COL_WALLET_ADDRESS = "walletAddress"
        private const val COL_FRAME = "frame"
        private const val COL_AVATAR = "avatar"
        private const val COL_UPDATED_AT = "updatedAt"

        private const val COL_GROUP_ID = "group_id"
        private const val COL_GROUP_NAME = "name"
        private const val COL_TOPIC_ID = "topic_id"
        private const val COL_CREATED_AT = "created_at"
        private const val COL_INVITER_ID = "inviter_id"
        private const val COL_INVITEE_ID = "invitee_id"
        private const val COL_REFERRAL_LEVEL = "level"
        private const val COL_MSG_DEDUP = "dedup_key"
        private const val COL_FILE_PATH = "file_path"
        private const val COL_FILE_SIZE = "file_size"
        private const val COL_FILE_MIME = "file_mime"
        private const val COL_FILE_MSG_ID = "file_msg_id"

        @Volatile
        private var instance: ChatDatabase? = null

        @JvmStatic
        fun getInstance(context: Context): ChatDatabase {
            if (instance == null) {
                synchronized(ChatDatabase::class.java) {
                    if (instance == null) {
                        instance = ChatDatabase(context)
                    }
                }
            }
            return instance!!
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE " + TABLE_MESSAGES + " ("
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
                + COL_TRANSLATED + " INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL(
            "CREATE INDEX idx_messages_peer_time ON " + TABLE_MESSAGES
                + " (" + COL_PEER_ID + ", " + COL_TIMESTAMP + ")"
        )
        createNewsTable(db)
        createPeerProfilesTable(db)
        createGroupsTable(db)
        createGroupMessagesTable(db)
        createReferralsTable(db)
    }

    private fun createReferralsTable(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS " + TABLE_REFERRALS + " ("
                + COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + COL_INVITER_ID + " TEXT NOT NULL, "
                + COL_INVITEE_ID + " TEXT NOT NULL UNIQUE, "
                + COL_REFERRAL_LEVEL + " INTEGER NOT NULL, "
                + COL_CREATED_AT + " INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_referrals_inviter ON " + TABLE_REFERRALS
                + " (" + COL_INVITER_ID + ")"
        )
    }

    private fun createGroupsTable(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS " + TABLE_GROUPS + " ("
                + COL_ID + " TEXT PRIMARY KEY, "
                + COL_GROUP_NAME + " TEXT NOT NULL, "
                + COL_TOPIC_ID + " TEXT NOT NULL UNIQUE, "
                + COL_CREATED_AT + " INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_groups_topic ON " + TABLE_GROUPS
                + " (" + COL_TOPIC_ID + ")"
        )
    }

    private fun createGroupMessagesTable(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS " + TABLE_GROUP_MESSAGES + " ("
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
                + COL_FILE_MSG_ID + " TEXT NOT NULL DEFAULT '')"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_group_messages_group_time ON "
                + TABLE_GROUP_MESSAGES + " (" + COL_GROUP_ID + ", " + COL_TIMESTAMP + ")"
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_group_messages_dedup ON "
                + TABLE_GROUP_MESSAGES + " (" + COL_GROUP_ID + ", " + COL_MSG_DEDUP + ") WHERE " + COL_MSG_DEDUP + " != ''"
        )
    }

    private fun createPeerProfilesTable(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS " + TABLE_PEER_PROFILES + " ("
                + COL_PEER_ID + " TEXT PRIMARY KEY, "
                + COL_USERNAME + " TEXT NOT NULL DEFAULT '', "
                + COL_WALLET_ADDRESS + " TEXT NOT NULL DEFAULT '', "
                + COL_FRAME + " TEXT NOT NULL DEFAULT '', "
                + COL_AVATAR + " TEXT NOT NULL DEFAULT '', "
                + COL_UPDATED_AT + " INTEGER NOT NULL DEFAULT 0)"
        )
    }

    private fun createNewsTable(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS " + TABLE_NEWS + " ("
                + COL_ID + " TEXT PRIMARY KEY, "
                + NEWS_AUTHOR_ADDRESS + " TEXT NOT NULL, "
                + NEWS_AUTHOR_NICKNAME + " TEXT NOT NULL DEFAULT '', "
                + COL_TEXT + " TEXT NOT NULL, "
                + COL_TIMESTAMP + " INTEGER NOT NULL, "
                + NEWS_SIGNATURE + " TEXT NOT NULL)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_news_time ON " + TABLE_NEWS
                + " (" + COL_TIMESTAMP + ")"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL(
                "ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_IS_READ + " INTEGER NOT NULL DEFAULT 0"
            )
            db.execSQL(
                "UPDATE " + TABLE_MESSAGES + " SET " + COL_IS_READ + " = 1 WHERE "
                    + COL_SENDER_ID + " = '" + SENDER_SELF + "'"
            )
        }
        if (oldVersion < 3) {
            db.execSQL(
                "ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_STATUS + " INTEGER NOT NULL DEFAULT " + STATUS_DELIVERED
            )
        }
        if (oldVersion < 4) {
            db.execSQL(
                "ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_REPLY_TO_ID + " INTEGER NOT NULL DEFAULT 0"
            )
            db.execSQL(
                "ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_REPLY_PREVIEW + " TEXT NOT NULL DEFAULT ''"
            )
        }
        if (oldVersion < 5) {
            db.execSQL(
                "ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_MESSAGE_TYPE + " TEXT NOT NULL DEFAULT '" + TYPE_TEXT + "'"
            )
            db.execSQL(
                "ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_AUDIO_PATH + " TEXT NOT NULL DEFAULT ''"
            )
        }
        if (oldVersion < 6) {
            db.execSQL(
                "ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_ORIGINAL_TEXT + " TEXT NOT NULL DEFAULT ''"
            )
            db.execSQL(
                "ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_SOURCE_LANG + " TEXT NOT NULL DEFAULT ''"
            )
            db.execSQL(
                "ALTER TABLE " + TABLE_MESSAGES + " ADD COLUMN "
                    + COL_TRANSLATED + " INTEGER NOT NULL DEFAULT 0"
            )
        }
        if (oldVersion < 7) {
            createNewsTable(db)
        }
        if (oldVersion < 8) {
            createPeerProfilesTable(db)
        }
        if (oldVersion < 9) {
            createGroupsTable(db)
            createGroupMessagesTable(db)
        }
        if (oldVersion < 10) {
            addColumnIfMissing(db, TABLE_MESSAGES, COL_FILE_PATH, "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, TABLE_MESSAGES, COL_FILE_SIZE, "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, TABLE_MESSAGES, COL_FILE_MIME, "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, TABLE_MESSAGES, COL_FILE_MSG_ID, "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, TABLE_GROUP_MESSAGES, COL_MESSAGE_TYPE, "TEXT NOT NULL DEFAULT 'text'")
            addColumnIfMissing(db, TABLE_GROUP_MESSAGES, COL_FILE_PATH, "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, TABLE_GROUP_MESSAGES, COL_FILE_SIZE, "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, TABLE_GROUP_MESSAGES, COL_FILE_MIME, "TEXT NOT NULL DEFAULT ''")
            addColumnIfMissing(db, TABLE_GROUP_MESSAGES, COL_FILE_MSG_ID, "TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 11) {
            createReferralsTable(db)
        }
    }

    private fun addColumnIfMissing(db: SQLiteDatabase, table: String, column: String, defSql: String) {
        try {
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + defSql)
        } catch (ignored: Throwable) {
            // колонка уже есть
        }
    }

    /** Сохраняет профиль пира, пришедший в __triger_profile__. */
    fun savePeerProfile(
        peerId: String?,
        username: String?,
        walletAddress: String?,
        frame: String?,
        avatarBase64: String?
    ) {
        if (peerId == null || peerId.isEmpty()) {
            return
        }
        val values = ContentValues()
        values.put(COL_PEER_ID, peerId)
        values.put(COL_USERNAME, username ?: "")
        values.put(COL_WALLET_ADDRESS, walletAddress ?: "")
        values.put(COL_FRAME, frame ?: "")
        values.put(COL_AVATAR, avatarBase64 ?: "")
        values.put(COL_UPDATED_AT, System.currentTimeMillis())
        val db = getWritableDatabase()
        try {
            db.insertWithOnConflict(
                TABLE_PEER_PROFILES, null, values,
                SQLiteDatabase.CONFLICT_REPLACE
            )
        } catch (ignored: Throwable) {
            android.util.Log.e("ChatDatabase", "Ignored exception in ChatDatabase", ignored)
        }
    }

    /** Base64 аватара пира из сохранённого профиля. */
    fun getPeerAvatarBase64(peerId: String?): String? {
        if (peerId == null || peerId.isEmpty()) {
            return ""
        }
        try {
            val db = getReadableDatabase()
            val cursor = db.query(
                TABLE_PEER_PROFILES, arrayOf(COL_AVATAR),
                COL_PEER_ID + "=?", arrayOf(peerId), null, null, null
            )
                ?: return ""
            try {
                return if (cursor.moveToFirst()) cursor.getString(0) else ""
            } finally {
                cursor.close()
            }
        } catch (t: Throwable) {
            return ""
        }
    }

    fun saveMessage(peerId: String?, senderId: String?, text: String?): Long {
        return saveMessage(peerId, senderId, text, STATUS_DELIVERED)
    }

    fun saveMessage(peerId: String?, senderId: String?, text: String?, status: Int): Long {
        return insert(peerId, senderId, text, true, status, 0, "", TYPE_TEXT, "")
    }

    fun saveMessage(
        peerId: String?,
        senderId: String?,
        text: String?,
        status: Int,
        replyToId: Long,
        replyPreview: String?
    ): Long {
        return insert(
            peerId, senderId, text, true, status, replyToId, replyPreview,
            TYPE_TEXT, ""
        )
    }

    /** Сохраняет исходящее голосовое сообщение (файл уже записан по audioPath). */
    fun saveAudioMessage(
        peerId: String?,
        senderId: String?,
        audioPath: String?,
        status: Int,
        replyToId: Long,
        replyPreview: String?
    ): Long {
        return insert(
            peerId, senderId, "", true, status, replyToId, replyPreview,
            TYPE_AUDIO, audioPath
        )
    }

    /** Сохраняет входящее сообщение как непрочитанное. */
    fun saveIncomingMessage(peerId: String?, senderId: String?, text: String?): Long {
        return saveIncomingMessage(peerId, senderId, text, 0, "")
    }

    fun saveIncomingMessage(
        peerId: String?,
        senderId: String?,
        text: String?,
        replyToId: Long,
        replyPreview: String?
    ): Long {
        return insert(
            peerId, senderId, text, false, STATUS_DELIVERED,
            replyToId, replyPreview, TYPE_TEXT, ""
        )
    }

    fun saveIncomingMessage(
        peerId: String?,
        senderId: String?,
        text: String?,
        replyToId: Long,
        replyPreview: String?,
        timestamp: Long
    ): Long {
        return insertAt(
            peerId, senderId, text, false, STATUS_DELIVERED,
            replyToId, replyPreview, TYPE_TEXT, "", timestamp
        )
    }

    /** Сохраняет входящее голосовое сообщение как непрочитанное. */
    fun saveIncomingAudioMessage(
        peerId: String?,
        senderId: String?,
        audioPath: String?,
        replyToId: Long,
        replyPreview: String?
    ): Long {
        return insert(
            peerId, senderId, "", false, STATUS_DELIVERED,
            replyToId, replyPreview, TYPE_AUDIO, audioPath
        )
    }

    /** Сохраняет исходящее файловое сообщение (файл уже скопирован в app storage). */
    fun saveFileMessage(
        peerId: String?,
        senderId: String?,
        displayName: String?,
        status: Int,
        replyToId: Long,
        replyPreview: String?,
        filePath: String?,
        fileSize: Long,
        fileMime: String?,
        fileMsgId: String?
    ): Long {
        return insertAt(
            peerId, senderId, displayName ?: "", true,
            status, replyToId, replyPreview, TYPE_FILE, "", System.currentTimeMillis(),
            filePath, fileSize, fileMime, fileMsgId
        )
    }

    /** Сохраняет входящее файловое сообщение (метаданные; байты могут прийти позже). */
    fun saveIncomingFileMessage(
        peerId: String?,
        senderId: String?,
        displayName: String?,
        replyToId: Long,
        replyPreview: String?,
        filePath: String?,
        fileSize: Long,
        fileMime: String?,
        fileMsgId: String?
    ): Long {
        return insertAt(
            peerId, senderId, displayName ?: "", false,
            STATUS_DELIVERED, replyToId, replyPreview, TYPE_FILE, "",
            System.currentTimeMillis(), filePath, fileSize, fileMime, fileMsgId
        )
    }

    fun getFileMessageByMsgId(fileMsgId: String?): Message? {
        if (fileMsgId == null || fileMsgId.isEmpty()) {
            return null
        }
        getReadableDatabase().query(
            TABLE_MESSAGES, null,
            COL_FILE_MSG_ID + " = ?", arrayOf(fileMsgId),
            null, null, null, "1"
        ).use { c ->
            if (!c.moveToFirst()) {
                return null
            }
            return rowToMessage(c)
        }
    }

    fun updateFileLocalPath(messageId: Long, localPath: String?) {
        val values = ContentValues()
        values.put(COL_FILE_PATH, localPath ?: "")
        getWritableDatabase().update(
            TABLE_MESSAGES, values,
            COL_ID + " = ?", arrayOf(messageId.toString())
        )
    }

    fun updateFileLocalPathByMsgId(fileMsgId: String?, localPath: String?) {
        if (fileMsgId == null || fileMsgId.isEmpty()) return
        val values = ContentValues()
        values.put(COL_FILE_PATH, localPath ?: "")
        getWritableDatabase().update(
            TABLE_MESSAGES, values,
            COL_FILE_MSG_ID + " = ?", arrayOf(fileMsgId)
        )
    }

    private fun insert(
        peerId: String?,
        senderId: String?,
        text: String?,
        read: Boolean,
        status: Int,
        replyToId: Long,
        replyPreview: String?,
        messageType: String?,
        audioPath: String?
    ): Long {
        return insertAt(
            peerId, senderId, text, read, status, replyToId,
            replyPreview, messageType, audioPath, System.currentTimeMillis()
        )
    }

    private fun insertAt(
        peerId: String?,
        senderId: String?,
        text: String?,
        read: Boolean,
        status: Int,
        replyToId: Long,
        replyPreview: String?,
        messageType: String?,
        audioPath: String?,
        timestamp: Long
    ): Long {
        return insertAt(
            peerId, senderId, text, read, status, replyToId, replyPreview,
            messageType, audioPath, timestamp, "", 0L, "", ""
        )
    }

    private fun insertAt(
        peerId: String?,
        senderId: String?,
        text: String?,
        read: Boolean,
        status: Int,
        replyToId: Long,
        replyPreview: String?,
        messageType: String?,
        audioPath: String?,
        timestamp: Long,
        filePath: String?,
        fileSize: Long,
        fileMime: String?,
        fileMsgId: String?
    ): Long {
        if (TYPE_TEXT == messageType && ChatManager.isTechnicalChatText(text)) {
            return -1L
        }
        val values = ContentValues()
        values.put(COL_PEER_ID, peerId ?: "")
        values.put(COL_SENDER_ID, senderId ?: "")
        values.put(COL_TEXT, text ?: "")
        values.put(COL_TIMESTAMP, if (timestamp > 0L) timestamp else System.currentTimeMillis())
        values.put(COL_IS_READ, if (read) 1 else 0)
        values.put(COL_STATUS, status)
        values.put(COL_REPLY_TO_ID, maxOf(replyToId, 0L))
        values.put(COL_REPLY_PREVIEW, replyPreview ?: "")
        values.put(COL_MESSAGE_TYPE, normalizeMessageType(messageType))
        values.put(COL_AUDIO_PATH, audioPath ?: "")
        values.put(COL_FILE_PATH, filePath ?: "")
        values.put(COL_FILE_SIZE, maxOf(0L, fileSize))
        values.put(COL_FILE_MIME, fileMime ?: "")
        values.put(COL_FILE_MSG_ID, fileMsgId ?: "")
        return getWritableDatabase().insert(TABLE_MESSAGES, null, values)
    }

    fun updateMessageStatus(messageId: Long, status: Int): Int {
        val values = ContentValues()
        values.put(COL_STATUS, status)
        return getWritableDatabase().update(
            TABLE_MESSAGES, values,
            COL_ID + " = ?", arrayOf(messageId.toString())
        )
    }

    /** Помечает все сообщения чата прочитанными. */
    fun markMessagesRead(peerId: String?): Int {
        if (peerId == null || peerId.isEmpty()) {
            return 0
        }
        val values = ContentValues()
        values.put(COL_IS_READ, 1)
        return getWritableDatabase().update(
            TABLE_MESSAGES, values,
            COL_PEER_ID + " = ? AND " + COL_IS_READ + " = 0",
            arrayOf(peerId)
        )
    }

    fun getMessages(peerId: String?): List<Message> {
        val result = ArrayList<Message>()
        val where = COL_PEER_ID + " = ?"
        val args = arrayOf(peerId ?: "")
        val order = COL_TIMESTAMP + " ASC, " + COL_ID + " ASC"
        getReadableDatabase().query(TABLE_MESSAGES, null, where, args, null, null, order).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(rowToMessage(cursor))
            }
        }
        return result
    }

    fun getAllMessages(): List<Message> {
        val result = ArrayList<Message>()
        val order = COL_TIMESTAMP + " ASC, " + COL_ID + " ASC"
        getReadableDatabase().query(TABLE_MESSAGES, null, null, null, null, null, order).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(rowToMessage(cursor))
            }
        }
        return result
    }

    /** Поиск по тексту сообщений чата (LIKE, без учёта регистра SQLite). */
    fun searchMessages(peerId: String?, query: String?): List<Message> {
        val result = ArrayList<Message>()
        if (query == null || query.trim().isEmpty()) {
            return result
        }
        val escaped = query.trim()
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
        val where = COL_PEER_ID + " = ? AND " + COL_TEXT + " LIKE ? ESCAPE '\\'"
        val args = arrayOf(
            peerId ?: "",
            "%" + escaped + "%"
        )
        val order = COL_TIMESTAMP + " DESC, " + COL_ID + " DESC"
        getReadableDatabase().query(TABLE_MESSAGES, null, where, args, null, null, order).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(rowToMessage(cursor))
            }
        }
        return result
    }

    private fun safeColumnString(cursor: Cursor, column: String, fallback: String): String {
        val idx = cursor.getColumnIndex(column)
        if (idx < 0 || cursor.isNull(idx)) return fallback
        val v = cursor.getString(idx)
        return v ?: fallback
    }

    private fun safeColumnLong(cursor: Cursor, column: String, fallback: Long): Long {
        val idx = cursor.getColumnIndex(column)
        if (idx < 0 || cursor.isNull(idx)) return fallback
        return cursor.getLong(idx)
    }

    private fun rowToMessage(cursor: Cursor): Message {
        return Message(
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
            safeColumnString(cursor, COL_FILE_MSG_ID, "")
        )
    }

    fun replaceAllMessages(messages: List<Message?>?) {
        val db = getWritableDatabase()
        db.beginTransaction()
        try {
            db.delete(TABLE_MESSAGES, null, null)
            if (messages != null) {
                for (message in messages) {
                    if (message == null || (!message.isAudio()
                            && ChatManager.isTechnicalChatText(message.text))
                    ) {
                        continue
                    }
                    val values = ContentValues()
                    values.put(COL_ID, maxOf(message.id, 0L))
                    values.put(COL_PEER_ID, message.peerId ?: "")
                    values.put(COL_SENDER_ID, message.senderId ?: "")
                    values.put(COL_TEXT, message.text ?: "")
                    values.put(COL_TIMESTAMP, message.timestamp)
                    values.put(COL_IS_READ, if (message.isRead) 1 else 0)
                    values.put(COL_STATUS, message.status)
                    values.put(COL_REPLY_TO_ID, maxOf(message.replyToId, 0L))
                    values.put(COL_REPLY_PREVIEW, message.replyPreview ?: "")
                    values.put(COL_MESSAGE_TYPE, normalizeMessageType(message.messageType))
                    values.put(COL_AUDIO_PATH, message.audioPath ?: "")
                    values.put(COL_FILE_PATH, message.filePath ?: "")
                    values.put(COL_FILE_SIZE, maxOf(0L, message.fileSize))
                    values.put(COL_FILE_MIME, message.fileMime ?: "")
                    values.put(COL_FILE_MSG_ID, message.fileMsgId ?: "")
                    db.insertWithOnConflict(
                        TABLE_MESSAGES, null, values,
                        SQLiteDatabase.CONFLICT_REPLACE
                    )
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getLastMessage(peerId: String?): Message? {
        val where = COL_PEER_ID + " = ?"
        val args = arrayOf(peerId ?: "")
        val order = COL_TIMESTAMP + " DESC, " + COL_ID + " DESC"
        getReadableDatabase().query(TABLE_MESSAGES, null, where, args, null, null, order, "1").use { cursor ->
            if (!cursor.moveToFirst()) {
                return null
            }
            return rowToMessage(cursor)
        }
    }

    /** Последнее сообщение, которое можно показать в предпросмотре чата. */
    fun getLastDisplayMessage(peerId: String?): Message? {
        val where = COL_PEER_ID + " = ?"
        val args = arrayOf(peerId ?: "")
        val order = COL_TIMESTAMP + " DESC, " + COL_ID + " DESC"
        getReadableDatabase().query(TABLE_MESSAGES, null, where, args, null, null, order, "20").use { cursor ->
            while (cursor.moveToNext()) {
                val message = rowToMessage(cursor)
                if (!message.isAudio() && ChatManager.isTechnicalChatText(message.text)) {
                    continue
                }
                return message
            }
        }
        return null
    }

    /**
     * Помечает исходящие сообщения (до момента upTo включительно) прочитанными
     * собеседником. Возвращает число обновлённых строк.
     */
    fun markOutgoingMessagesRead(peerId: String?, upToTimestamp: Long): Int {
        if (peerId == null || peerId.isEmpty() || upToTimestamp <= 0) {
            return 0
        }
        val values = ContentValues()
        values.put(COL_STATUS, STATUS_READ)
        return getWritableDatabase().update(
            TABLE_MESSAGES, values,
            COL_PEER_ID + " = ? AND " + COL_SENDER_ID + " = ? AND "
                + COL_TIMESTAMP + " <= ? AND " + COL_STATUS + " IN ("
                + STATUS_SENDING + ", " + STATUS_DELIVERED + ")",
            arrayOf(peerId, SENDER_SELF, upToTimestamp.toString())
        )
    }

    fun deleteChat(peerId: String?): Int {
        if (peerId == null || peerId.isEmpty()) {
            return 0
        }
        return getWritableDatabase().delete(
            TABLE_MESSAGES,
            COL_PEER_ID + " = ?", arrayOf(peerId)
        )
    }

    /** Метка времени последнего непрочитанного входящего сообщения чата (0 — нет таких). */
    fun getLastUnreadIncomingTimestamp(peerId: String?): Long {
        if (peerId == null || peerId.isEmpty()) {
            return 0L
        }
        val sql = "SELECT MAX(" + COL_TIMESTAMP + ") FROM " + TABLE_MESSAGES +
            " WHERE " + COL_PEER_ID + " = ? AND " + COL_IS_READ + " = 0" +
            " AND " + COL_SENDER_ID + " != ?"
        getReadableDatabase().rawQuery(sql, arrayOf(peerId, SENDER_SELF)).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getLong(0)
            }
        }
        return 0L
    }

    fun getConversationPeerIds(): List<String> {
        val result = ArrayList<String>()
        val sql = "SELECT " + COL_PEER_ID + ", MAX(" + COL_TIMESTAMP + ") AS last_ts" +
            " FROM " + TABLE_MESSAGES +
            " WHERE " + COL_PEER_ID + " IS NOT NULL AND " + COL_PEER_ID + " != ''" +
            " GROUP BY " + COL_PEER_ID +
            " ORDER BY last_ts DESC"
        getReadableDatabase().rawQuery(sql, null).use { cursor ->
            val peerIndex = cursor.getColumnIndexOrThrow(COL_PEER_ID)
            while (cursor.moveToNext()) {
                val peer = cursor.getString(peerIndex)
                if (peer != null && !peer.isEmpty()) {
                    result.add(peer)
                }
            }
        }
        return result
    }

    fun saveNews(item: NewsItem?) {
        if (item == null || item.id.isEmpty() || item.text.isEmpty()) {
            return
        }
        val db = getWritableDatabase()
        val values = ContentValues()
        values.put(COL_ID, item.id)
        values.put(NEWS_AUTHOR_ADDRESS, item.authorAddress)
        values.put(NEWS_AUTHOR_NICKNAME, item.authorNickname)
        values.put(COL_TEXT, item.text)
        values.put(COL_TIMESTAMP, item.timestamp)
        values.put(NEWS_SIGNATURE, item.signature)
        db.insertWithOnConflict(TABLE_NEWS, null, values, SQLiteDatabase.CONFLICT_IGNORE)
        db.execSQL(
            "DELETE FROM " + TABLE_NEWS + " WHERE " + COL_ID + " NOT IN ("
                + "SELECT " + COL_ID + " FROM " + TABLE_NEWS
                + " ORDER BY " + COL_TIMESTAMP + " DESC, " + COL_ID + " DESC LIMIT "
                + MAX_NEWS + ")"
        )
    }

    fun hasNews(id: String?): Boolean {
        if (id == null || id.isEmpty()) {
            return false
        }
        getReadableDatabase().query(
            TABLE_NEWS,
            arrayOf(COL_ID), COL_ID + " = ?", arrayOf(id),
            null, null, null, "1"
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    fun getRecentNews(limit: Int): List<NewsItem> {
        val result = ArrayList<NewsItem>()
        val safeLimit = maxOf(1, minOf(limit, MAX_NEWS))
        val order = COL_TIMESTAMP + " DESC, " + COL_ID + " DESC"
        getReadableDatabase().query(
            TABLE_NEWS, null,
            null, null, null, null, order, safeLimit.toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    NewsItem(
                        cursor.getString(cursor.getColumnIndexOrThrow(COL_ID)),
                        cursor.getString(cursor.getColumnIndexOrThrow(NEWS_AUTHOR_ADDRESS)),
                        cursor.getString(cursor.getColumnIndexOrThrow(NEWS_AUTHOR_NICKNAME)),
                        cursor.getString(cursor.getColumnIndexOrThrow(COL_TEXT)),
                        cursor.getLong(cursor.getColumnIndexOrThrow(COL_TIMESTAMP)),
                        cursor.getString(cursor.getColumnIndexOrThrow(NEWS_SIGNATURE))
                    )
                )
            }
        }
        return result
    }

    // ==================== Groups ====================

    fun createGroup(group: Group?) {
        if (group == null || group.id.isEmpty()) {
            return
        }
        val values = ContentValues()
        values.put(COL_ID, group.id)
        values.put(COL_GROUP_NAME, group.name ?: "")
        values.put(COL_TOPIC_ID, group.topicId ?: "")
        values.put(COL_CREATED_AT, group.createdAt)
        getWritableDatabase().insertWithOnConflict(
            TABLE_GROUPS, null, values,
            SQLiteDatabase.CONFLICT_IGNORE
        )
    }

    fun getGroupById(groupId: String?): Group? {
        if (groupId == null || groupId.isEmpty()) {
            return null
        }
        getReadableDatabase().query(
            TABLE_GROUPS, null,
            COL_ID + " = ?", arrayOf(groupId), null, null, null, "1"
        ).use { c ->
            if (!c.moveToFirst()) {
                return null
            }
            return rowToGroup(c)
        }
    }

    fun getGroupByTopicId(topicId: String?): Group? {
        if (topicId == null || topicId.isEmpty()) {
            return null
        }
        getReadableDatabase().query(
            TABLE_GROUPS, null,
            COL_TOPIC_ID + " = ?", arrayOf(topicId), null, null, null, "1"
        ).use { c ->
            if (!c.moveToFirst()) {
                return null
            }
            return rowToGroup(c)
        }
    }

    fun listGroups(): List<Group> {
        val result = ArrayList<Group>()
        getReadableDatabase().query(
            TABLE_GROUPS, null,
            null, null, null, null, COL_CREATED_AT + " DESC"
        ).use { c ->
            while (c.moveToNext()) {
                result.add(rowToGroup(c))
            }
        }
        return result
    }

    /** Вставляет/обновляет группу, обнаруженную через радар (без автоподписки). */
    fun upsertGroupFromDiscovery(groupId: String?, name: String?, topicId: String?) {
        val existing = getGroupById(groupId)
        val resolved = GroupManager.groupForDiscovery(
            existing, groupId, name, topicId,
            System.currentTimeMillis()
        )
        if (resolved == null) {
            return
        }
        if (existing == null) {
            createGroup(resolved)
        } else {
            updateGroupName(resolved.id, resolved.name)
        }
    }

    fun updateGroupName(groupId: String?, name: String?) {
        if (groupId == null || groupId.isEmpty()) {
            return
        }
        val values = ContentValues()
        values.put(COL_GROUP_NAME, name ?: "")
        getWritableDatabase().update(
            TABLE_GROUPS, values,
            COL_ID + " = ?", arrayOf(groupId)
        )
    }

    fun deleteGroup(groupId: String?) {
        if (groupId == null || groupId.isEmpty()) {
            return
        }
        val db = getWritableDatabase()
        db.delete(TABLE_GROUP_MESSAGES, COL_GROUP_ID + " = ?", arrayOf(groupId))
        db.delete(TABLE_GROUPS, COL_ID + " = ?", arrayOf(groupId))
    }

    fun getGroupMemberIds(groupId: String?): List<String> {
        val result = ArrayList<String>()
        if (groupId == null || groupId.isEmpty()) {
            return result
        }
        try {
            getReadableDatabase().query(
                true, TABLE_GROUP_MESSAGES,
                arrayOf(COL_SENDER_ID),
                COL_GROUP_ID + " = ?", arrayOf(groupId),
                null, null, COL_SENDER_ID + " ASC", null
            ).use { c ->
                while (c.moveToNext()) {
                    val sid = c.getString(c.getColumnIndexOrThrow(COL_SENDER_ID))
                    if (sid != null && !sid.trim().isEmpty()) {
                        result.add(sid.trim())
                    }
                }
            }
        } catch (ignored: Throwable) {
        }
        return result
    }

    private fun rowToGroup(c: Cursor): Group {
        return Group(
            c.getString(c.getColumnIndexOrThrow(COL_ID)),
            c.getString(c.getColumnIndexOrThrow(COL_GROUP_NAME)),
            c.getString(c.getColumnIndexOrThrow(COL_TOPIC_ID)),
            c.getLong(c.getColumnIndexOrThrow(COL_CREATED_AT))
        )
    }

    /** Сохраняет сообщение группы. Возвращает rowId или -1 при дубликате/ошибке. */
    fun saveGroupMessage(
        groupId: String?,
        senderId: String?,
        text: String?,
        timestamp: Long,
        status: Int,
        dedupKey: String?
    ): Long {
        if (groupId == null || groupId.isEmpty() || text == null || text.isEmpty()) {
            return -1L
        }
        val dedup = dedupKey ?: ""
        if (!dedup.isEmpty() && hasGroupMessageDedup(groupId, dedup)) {
            return -1L
        }
        val values = ContentValues()
        values.put(COL_GROUP_ID, groupId)
        values.put(COL_SENDER_ID, senderId ?: "")
        values.put(COL_TEXT, text)
        values.put(COL_TIMESTAMP, if (timestamp > 0L) timestamp else System.currentTimeMillis())
        values.put(COL_STATUS, status)
        values.put(COL_MSG_DEDUP, dedup)
        try {
            return getWritableDatabase().insertOrThrow(TABLE_GROUP_MESSAGES, null, values)
        } catch (ignored: Throwable) {
            // уникальный индекс (group_id, dedup_key) ловит гонки
            return -1L
        }
    }

    /** Сохраняет файловое сообщение группы (метаданные; filePath может быть пустым). */
    fun saveGroupFileMessage(
        groupId: String?,
        senderId: String?,
        displayName: String?,
        timestamp: Long,
        status: Int,
        dedupKey: String?,
        filePath: String?,
        fileSize: Long,
        fileMime: String?,
        fileMsgId: String?
    ): Long {
        if (groupId == null || groupId.isEmpty()
            || fileMsgId == null || fileMsgId.isEmpty()
        ) {
            return -1L
        }
        val dedup = dedupKey ?: ""
        if (!dedup.isEmpty() && hasGroupMessageDedup(groupId, dedup)) {
            return -1L
        }
        val values = ContentValues()
        values.put(COL_GROUP_ID, groupId)
        values.put(COL_SENDER_ID, senderId ?: "")
        values.put(COL_TEXT, displayName ?: "")
        values.put(COL_TIMESTAMP, if (timestamp > 0L) timestamp else System.currentTimeMillis())
        values.put(COL_STATUS, status)
        values.put(COL_MSG_DEDUP, dedup)
        values.put(COL_MESSAGE_TYPE, TYPE_FILE)
        values.put(COL_FILE_PATH, filePath ?: "")
        values.put(COL_FILE_SIZE, maxOf(0L, fileSize))
        values.put(COL_FILE_MIME, fileMime ?: "")
        values.put(COL_FILE_MSG_ID, fileMsgId)
        try {
            return getWritableDatabase().insertOrThrow(TABLE_GROUP_MESSAGES, null, values)
        } catch (ignored: Throwable) {
            return -1L
        }
    }

    fun getGroupMessageByFileMsgId(groupId: String?, fileMsgId: String?): GroupMessage? {
        if (groupId == null || groupId.isEmpty()
            || fileMsgId == null || fileMsgId.isEmpty()
        ) {
            return null
        }
        try {
            getReadableDatabase().query(
                TABLE_GROUP_MESSAGES, null,
                COL_GROUP_ID + " = ? AND " + COL_FILE_MSG_ID + " = ?",
                arrayOf(groupId, fileMsgId), null, null, null, "1"
            ).use { c ->
                if (!c.moveToFirst()) {
                    return null
                }
                return rowToGroupMessage(c)
            }
        } catch (ignored: Throwable) {
            return null
        }
    }

    fun updateGroupFileLocalPath(groupId: String?, fileMsgId: String?, localPath: String?): Int {
        if (groupId == null || groupId.isEmpty()
            || fileMsgId == null || fileMsgId.isEmpty()
        ) {
            return 0
        }
        val values = ContentValues()
        values.put(COL_FILE_PATH, localPath ?: "")
        try {
            return getWritableDatabase().update(
                TABLE_GROUP_MESSAGES, values,
                COL_GROUP_ID + " = ? AND " + COL_FILE_MSG_ID + " = ?",
                arrayOf(groupId, fileMsgId)
            )
        } catch (ignored: Throwable) {
            return 0
        }
    }

    fun hasGroupMessageDedup(groupId: String?, dedupKey: String?): Boolean {
        if (groupId == null || groupId.isEmpty()
            || dedupKey == null || dedupKey.isEmpty()
        ) {
            return false
        }
        try {
            getReadableDatabase().query(
                TABLE_GROUP_MESSAGES,
                arrayOf(COL_ID),
                COL_GROUP_ID + " = ? AND " + COL_MSG_DEDUP + " = ?",
                arrayOf(groupId, dedupKey), null, null, null, "1"
            ).use { c ->
                return c.moveToFirst()
            }
        } catch (ignored: Throwable) {
            return false
        }
    }

    fun getGroupMessages(groupId: String?, limit: Int): List<GroupMessage> {
        val result = ArrayList<GroupMessage>()
        if (groupId == null || groupId.isEmpty()) {
            return result
        }
        val order = COL_TIMESTAMP + " ASC, " + COL_ID + " ASC"
        val lim = if (limit > 0) limit.toString() else null
        getReadableDatabase().query(
            TABLE_GROUP_MESSAGES, null,
            COL_GROUP_ID + " = ?", arrayOf(groupId), null, null, order, lim
        ).use { c ->
            while (c.moveToNext()) {
                result.add(rowToGroupMessage(c))
            }
        }
        return result
    }

    /** Прямая реферальная связь: у приглашённого может быть только один пригласивший. */
    fun getReferral(inviteeId: String?): Referral? {
        val invitee = inviteeId?.trim().orEmpty()
        if (invitee.isEmpty()) {
            return null
        }
        return try {
            getReadableDatabase().query(
                TABLE_REFERRALS, null,
                COL_INVITEE_ID + " = ?", arrayOf(invitee),
                null, null, null, "1"
            ).use { c ->
                if (!c.moveToFirst()) null else rowToReferral(c)
            }
        } catch (ignored: Throwable) {
            null
        }
    }

    /**
     * Сохраняет связь. [level] — глубина приглашённого в дереве (1..3),
     * а процент выплаты определяется удалённостью от активного пользователя.
     * Возвращает false, если invitee уже привязан к другому коду.
     */
    fun saveReferral(
        inviterId: String?,
        inviteeId: String?,
        level: Int,
        createdAt: Long
    ): Boolean {
        val inviter = inviterId?.trim().orEmpty()
        val invitee = inviteeId?.trim().orEmpty()
        if (inviter.isEmpty() || invitee.isEmpty() || inviter == invitee) {
            return false
        }
        val values = ContentValues()
        values.put(COL_INVITER_ID, inviter)
        values.put(COL_INVITEE_ID, invitee)
        values.put(COL_REFERRAL_LEVEL, level.coerceIn(1, 3))
        values.put(COL_CREATED_AT, if (createdAt > 0L) createdAt else System.currentTimeMillis())
        return try {
            getWritableDatabase().insertWithOnConflict(
                TABLE_REFERRALS, null, values, SQLiteDatabase.CONFLICT_IGNORE
            ) != -1L
        } catch (ignored: Throwable) {
            false
        }
    }

    private fun rowToReferral(c: Cursor): Referral {
        return Referral(
            c.getLong(c.getColumnIndexOrThrow(COL_ID)),
            c.getString(c.getColumnIndexOrThrow(COL_INVITER_ID)),
            c.getString(c.getColumnIndexOrThrow(COL_INVITEE_ID)),
            c.getInt(c.getColumnIndexOrThrow(COL_REFERRAL_LEVEL)),
            c.getLong(c.getColumnIndexOrThrow(COL_CREATED_AT))
        )
    }

    class Referral {
        @JvmField
        val id: Long

        @JvmField
        val inviterId: String

        @JvmField
        val inviteeId: String

        @JvmField
        val level: Int

        @JvmField
        val createdAt: Long

        constructor(
            id: Long,
            inviterId: String?,
            inviteeId: String?,
            level: Int,
            createdAt: Long
        ) {
            this.id = id
            this.inviterId = inviterId ?: ""
            this.inviteeId = inviteeId ?: ""
            this.level = level
            this.createdAt = createdAt
        }
    }

    private fun rowToGroupMessage(c: Cursor): GroupMessage {
        return GroupMessage(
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
            safeColumnString(c, COL_FILE_MSG_ID, "")
        )
    }

    class GroupMessage {
        @JvmField
        val id: Long

        @JvmField
        val groupId: String?

        @JvmField
        val senderId: String?

        @JvmField
        val text: String?

        @JvmField
        val timestamp: Long

        @JvmField
        val status: Int

        @JvmField
        val messageType: String

        @JvmField
        val filePath: String

        @JvmField
        val fileSize: Long

        @JvmField
        val fileMime: String

        @JvmField
        val fileMsgId: String

        constructor(
            id: Long,
            groupId: String?,
            senderId: String?,
            text: String?,
            timestamp: Long,
            status: Int
        ) : this(
            id, groupId, senderId, text, timestamp, status,
            TYPE_TEXT, "", 0L, "", ""
        )

        constructor(
            id: Long,
            groupId: String?,
            senderId: String?,
            text: String?,
            timestamp: Long,
            status: Int,
            messageType: String?,
            filePath: String?,
            fileSize: Long,
            fileMime: String?,
            fileMsgId: String?
        ) {
            this.id = id
            this.groupId = groupId
            this.senderId = senderId
            this.text = text
            this.timestamp = timestamp
            this.status = status
            this.messageType = normalizeMessageType(messageType)
            this.filePath = filePath ?: ""
            this.fileSize = maxOf(0L, fileSize)
            this.fileMime = fileMime ?: ""
            this.fileMsgId = fileMsgId ?: ""
        }

        fun isOutgoing(): Boolean {
            return SENDER_SELF == senderId
        }

        fun isFile(): Boolean {
            return TYPE_FILE == messageType
        }
    }

    class Message {
        @JvmField
        val id: Long

        @JvmField
        val peerId: String?

        @JvmField
        val senderId: String?

        @JvmField
        val text: String?

        @JvmField
        val timestamp: Long

        @JvmField
        val isRead: Boolean

        @JvmField
        val status: Int

        @JvmField
        val replyToId: Long

        @JvmField
        val replyPreview: String

        @JvmField
        val messageType: String

        @JvmField
        val audioPath: String

        @JvmField
        val filePath: String

        @JvmField
        val fileSize: Long

        @JvmField
        val fileMime: String

        @JvmField
        val fileMsgId: String

        constructor(
            id: Long,
            peerId: String?,
            senderId: String?,
            text: String?,
            timestamp: Long,
            isRead: Boolean,
            status: Int,
            replyToId: Long,
            replyPreview: String?,
            messageType: String?,
            audioPath: String?
        ) : this(
            id, peerId, senderId, text, timestamp, isRead, status, replyToId, replyPreview,
            messageType, audioPath, "", 0L, "", ""
        )

        constructor(
            id: Long,
            peerId: String?,
            senderId: String?,
            text: String?,
            timestamp: Long,
            isRead: Boolean,
            status: Int,
            replyToId: Long,
            replyPreview: String?,
            messageType: String?,
            audioPath: String?,
            filePath: String?,
            fileSize: Long,
            fileMime: String?,
            fileMsgId: String?
        ) {
            this.id = id
            this.peerId = peerId
            this.senderId = senderId
            this.text = text
            this.timestamp = timestamp
            this.isRead = isRead
            this.status = status
            this.replyToId = replyToId
            this.replyPreview = replyPreview ?: ""
            this.messageType = normalizeMessageType(messageType)
            this.audioPath = audioPath ?: ""
            this.filePath = filePath ?: ""
            this.fileSize = maxOf(0L, fileSize)
            this.fileMime = fileMime ?: ""
            this.fileMsgId = fileMsgId ?: ""
        }

        fun isOutgoing(): Boolean {
            return SENDER_SELF == senderId
        }

        fun isAudio(): Boolean {
            return TYPE_AUDIO == messageType
        }

        fun isFile(): Boolean {
            return TYPE_FILE == messageType
        }
    }
}

private fun normalizeMessageType(messageType: String?): String {
    if (ChatDatabase.TYPE_AUDIO == messageType) return ChatDatabase.TYPE_AUDIO
    if (ChatDatabase.TYPE_FILE == messageType) return ChatDatabase.TYPE_FILE
    return ChatDatabase.TYPE_TEXT
}
