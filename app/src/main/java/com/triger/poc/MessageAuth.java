package com.triger.poc;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;
import org.web3j.crypto.ECKeyPair;
import org.web3j.crypto.Keys;
import org.web3j.crypto.Sign;
import org.web3j.utils.Numeric;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Подпись и проверка служебных P2P-сообщений (не транзакций). */
public final class MessageAuth {

    private static final String TAG = "MessageAuth";
    public static final String FIELD_SIG_R = "sigR";
    public static final String FIELD_SIG_S = "sigS";
    public static final String FIELD_SIG_V = "sigV";
    public static final String FIELD_SIGNER = "signerAddress";

    private MessageAuth() {
    }

    public static void sign(Context context, JSONObject obj, List<String> fields) {
        if (context == null || obj == null || fields == null || fields.isEmpty()) return;
        try {
            ECKeyPair keyPair = KeyManager.getOrCreateKeyPair(context);
            if (keyPair == null) return;
            String signer = TransferManager.normalizeAddress(
                    "0x" + Keys.getAddress(keyPair));
            obj.put(FIELD_SIGNER, signer);
            String message = signingMessage(obj, fields);
            Sign.SignatureData sig = Sign.signPrefixedMessage(
                    message.getBytes(StandardCharsets.UTF_8), keyPair);
            obj.put(FIELD_SIG_R, Numeric.toHexStringNoPrefixZeroPadded(
                    new BigInteger(1, sig.getR()), 64));
            obj.put(FIELD_SIG_S, Numeric.toHexStringNoPrefixZeroPadded(
                    new BigInteger(1, sig.getS()), 64));
            obj.put(FIELD_SIG_V, sig.getV()[0] & 0xFF);
        } catch (Throwable t) {
            Log.w(TAG, "sign failed", t);
        }
    }

    public static boolean verify(JSONObject obj, List<String> fields, String expectedSigner) {
        if (obj == null || fields == null || fields.isEmpty()) return false;
        try {
            String signer = TransferManager.normalizeAddress(
                    obj.optString(FIELD_SIGNER, ""));
            String expected = TransferManager.normalizeAddress(expectedSigner);
            if (signer.isEmpty()) return false;
            if (!expected.isEmpty() && !signer.equals(expected)) return false;
            String rHex = obj.optString(FIELD_SIG_R, "");
            String sHex = obj.optString(FIELD_SIG_S, "");
            int v = obj.optInt(FIELD_SIG_V, -1);
            if (rHex.isEmpty() || sHex.isEmpty() || v < 0) return false;
            Sign.SignatureData signature = new Sign.SignatureData(
                    (byte) v, Numeric.hexStringToByteArray(pad64(rHex)),
                    Numeric.hexStringToByteArray(pad64(sHex)));
            String message = signingMessage(obj, fields);
            BigInteger publicKey = Sign.signedPrefixedMessageToKey(
                    message.getBytes(StandardCharsets.UTF_8), signature);
            String recovered = TransferManager.normalizeAddress(
                    "0x" + Keys.getAddress(publicKey));
            return recovered.equals(signer);
        } catch (Throwable t) {
            Log.w(TAG, "verify failed", t);
            return false;
        }
    }

    public static String signingMessage(JSONObject obj, List<String> fields) {
        StringBuilder sb = new StringBuilder("TRIGER_MSG_V1");
        List<String> safeFields = fields == null ? Collections.emptyList() : fields;
        for (String field : safeFields) {
            sb.append('|').append(field == null ? "" : field).append('=')
                    .append(value(obj, field));
        }
        return sb.toString();
    }

    private static String value(JSONObject obj, String field) {
        if (obj == null || field == null) return "";
        Object v = obj.opt(field);
        return v == null ? "" : String.valueOf(v);
    }

    private static String pad64(String hex) {
        String v = hex == null ? "" : hex.trim();
        if (v.startsWith("0x") || v.startsWith("0X")) v = v.substring(2);
        StringBuilder sb = new StringBuilder(64);
        for (int i = v.length(); i < 64; i++) sb.append('0');
        sb.append(v);
        if (sb.length() > 64) return sb.substring(sb.length() - 64);
        return sb.toString();
    }
}
