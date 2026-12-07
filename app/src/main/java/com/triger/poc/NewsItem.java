package com.triger.poc;

import com.triger.poc.shared.ProtocolJson;
import org.json.JSONObject;
import org.web3j.crypto.ECKeyPair;

public class NewsItem {
    private static final int MAX_ID_LENGTH = 128;
    private static final int MAX_NICKNAME_LENGTH = 100;
    private static final int MAX_TEXT_LENGTH = 500;

    private final String id;
    private final String authorAddress;
    private final String authorNickname;
    private final String text;
    private final long timestamp;
    private final String signature;

    public NewsItem(String id, String authorAddress, String authorNickname, String text,
                    long timestamp, String signature) {
        this.id = id == null ? "" : id;
        this.authorAddress = authorAddress == null ? "" : authorAddress;
        this.authorNickname = authorNickname == null ? "" : authorNickname;
        this.text = text == null ? "" : text;
        this.timestamp = timestamp;
        this.signature = signature == null ? "" : signature;
    }

    public String getId() {
        return id;
    }

    public String getAuthorAddress() {
        return authorAddress;
    }

    public String getAuthorNickname() {
        return authorNickname;
    }

    public String getText() {
        return text;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public String getSignature() {
        return signature;
    }

    public NewsItem withSignature(String value) {
        return new NewsItem(id, authorAddress, authorNickname, text, timestamp, value);
    }

    public String signingPayload() {
        return id + "|" + authorAddress + "|" + authorNickname + "|" + text + "|" + timestamp;
    }

    public boolean isValid() {
        if (id.isEmpty() || id.length() > MAX_ID_LENGTH
                || text.isEmpty() || text.length() > MAX_TEXT_LENGTH
                || authorNickname.length() > MAX_NICKNAME_LENGTH
                || timestamp <= 0L
                || !TransferManager.isValidAddress(authorAddress)) {
            return false;
        }
        return verifySignature();
    }

    public boolean verifySignature() {
        if (id.trim().isEmpty() || authorAddress.trim().isEmpty()
                || signature.trim().isEmpty()) {
            return false;
        }
        try {
            JSONObject object = new JSONObject();
            object.put(ProtocolJson.News.VALIDATOR, authorAddress);
            object.put(ProtocolJson.News.SIGNATURE, signature);
            object.put(ProtocolJson.News.HASH, signingPayload());
            return BlockStorage.verifyBlockSignature(object);
        } catch (Throwable t) {
            return false;
        }
    }

    public static String sign(String payload, ECKeyPair keyPair) throws Exception {
        return BlockStorage.signBlockHash(payload, keyPair);
    }

    public JSONObject toJson() {
        JSONObject object = new JSONObject();
        try {
            object.put(ProtocolJson.News.TYPE, ProtocolJson.News.TYPE_VALUE);
            object.put(ProtocolJson.News.ID, id);
            object.put(ProtocolJson.News.AUTHOR_ADDRESS, authorAddress);
            object.put(ProtocolJson.News.AUTHOR_NICKNAME, authorNickname);
            object.put(ProtocolJson.News.TEXT, text);
            object.put(ProtocolJson.News.TIMESTAMP, timestamp);
            object.put(ProtocolJson.News.SIGNATURE, signature);
        } catch (Throwable ignored) {
            android.util.Log.e("NewsItem", "Ignored exception in NewsItem", ignored);
        }
        return object;
    }

    public static NewsItem fromJson(JSONObject object) {
        if (object == null) {
            return null;
        }
        return new NewsItem(
                object.optString(ProtocolJson.News.ID, ""),
                object.optString(ProtocolJson.News.AUTHOR_ADDRESS, ""),
                object.optString(ProtocolJson.News.AUTHOR_NICKNAME, ""),
                object.optString(ProtocolJson.News.TEXT, ""),
                object.optLong(ProtocolJson.News.TIMESTAMP, 0L),
                object.optString(ProtocolJson.News.SIGNATURE, ""));
    }
}
