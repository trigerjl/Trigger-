package com.triger.poc;

import com.triger.poc.shared.ProtocolJson;
import org.json.JSONObject;
import org.web3j.crypto.ECKeyPair;

import java.math.BigDecimal;

/** Заявка на обмен по объявлению P2P-обменника. */
public class ExchangeRequest {
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_PAID = "PAID";
    public static final String STATUS_CONFIRMED = "CONFIRMED";
    public static final String STATUS_CANCELLED = "CANCELLED";

    private final String id;
    private final String offerId;
    private final String type;
    private final String buyerAddress;
    private final String sellerAddress;
    private final double amountTRG;
    private final double priceFiat;
    private final String currency;
    private final String paymentMethod;
    private final String paymentDetails;
    private final String escrowAddress;
    private final long timestamp;
    private final String signature;

    private String status = STATUS_PENDING;

    public ExchangeRequest(String id, String offerId, String type,
                           String buyerAddress, String sellerAddress,
                           double amountTRG, double priceFiat, String currency,
                           String paymentMethod, String paymentDetails,
                           String escrowAddress, long timestamp, String signature) {
        this.id = safe(id);
        this.offerId = safe(offerId);
        this.type = safe(type);
        this.buyerAddress = safe(buyerAddress);
        this.sellerAddress = safe(sellerAddress);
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

    public String getOfferId() {
        return offerId;
    }

    public String getType() {
        return type;
    }

    public boolean isSell() {
        return ExchangeOffer.TYPE_SELL.equals(type);
    }

    public String getBuyerAddress() {
        return buyerAddress;
    }

    public String getSellerAddress() {
        return sellerAddress;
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

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = safe(status);
    }

    /** Адрес инициатора заявки: покупатель TRG для SELL и продавец TRG для BUY. */
    public String initiatorAddress() {
        return isSell() ? buyerAddress : sellerAddress;
    }

    public String amountText() {
        return BigDecimal.valueOf(amountTRG).stripTrailingZeros().toPlainString();
    }

    public String priceText() {
        return BigDecimal.valueOf(priceFiat).stripTrailingZeros().toPlainString();
    }

    public String signingPayload() {
        return id + "|" + offerId + "|" + type + "|" + buyerAddress + "|"
                + sellerAddress + "|" + amountText() + "|" + priceText() + "|"
                + currency + "|" + paymentMethod + "|" + paymentDetails + "|"
                + escrowAddress + "|" + timestamp;
    }

    public boolean verifySignature() {
        if (id.trim().isEmpty() || initiatorAddress().trim().isEmpty()
                || signature.trim().isEmpty()) {
            return false;
        }
        try {
            JSONObject object = new JSONObject();
            object.put(ProtocolJson.ExchangeRequest.VALIDATOR, initiatorAddress());
            object.put(ProtocolJson.ExchangeRequest.SIGNATURE, signature);
            object.put(ProtocolJson.ExchangeRequest.HASH, signingPayload());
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
            object.put(ProtocolJson.ExchangeRequest.TYPE, ProtocolJson.ExchangeRequest.TYPE_VALUE);
            object.put(ProtocolJson.ExchangeRequest.ID, id);
            object.put(ProtocolJson.ExchangeRequest.OFFER_ID, offerId);
            object.put(ProtocolJson.ExchangeRequest.REQUEST_TYPE, type);
            object.put(ProtocolJson.ExchangeRequest.BUYER_ADDRESS, buyerAddress);
            object.put(ProtocolJson.ExchangeRequest.SELLER_ADDRESS, sellerAddress);
            object.put(ProtocolJson.ExchangeRequest.AMOUNT_TRG, amountTRG);
            object.put(ProtocolJson.ExchangeRequest.PRICE_FIAT, priceFiat);
            object.put(ProtocolJson.ExchangeRequest.CURRENCY, currency);
            object.put(ProtocolJson.ExchangeRequest.PAYMENT_METHOD, paymentMethod);
            object.put(ProtocolJson.ExchangeRequest.PAYMENT_DETAILS, paymentDetails);
            object.put(ProtocolJson.ExchangeRequest.ESCROW_ADDRESS, escrowAddress);
            object.put(ProtocolJson.ExchangeRequest.TIMESTAMP, timestamp);
            object.put(ProtocolJson.ExchangeRequest.SIGNATURE, signature);
        } catch (Throwable ignored) {
            android.util.Log.e("ExchangeRequest", "Ignored exception in ExchangeRequest", ignored);
        }
        return object;
    }

    public static ExchangeRequest fromJson(JSONObject object) {
        if (object == null) {
            return null;
        }
        return new ExchangeRequest(
                object.optString(ProtocolJson.ExchangeRequest.ID, ""),
                object.optString(ProtocolJson.ExchangeRequest.OFFER_ID, ""),
                object.optString(ProtocolJson.ExchangeRequest.REQUEST_TYPE, object.optString(ProtocolJson.ExchangeRequest.TYPE, "")),
                object.optString(ProtocolJson.ExchangeRequest.BUYER_ADDRESS, ""),
                object.optString(ProtocolJson.ExchangeRequest.SELLER_ADDRESS, ""),
                object.optDouble(ProtocolJson.ExchangeRequest.AMOUNT_TRG, 0.0),
                object.optDouble(ProtocolJson.ExchangeRequest.PRICE_FIAT, 0.0),
                object.optString(ProtocolJson.ExchangeRequest.CURRENCY, ""),
                object.optString(ProtocolJson.ExchangeRequest.PAYMENT_METHOD, ""),
                object.optString(ProtocolJson.ExchangeRequest.PAYMENT_DETAILS, ""),
                object.optString(ProtocolJson.ExchangeRequest.ESCROW_ADDRESS, ""),
                object.optLong(ProtocolJson.ExchangeRequest.TIMESTAMP, 0L),
                object.optString(ProtocolJson.ExchangeRequest.SIGNATURE, ""));
    }
}
