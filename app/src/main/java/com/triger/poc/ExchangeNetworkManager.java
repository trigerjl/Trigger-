package com.triger.poc;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import com.triger.poc.shared.TradeStateMachine;

import java.util.Arrays;
import java.util.List;

/**
 * Сетевая часть P2P-обменника: сериализация, отправка и обработка
 * пакетов ордеров и их статусов.
 */
public class ExchangeNetworkManager {
    private static final String TAG = "ExchangeNetworkManager";

    public static final String P2P_ORDER_PREFIX = "P2P_ORDER:";
    public static final String P2P_ORDER_STATUS_PREFIX = "P2P_ORDER_STATUS:";

    private static final String P2P_EXCHANGE_PREFIX = "P2P_EXCHANGE:";
    private static final String P2P_EXCHANGE_REQUEST_PREFIX = "P2P_EXCHANGE_REQUEST:";
    private static final String P2P_DISPUTE_PREFIX = "P2P_DISPUTE:";

    private static final List<String> ORDER_SIGN_FIELDS = Arrays.asList(
            "id", "creatorAddress", "creatorNickname", "orderType",
            "amountTRG", "remainingTRG", "priceFiat", "currency", "paymentMethod",
            "paymentDetails", "timestamp", "status", "escrowAddress", "escrowAmountText",
            "dealId", "dealAmountText", "dealPriceText", "counterpartyAddress", "paidAt");
    private static final List<String> ORDER_STATUS_SIGN_FIELDS = Arrays.asList(
            "type", "orderId", "dealId", "status", "deviceId", "timestamp");

    /** Получает распарсенные ордера и события статусов для локального хранения. */
    public interface OnIncomingOrderListener {
        Order getOrder(String orderId);

        void saveIncomingOrder(Order order);

        List<Order> getOrdersForDeal(String dealId);

        Order getOrderByDealId(String dealId, boolean sell);

        void updateDealStatus(String dealId, String status);

        void finalizeDealOrders(String dealId, String status);

        void onFiatPaidReceived(String dealId, String senderPeerId);

        void notifyExchangeChanged();
    }

    private final Context context;
    private final IrohNode irohNode;
    private final OnIncomingOrderListener listener;

    public ExchangeNetworkManager(Context context) {
        this(context, null);
    }

    public ExchangeNetworkManager(Context context, OnIncomingOrderListener listener) {
        this.context = context == null ? null : context.getApplicationContext();
        this.irohNode = IrohNode.getInstance();
        this.listener = listener;
    }

    public static List<String> orderSignFields() {
        return ORDER_SIGN_FIELDS;
    }

    public void broadcastOrder(Order order) {
        if (order == null || !isValidOrder(order)) {
            return;
        }
        JSONObject json = order.toJson();
        if (!json.has(MessageAuth.FIELD_SIG_R)) {
            MessageAuth.sign(context, json, ORDER_SIGN_FIELDS);
        }
        irohNode.broadcastOrder(json);
    }

    public JSONObject orderStatusJson(String orderId, String dealId, String status) {
        JSONObject object = new JSONObject();
        try {
            object.put("type", "P2P_EXCHANGE_ORDER_STATUS");
            object.put("orderId", orderId);
            object.put("dealId", dealId);
            object.put("status", status);
            object.put("deviceId", DeviceIdentity.getOrCreateDeviceId(context));
            object.put("timestamp", System.currentTimeMillis());
            MessageAuth.sign(context, object, ORDER_STATUS_SIGN_FIELDS);
        } catch (Throwable ignored) {
            android.util.Log.e("ExchangeNetworkManager", "Ignored exception in ExchangeNetworkManager", ignored);
        }
        return object;
    }

    public void broadcastStatus(JSONObject status) {
        if (status == null) {
            return;
        }
        String payload = P2P_ORDER_STATUS_PREFIX + status;
        for (String peer : irohNode.getConnectedPeers()) {
            irohNode.sendMessage(peer, payload);
        }
    }

    public void broadcastStatus(String orderId, String dealId, String status) {
        broadcastStatus(orderStatusJson(orderId, dealId, status));
    }

