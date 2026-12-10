package com.triger.poc

/** Бросается, когда Android Keystore недоступен и запись секрета небезопасна. */
class SecureStorageUnavailableException : IllegalStateException("secure_storage_unavailable")
