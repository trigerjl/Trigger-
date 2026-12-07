package com.triger.poc;

/** Бросается, когда Android Keystore недоступен и запись секрета небезопасна. */
public class SecureStorageUnavailableException extends IllegalStateException {
    public SecureStorageUnavailableException() {
        super("secure_storage_unavailable");
    }
}
