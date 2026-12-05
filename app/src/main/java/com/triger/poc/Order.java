package com.triger.poc;

import org.json.JSONObject;
import org.web3j.crypto.ECKeyPair;

import com.triger.poc.shared.OrderStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Модель P2P-ордера обменника и её JSON-сериализация.
 */
public final class Order {
    public static final String TYPE_BUY = "BUY";
    public static final String TYPE_SELL = "SELL";
    public static final String STATUS_OPEN = OrderStatus.OPEN;
    public static final String STATUS_MATCHED = OrderStatus.MATCHED;
    public static final String STATUS_PAID = OrderStatus.PAID;
    public static final String STATUS_SETTLED = OrderStatus.SETTLED;
    public static final String STATUS_FILLED = OrderStatus.FILLED;
    public static final String STATUS_CANCELLED = OrderStatus.CANCELLED;
    public static final String STATUS_REFUNDED = OrderStatus.REFUNDED;

    public static final String PAYMENT_CARD = "CARD";
    public static final String PAYMENT_SBP = "SBP";
    public static final String PAYMENT_PHONE = "PHONE";
    public static final String PAYMENT_PAYPAL = "PAYPAL";
    public static final String PAYMENT_WISE = "WISE";
    public static final String PAYMENT_OTHER = "OTHER";

    /** Способы оплаты, поддерживаемые обменником. */
    public static final List<String> SUPPORTED_PAYMENT_METHODS =
            java.util.Collections.unmodifiableList(java.util.Arrays.asList(
                    PAYMENT_CARD,
                    PAYMENT_SBP,
                    PAYMENT_PHONE,
                    PAYMENT_PAYPAL,
                    PAYMENT_WISE,
                    PAYMENT_OTHER));

    private final String id;
    private String creatorAddress;
    private String creatorNickname;
    private String type;
    private double amountTRG;
    private double remainingAmountTRG;
    private double priceFiat;
    private String currency;
    private String paymentMethod;
    private String paymentDetails;
    private long timestamp;
    private String status;
    private String escrowAddress;
    private String escrowAmountText;
    private String dealId;
    private String dealAmountText;
    private String dealPriceText;
    private String counterpartyAddress;
    private String signature;
    private long paidAt;
    private boolean isMarketMaker;