    public boolean handleIncomingExchangeOrder(String from, String payload) {
        if (payload == null) {
            return false;
        }
        try {
            return handleIncomingOrder(new JSONObject(payload));
        } catch (Throwable t) {
            Log.w(TAG, "Exchange: invalid order from " + from, t);
            return false;
        }
    }

    public boolean handleIncomingOrder(JSONObject json) {
        if (json == null) {
            return false;
        }
        Order incoming = Order.fromJson(json);
        if (!isValidOrder(incoming)) {
            Log.w(TAG, "rejected invalid exchange order");
            return false;
        }
        if (!MessageAuth.verify(json, ORDER_SIGN_FIELDS, incoming.getCreatorAddress())) {
            Log.w(TAG, "rejected unsigned/invalid exchange order: " + incoming.getId());
            return false;
        }
        if (listener == null) {
            return false;
        }
        Order existing = listener.getOrder(incoming.getId());
        if (existing != null && OrderMatcher.isReopenedPartial(existing, incoming)) {
            listener.saveIncomingOrder(incoming);
            return true;
        }
        if (existing != null) {
            // Единая state-machine: регресс статуса и переходы из терминального
            // состояния отбрасываются, поэтому повтор/запоздавшее событие не
            // меняет итог сделки.
            if (!TradeStateMachine.canTransitionOrder(
                    existing.getStatus(), incoming.getStatus())) {
                return false;
            }
            if (existing.getStatus().equals(incoming.getStatus())
                    && existing.getDealId().equals(incoming.getDealId())
                    && Math.abs(existing.getRemainingTRG() - incoming.getRemainingTRG())
                    < 0.00000001) {
                return false;
            }
            if (existing.isOpen() && incoming.isOpen()
                    && incoming.getDealId().isEmpty()) {
                return false;
            }
        }
        listener.saveIncomingOrder(incoming);
        return true;
    }

    public void handleIncomingOrderStatus(String from, String payload) {
        if (payload == null) {
            return;
        }
        try {
            handleIncomingOrderStatus(new JSONObject(payload), from);
        } catch (Throwable t) {
            Log.w(TAG, "Exchange: invalid order status from " + from, t);
        }
    }

    public void handleIncomingOrderStatus(JSONObject json) {
        handleIncomingOrderStatus(json, "");
    }

