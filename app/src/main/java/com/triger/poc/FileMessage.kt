package com.triger.poc

/** Метаданные файлового сообщения (байты хранятся на диске, не в БД). */
class FileMessage(
    msgId: String?,
    name: String?,
    size: Long,
    mime: String?,
    sha256: String?,
    localPath: String?
) {
    @JvmField
    val msgId: String = msgId ?: ""

    @JvmField
    val name: String = name ?: ""

    @JvmField
    val size: Long = size.coerceAtLeast(0L)

    @JvmField
    val mime: String = mime ?: ""

    @JvmField
    val sha256: String = sha256 ?: ""

    @JvmField
    val localPath: String = localPath ?: ""

    fun isValidSize(): Boolean = size > 0L && size <= MAX_FILE_BYTES

    override fun toString(): String = "FileMessage{$msgId,$name,$size,$mime}"

    companion object {
        const val MAX_FILE_BYTES: Long = 10L * 1024L * 1024L
        const val CHUNK_SIZE: Int = 64 * 1024
    }
}
