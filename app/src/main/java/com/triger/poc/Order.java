package com.triger.poc;

import org.json.JSONObject;
import org.web3j.crypto.ECKeyPair;

import com.triger.poc.shared.OrderStatus;
import com.triger.poc.shared.PaymentMethods;
import com.triger.poc.shared.ProtocolJson;
import com.triger.poc.shared.TradeSide;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Модель P2P-ордера обменника и её JSON-сериализация.
 */
public final class Order {
    public static final String TYPE_BUY = TradeSide.BUY;
    public static final String TYPE_SELL = TradeSide.SELL;
    public static final String STATUS_OPEN = OrderStatus.OPEN;
    public static final String STATUS_MATCHED = OrderStatus.MATCHED;
    public static final String STATUS_PAID = OrderStatus.PAID;
    public static final String STATUS_SETTLED = OrderStatus.SETTLED;
    public static final String STATUS_FILLED = OrderStatus.FILLED;
    public static final String STATUS_CANCELLED = OrderStatus.CANCELLED;
    public static final String STATUS_REFUNDED = OrderStatus.REFUNDED;

    public static final String PAYMENT_CARD = PaymentMethods.CARD;
    public static final String PAYMENT_SBP = PaymentMethods.SBP;
    public static final String PAYMENT_PHONE = PaymentMethods.PHONE;
    public static final String PAYMENT_PAYPAL = PaymentMethods.PAYPAL;
    public static final String PAYMENT_WISE = PaymentMethods.WISE;
    public static final String PAYMENT_OTHER = PaymentMethods.OTHER;

    /** Способы оплаты, поддерживаемые обменником. */
    public static final List<String> SUPPORTED_PAYMENT_METHODS = PaymentMethods.SUPPORTED;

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
        return TradeSide.isBuy(type);
    }

    public boolean isSell() {
        return TradeSide.isSell(type);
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
            object.put(ProtocolJson.ExchangeOrder.VALIDATOR, creatorAddress);
            object.put(ProtocolJson.ExchangeOrder.SIGNATURE, signature);
            object.put(ProtocolJson.ExchangeOrder.HASH, signingPayload());
            return BlockStorage.verifyBlockSignature(object);
        } catch (Throwable t) {
            return false;
        }
    }

    public JSONObject toJson() {
        JSONObject object = new JSONObject();
        try {
            object.put(ProtocolJson.ExchangeOrder.TYPE, ProtocolJson.ExchangeOrder.TYPE_VALUE);
            object.put(ProtocolJson.ExchangeOrder.ID, id);
            object.put(ProtocolJson.ExchangeOrder.CREATOR_ADDRESS, creatorAddress);
            object.put(ProtocolJson.ExchangeOrder.CREATOR_NICKNAME, creatorNickname);
            object.put(ProtocolJson.ExchangeOrder.ORDER_TYPE, type);
            object.put(ProtocolJson.ExchangeOrder.AMOUNT_TRG, amountTRG);
            object.put(ProtocolJson.ExchangeOrder.REMAINING_TRG, remainingAmountTRG);
            object.put(ProtocolJson.ExchangeOrder.PRICE_FIAT, priceFiat);
            object.put(ProtocolJson.ExchangeOrder.CURRENCY, currency);
            object.put(ProtocolJson.ExchangeOrder.PAYMENT_METHOD, paymentMethod);
            object.put(ProtocolJson.ExchangeOrder.PAYMENT_DETAILS, paymentDetails);
            object.put(ProtocolJson.ExchangeOrder.TIMESTAMP, timestamp);
            object.put(ProtocolJson.ExchangeOrder.STATUS, status);
            object.put(ProtocolJson.ExchangeOrder.ESCROW_ADDRESS, escrowAddress);
            object.put(ProtocolJson.ExchangeOrder.ESCROW_AMOUNT_TEXT, escrowAmountText);
            object.put(ProtocolJson.ExchangeOrder.DEAL_ID, dealId);
            object.put(ProtocolJson.ExchangeOrder.DEAL_AMOUNT_TEXT, dealAmountText);
            object.put(ProtocolJson.ExchangeOrder.DEAL_PRICE_TEXT, dealPriceText);
            object.put(ProtocolJson.ExchangeOrder.COUNTERPARTY_ADDRESS, counterpartyAddress);
            object.put(ProtocolJson.ExchangeOrder.SIGNATURE, signature);
            object.put(ProtocolJson.ExchangeOrder.PAID_AT, paidAt);
            object.put(ProtocolJson.ExchangeOrder.IS_MARKET_MAKER, isMarketMaker);
        } catch (Throwable ignored) {
            android.util.Log.e("Order", "Ignored exception in Order", ignored);
        }
        return object;
    }

    public static Order fromJson(JSONObject object) {
        if (object == null) {
            return null;
        }
        double amount = object.optDouble(ProtocolJson.ExchangeOrder.AMOUNT_TRG, 0.0);
        Order order = new Order(
                object.optString(ProtocolJson.ExchangeOrder.ID, ""),
                object.optString(ProtocolJson.ExchangeOrder.CREATOR_ADDRESS, ""),
                object.optString(ProtocolJson.ExchangeOrder.CREATOR_NICKNAME, ""),
                object.optString(ProtocolJson.ExchangeOrder.ORDER_TYPE, object.optString(ProtocolJson.ExchangeOrder.TYPE, "")),
                amount,
                object.optDouble(ProtocolJson.ExchangeOrder.REMAINING_TRG, amount),
                object.optDouble(ProtocolJson.ExchangeOrder.PRICE_FIAT, 0.0),
                object.optString(ProtocolJson.ExchangeOrder.CURRENCY, ""),
                object.optString(ProtocolJson.ExchangeOrder.PAYMENT_METHOD, ""),
                object.optString(ProtocolJson.ExchangeOrder.PAYMENT_DETAILS, ""),
                object.optString(ProtocolJson.ExchangeOrder.ESCROW_ADDRESS, ""),
                object.optLong(ProtocolJson.ExchangeOrder.TIMESTAMP, 0L),
                object.optString(ProtocolJson.ExchangeOrder.STATUS, STATUS_OPEN));
        order.setEscrow(object.optString(ProtocolJson.ExchangeOrder.ESCROW_ADDRESS, ""),
                object.optString(ProtocolJson.ExchangeOrder.ESCROW_AMOUNT_TEXT, ""));
        order.setDeal(object.optString(ProtocolJson.ExchangeOrder.DEAL_ID, ""),
                object.optString(ProtocolJson.ExchangeOrder.DEAL_AMOUNT_TEXT, ""),
                object.optString(ProtocolJson.ExchangeOrder.DEAL_PRICE_TEXT, ""),
                object.optString(ProtocolJson.ExchangeOrder.COUNTERPARTY_ADDRESS, ""));
        order.setSignature(object.optString(ProtocolJson.ExchangeOrder.SIGNATURE, ""));
        order.setMarketMaker(object.optBoolean(ProtocolJson.ExchangeOrder.IS_MARKET_MAKER, false));
        long paidAt = object.optLong(ProtocolJson.ExchangeOrder.PAID_AT, 0L);
        if (paidAt > 0L) {
            order.paidAt = paidAt;
        }
        return order;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