    public void handleIncomingOrderStatus(JSONObject json, String senderPeerId) {
        if (json == null || listener == null) {
            return;
        }
        String sender = senderPeerId == null ? "" : senderPeerId.trim();
        try {
            String selfEndpoint = irohNode.getSelfEndpointId();
            if (!sender.isEmpty() && sender.equalsIgnoreCase(selfEndpoint)) {
                Log.w(TAG, "Ignoring own order status (endpoint match)");
                return;
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to validate order status sender", t);
        }
        String senderDeviceId = json.optString("deviceId", "").trim();
        String localDeviceId = DeviceIdentity.getOrCreateDeviceId(context).trim();
        if (!senderDeviceId.isEmpty() && senderDeviceId.equalsIgnoreCase(localDeviceId)) {
            Log.w(TAG, "Ignoring own order status (device_id match)");
            return;
        }
        String orderId = json.optString("orderId", "");
        String dealId = json.optString("dealId", "");
        String status = json.optString("status", "");
        if (dealId.isEmpty() && !orderId.isEmpty()) {
            Order order = listener.getOrder(orderId);
            if (order != null) {
                dealId = order.getDealId();
            }
        }
        if (dealId.isEmpty()) {
            return;
        }
        List<Order> affected = listener.getOrdersForDeal(dealId);
        if (affected.isEmpty()) {
            return;
        }
        boolean signed = false;
        for (Order order : affected) {
            if (MessageAuth.verify(json, ORDER_STATUS_SIGN_FIELDS,
                    order.getCreatorAddress())) {
                signed = true;
                break;
            }
        }
        if (!signed) {
            Log.w(TAG, "Rejected unsigned/invalid order status for deal " + dealId);
            return;
        }
        if ("FIAT_PAID".equals(status)) {
            if (!orderEventChanges(affected, Order.STATUS_PAID)) {
                return;
            }
            listener.updateDealStatus(dealId, Order.STATUS_PAID);
            listener.onFiatPaidReceived(dealId, sender);
        } else if ("SETTLED".equals(status)) {
            if (!orderEventChanges(affected, Order.STATUS_SETTLED)) {
                return;
            }
            listener.finalizeDealOrders(dealId, Order.STATUS_SETTLED);
        } else if ("REFUNDED".equals(status)) {
            if (!orderEventChanges(affected, Order.STATUS_REFUNDED)) {
                return;
            }
            listener.finalizeDealOrders(dealId, Order.STATUS_REFUNDED);
        } else {
            return;
        }
        listener.notifyExchangeChanged();
    }

    /**
     * true, если событие действительно меняет хотя бы один ордер сделки.
     * Повторная доставка статуса или событие после терминального статуса
     * не должны менять итог и порождать повторные уведомления.
     */
    private static boolean orderEventChanges(List<Order> orders, String status) {
        for (Order order : orders) {
            String current = order.getStatus();
            boolean hasRemaining = order.getRemainingTRG() > 0.00000001;
            String next = Order.STATUS_PAID.equals(status)
                    ? TradeStateMachine.mergeOrderStatus(current, status)
                    : TradeStateMachine.mergeOrderAfterDeal(current, status, hasRemaining);
            if (!next.equals(current)
                    || (Order.STATUS_OPEN.equals(next) && !order.getDealId().isEmpty())) {
                return true;
            }
        }
        return false;
    }

    /** Отправляет сохранённые объявления, заявки и ордера новому пиру. */
    public void sendExchangeOffersTo(String peer) {
        if (context == null) {
            return;
        }
        String target = peer == null ? "" : peer.trim();
        if (target.isEmpty()) {
            return;
        }
        P2PExchangeManager manager = new P2PExchangeManager(context);
        for (ExchangeOffer offer : manager.getOffers()) {
            irohNode.sendMessage(target, P2P_EXCHANGE_PREFIX + offer.toJson());
        }
        for (JSONObject request : manager.getPendingRequestPayloads()) {
            irohNode.sendMessage(target, P2P_EXCHANGE_REQUEST_PREFIX + request);
        }
        for (Order order : manager.getOrders()) {
            irohNode.sendMessage(target, P2P_ORDER_PREFIX + order.toJson());
        }
        DisputeManager disputeManager = new DisputeManager(context);
        for (DisputeManager.Dispute dispute : disputeManager.getDisputes()) {
            if (dispute.isOpen()) {
                irohNode.sendMessage(target, P2P_DISPUTE_PREFIX + dispute.toJson());
            }
        }
    }

    static boolean isValidOrder(Order order) {
        if (order == null) {
            return false;
        }
        String id = order.getId().trim();
        String creator = TransferManager.normalizeAddress(order.getCreatorAddress());
        String type = P2PExchangeManager.normalizeType(order.getType());
        String currency = P2PExchangeManager.normalizeCurrency(order.getCurrency());
        String status = trim(order.getStatus());
        if (id.isEmpty() || id.length() > 128
                || type.isEmpty() || currency.isEmpty()
                || !P2PExchangeManager.isValidAmount(order.getAmountTRG())
                || !P2PExchangeManager.isValidAmount(order.getPriceFiat())
                || order.getRemainingTRG() < -0.00000001
                || order.getRemainingTRG() > order.getAmountTRG() + 0.00000001
                || order.getPaymentMethod().length() > 100
                || order.getPaymentDetails().length() > 300
                || order.getCreatorNickname().length() > 100
                || order.getTimestamp() <= 0L
                || !TransferManager.isValidAddress(creator)
                || !OrderMatcher.isValidOrderStatus(status)) {
            return false;
        }
        if (order.isSell() && !TransferManager.isValidAddress(
                TransferManager.normalizeAddress(order.getEscrowAddress()))) {
            return false;
        }
        return order.verifySignature();
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
