package com.triger.poc.shared;

/** Каноническая строка, из которой вычисляется хэш блока. */
public final class BlockHashPayload {

    private BlockHashPayload() {
    }

    public static String build(int index, String prevHash, long timestamp,
                               String validator, String validatorDeviceId,
                               String validatorSimHash, String data) {
        return index
                + safe(prevHash)
                + timestamp
                + safe(validator)
                + safe(validatorDeviceId)
                + safe(validatorSimHash)
                + safe(data);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
