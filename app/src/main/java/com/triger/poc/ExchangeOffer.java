package com.triger.poc;

import org.json.JSONObject;
import org.web3j.crypto.ECKeyPair;

import com.triger.poc.shared.Currencies;
import com.triger.poc.shared.ProtocolJson;
import com.triger.poc.shared.TradeSide;

import java.math.BigDecimal;

/** Объявление P2P-обменника TRG на фиат, подписанное создателем. */
public class ExchangeOffer {
    public static final String TYPE_SELL = TradeSide.SELL;
    public static final String TYPE_BUY = TradeSide.BUY;
    public static final String CURRENCY_RUB = Currencies.RUB;
    public static final String CURRENCY_USD = Currencies.USD;
    public static final String CURRENCY_EUR = Currencies.EUR;
    public static final String CURRENCY_KZT = Currencies.KZT;
    public static final String CURRENCY_UAH = Currencies.UAH;
    public static final String CURRENCY_BYN = Currencies.BYN;
    public static final String CURRENCY_TRY = Currencies.TRY;
    public static final String CURRENCY_CNY = Currencies.CNY;
    public static final String CURRENCY_INR = Currencies.INR;

    private final String id;
    private final String creatorAddress;
    private final String creatorNickname;
    private final String type;
    private final double amountTRG;
    private final double priceFiat;
    private final String currency;
    private final String paymentMethod;
    private final String paymentDetails;
    private final String escrowAddress;
    private final long timestamp;
    private final String signature;

    private String state = "";

    public ExchangeOffer(String id, String creatorAddress, String creatorNickname,
                         String type, double amountTRG, double priceFiat,
                         String currency, String paymentMethod, String paymentDetails,
                         String escrowAddress, long timestamp, String signature) {
        this.id = safe(id);
        this.creatorAddress = safe(creatorAddress);
        this.creatorNickname = safe(creatorNickname);
        this.type = safe(type);
        this.amountTRG = amountTRG;
        this.priceFiat = priceFiat;
        this.currency = safe(currency);
        this.paymentMethod = safe(paymentMethod);
        this.paymentDetails = safe(paymentDetails);
        this.escrowAddress = safe(escrowAddress);
        this.timestamp = timestamp;
        this.signature = safe(signature);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    public String getId() {
        return id;
    }

    public String getCreatorAddress() {
        return creatorAddress;
    }

    public String getCreatorNickname() {
        return creatorNickname;
    }

    public String getType() {
        return type;
    }

    public boolean isSell() {
        return TradeSide.isSell(type);
    }

    public double getAmountTRG() {
        return amountTRG;
    }

    public double getPriceFiat() {
        return priceFiat;
    }

    public String getCurrency() {
        return currency;
    }

    public String getPaymentMethod() {
        return paymentMethod;
    }

    public String getPaymentDetails() {
        return paymentDetails;
    }

    public String getEscrowAddress() {
        return escrowAddress;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public String getSignature() {
        return signature;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = safe(state);
    }

    public String amountText() {
        return BigDecimal.valueOf(amountTRG).stripTrailingZeros().toPlainString();
    }

    public String priceText() {
        return BigDecimal.valueOf(priceFiat).stripTrailingZeros().toPlainString();
    }

    public String signingPayload() {
        return id + "|" + creatorAddress + "|" + creatorNickname + "|" + type
                + "|" + amountText() + "|" + priceText() + "|" + currency
                + "|" + paymentMethod + "|" + paymentDetails + "|"
                + escrowAddress + "|" + timestamp;
    }

    public boolean verifySignature() {
        if (id.trim().isEmpty() || creatorAddress.trim().isEmpty()
                || signature.trim().isEmpty()) {
            return false;
        }
        try {
            JSONObject object = new JSONObject();
            object.put(ProtocolJson.ExchangeOffer.VALIDATOR, creatorAddress);
            object.put(ProtocolJson.ExchangeOffer.SIGNATURE, signature);
            object.put(ProtocolJson.ExchangeOffer.HASH, signingPayload());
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
            object.put(ProtocolJson.ExchangeOffer.TYPE, ProtocolJson.ExchangeOffer.TYPE_VALUE);
            object.put(ProtocolJson.ExchangeOffer.ID, id);
            object.put(ProtocolJson.ExchangeOffer.CREATOR_ADDRESS, creatorAddress);
            object.put(ProtocolJson.ExchangeOffer.CREATOR_NICKNAME, creatorNickname);
            object.put(ProtocolJson.ExchangeOffer.OFFER_TYPE, type);
            object.put(ProtocolJson.ExchangeOffer.AMOUNT_TRG, amountTRG);
            object.put(ProtocolJson.ExchangeOffer.PRICE_FIAT, priceFiat);
            object.put(ProtocolJson.ExchangeOffer.CURRENCY, currency);
            object.put(ProtocolJson.ExchangeOffer.PAYMENT_METHOD, paymentMethod);
            object.put(ProtocolJson.ExchangeOffer.PAYMENT_DETAILS, paymentDetails);
            object.put(ProtocolJson.ExchangeOffer.ESCROW_ADDRESS, escrowAddress);
            object.put(ProtocolJson.ExchangeOffer.TIMESTAMP, timestamp);
            object.put(ProtocolJson.ExchangeOffer.SIGNATURE, signature);
        } catch (Throwable ignored) {
            android.util.Log.e("ExchangeOffer", "Ignored exception in ExchangeOffer", ignored);
        }
        return object;
    }

    public static ExchangeOffer fromJson(JSONObject object) {
        if (object == null) {
            return null;
        }
        return new ExchangeOffer(
                object.optString(ProtocolJson.ExchangeOffer.ID, ""),
                object.optString(ProtocolJson.ExchangeOffer.CREATOR_ADDRESS, ""),
                object.optString(ProtocolJson.ExchangeOffer.CREATOR_NICKNAME, ""),
                object.optString(ProtocolJson.ExchangeOffer.OFFER_TYPE, object.optString(ProtocolJson.ExchangeOffer.TYPE, "")),
                object.optDouble(ProtocolJson.ExchangeOffer.AMOUNT_TRG, 0.0),
                object.optDouble(ProtocolJson.ExchangeOffer.PRICE_FIAT, 0.0),
                object.optString(ProtocolJson.ExchangeOffer.CURRENCY, ""),
                object.optString(ProtocolJson.ExchangeOffer.PAYMENT_METHOD, ""),
                object.optString(ProtocolJson.ExchangeOffer.PAYMENT_DETAILS, ""),
                object.optString(ProtocolJson.ExchangeOffer.ESCROW_ADDRESS, ""),
                object.optLong(ProtocolJson.ExchangeOffer.TIMESTAMP, 0L),
                object.optString(ProtocolJson.ExchangeOffer.SIGNATURE, ""));
    }
}