    public Order(String id, String creatorAddress, String creatorNickname, String type,
                 double amountTRG, double remainingAmountTRG, double priceFiat,
                 String currency, String paymentMethod, String paymentDetails,
                 String escrowAddress, long timestamp, String status) {
        this.id = trim(id);
        this.creatorAddress = trim(creatorAddress);
        this.creatorNickname = trim(creatorNickname);
        this.type = trim(type).toUpperCase(java.util.Locale.US);
        this.amountTRG = amountTRG;
        this.remainingAmountTRG = remainingAmountTRG < 0.0 ? amountTRG : remainingAmountTRG;
        this.priceFiat = priceFiat;
        this.currency = trim(currency).toUpperCase(java.util.Locale.US);
        this.paymentMethod = trim(paymentMethod);
        this.paymentDetails = trim(paymentDetails);
        this.timestamp = timestamp;
        this.status = trim(status).isEmpty() ? STATUS_OPEN : trim(status);
        this.escrowAddress = trim(escrowAddress);
        this.escrowAmountText = "";
        this.dealId = "";
        this.dealAmountText = "";
        this.dealPriceText = "";
        this.counterpartyAddress = "";
        this.signature = "";
        this.paidAt = 0L;
        this.isMarketMaker = false;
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

    public boolean isBuy() {
        return TYPE_BUY.equals(type);
    }

    public boolean isSell() {
        return TYPE_SELL.equals(type);
    }

    public double getAmountTRG() {
        return amountTRG;
    }

    public double getRemainingTRG() {
        return remainingAmountTRG;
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

    public long getTimestamp() {
        return timestamp;
    }

    public String getStatus() {
        return status;
    }

    public String getEscrowAddress() {
        return escrowAddress;
    }

    public String getEscrowAmountText() {
        return escrowAmountText;
    }

    public String getDealId() {
        return dealId;
    }

    public String getDealAmountText() {
        return dealAmountText.isEmpty() ? amountText() : dealAmountText;
    }

    public String getDealPriceText() {
        return dealPriceText.isEmpty() ? priceText() : dealPriceText;
    }

    public String getCounterpartyAddress() {
        return counterpartyAddress;
    }

    public String getSignature() {
        return signature;
    }

    public long getPaidAt() {
        return paidAt;
    }

    public boolean isMarketMaker() {
        return isMarketMaker;
    }

    public void setMarketMaker(boolean value) {
        this.isMarketMaker = value;
    }

    public long getPaidAtOrTimestamp() {
        return paidAt > 0L ? paidAt : timestamp;
    }

    void setPaidAt(long value) {
        this.paidAt = value > 0L ? value : System.currentTimeMillis();
    }

    public boolean isOpen() {
        return STATUS_OPEN.equals(status) && remainingAmountTRG > 0.00000001;
    }

    public boolean isMatched() {
        return STATUS_MATCHED.equals(status);
    }

    public boolean isPaid() {
        return STATUS_PAID.equals(status);
    }

    public boolean isSettled() {
        return STATUS_SETTLED.equals(status);
    }

    public boolean isCancelled() {
        return STATUS_CANCELLED.equals(status);
    }

    public boolean isRefunded() {
        return STATUS_REFUNDED.equals(status);
    }

    public double unitPrice() {
        return amountTRG <= 0.0 ? 0.0 : priceFiat / amountTRG;
    }

    public String amountText() {
        return BigDecimal.valueOf(amountTRG).stripTrailingZeros().toPlainString();
    }

    public String remainingText() {
        return BigDecimal.valueOf(remainingAmountTRG)
                .stripTrailingZeros().toPlainString();
    }

    public String priceText() {
        return BigDecimal.valueOf(priceFiat).stripTrailingZeros().toPlainString();
    }

    void setStatus(String value) {
        this.status = trim(value);
    }

    void setEscrow(String address, String amountText) {
        this.escrowAddress = trim(address);
        this.escrowAmountText = trim(amountText);
    }

    void setDeal(String id, String amountText, String priceText,
                 String counterpartyAddress) {
        this.dealId = trim(id);
        this.dealAmountText = trim(amountText);
        this.dealPriceText = trim(priceText);
        this.counterpartyAddress = trim(counterpartyAddress);
    }

    void clearDeal() {
        this.dealId = "";
        this.dealAmountText = "";
        this.dealPriceText = "";
        this.counterpartyAddress = "";
    }

    void setSignature(String value) {
        this.signature = trim(value);
    }

    void fill(double value) {
        if (value <= 0.0 || remainingAmountTRG <= 0.0) {
            return;
        }
        double matched = Math.min(value, remainingAmountTRG);
        BigDecimal remaining = BigDecimal.valueOf(remainingAmountTRG - matched)
                .max(BigDecimal.ZERO)
                .setScale(8, RoundingMode.HALF_UP);
        this.remainingAmountTRG = remaining.doubleValue();
        if (this.remainingAmountTRG <= 0.00000001) {
            this.remainingAmountTRG = 0.0;
            this.status = STATUS_MATCHED;
        }
    }

    public String signingPayload() {
        return id + "|" + creatorAddress + "|" + creatorNickname + "|" + type
                + "|" + amountText() + "|" + priceText() + "|" + currency
                + "|" + paymentMethod + "|" + paymentDetails + "|"
                + escrowAddress + "|" + timestamp;
    }

    public void sign(ECKeyPair keyPair) {
        try {
            this.signature = BlockStorage.signBlockHash(signingPayload(), keyPair);
        } catch (Throwable t) {
            this.signature = "";
        }
    }

    public boolean verifySignature() {
        if (id.isEmpty() || creatorAddress.isEmpty() || signature.isEmpty()) {
            return false;
        }
        try {
            JSONObject object = new JSONObject();
            object.put("validator", creatorAddress);
            object.put("signature", signature);
            object.put("hash", signingPayload());
            return BlockStorage.verifyBlockSignature(object);
        } catch (Throwable t) {
            return false;
        }
    }

    public JSONObject toJson() {
        JSONObject object = new JSONObject();
        try {
            object.put("type", "P2P_EXCHANGE_ORDER");
            object.put("id", id);
            object.put("creatorAddress", creatorAddress);
            object.put("creatorNickname", creatorNickname);
            object.put("orderType", type);
            object.put("amountTRG", amountTRG);
            object.put("remainingTRG", remainingAmountTRG);
            object.put("priceFiat", priceFiat);
            object.put("currency", currency);
            object.put("paymentMethod", paymentMethod);
            object.put("paymentDetails", paymentDetails);
            object.put("timestamp", timestamp);
            object.put("status", status);
            object.put("escrowAddress", escrowAddress);
            object.put("escrowAmountText", escrowAmountText);
            object.put("dealId", dealId);
            object.put("dealAmountText", dealAmountText);
            object.put("dealPriceText", dealPriceText);
            object.put("counterpartyAddress", counterpartyAddress);
            object.put("signature", signature);
            object.put("paidAt", paidAt);
            object.put("isMarketMaker", isMarketMaker);
        } catch (Throwable ignored) {
            android.util.Log.e("Order", "Ignored exception in Order", ignored);
        }
        return object;
    }

    public static Order fromJson(JSONObject object) {
        if (object == null) {
            return null;
        }
        double amount = object.optDouble("amountTRG", 0.0);
        Order order = new Order(
                object.optString("id", ""),
                object.optString("creatorAddress", ""),
                object.optString("creatorNickname", ""),
                object.optString("orderType", object.optString("type", "")),
                amount,
                object.optDouble("remainingTRG", amount),
                object.optDouble("priceFiat", 0.0),
                object.optString("currency", ""),
                object.optString("paymentMethod", ""),
                object.optString("paymentDetails", ""),
                object.optString("escrowAddress", ""),
                object.optLong("timestamp", 0L),
                object.optString("status", STATUS_OPEN));
        order.setEscrow(object.optString("escrowAddress", ""),
                object.optString("escrowAmountText", ""));
        order.setDeal(object.optString("dealId", ""),
                object.optString("dealAmountText", ""),
                object.optString("dealPriceText", ""),
                object.optString("counterpartyAddress", ""));
        order.setSignature(object.optString("signature", ""));
        order.setMarketMaker(object.optBoolean("isMarketMaker", false));
        long paidAt = object.optLong("paidAt", 0L);
        if (paidAt > 0L) {
            order.paidAt = paidAt;
        }
        return order;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
