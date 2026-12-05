package com.triger.poc;

import android.content.Context;

import com.triger.poc.shared.Logger;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/**
 * Обрабатывает и рассылает сообщения маркета, обменника, споров, цен и новостей.
 * Вынесен из {@link IrohNode}, чтобы разгрузить транспортный узел.
 */
final class MarketExchangeRouter {

    private static final java.util.List<String> PRICE_UPDATE_SIGN_FIELDS =
            java.util.Arrays.asList("type", "tradeId", "price", "amount", "currency",
                    "timestamp", "deviceId");

    private final IrohNode node;
    private final Logger logger = new AndroidLogger();

    MarketExchangeRouter(IrohNode node) {
        this.node = node;
    }

    private Context context() {
        return node.getAppContext();
    }

    /** Рассылает объявление маркета всем подключённым пирам. */
    public void broadcastMarketItem(JSONObject item) {
        if (item == null) {
            return;
        }
        String payload = IrohNode.MARKET_ITEM_PREFIX + item.toString();
        List<String> peers = node.getConnectedPeers();
        logger.i(IrohNode.TAG, "Iroh: broadcasting market item to " + peers.size() + " peers");
        for (String peer : peers) {
            node.sendMessage(peer, payload);
        }
    }

    /** Рассылает подписанную новость всем подключённым пирам. */
    public void broadcastNews(JSONObject item) {
        broadcastNewsExcept("", item);
    }

    private void broadcastNewsExcept(String excludedPeer, JSONObject item) {
        if (item == null) {
            return;
        }
        String payload = IrohNode.NEWS_BROADCAST_PREFIX + item.toString();
        List<String> peers = node.getConnectedPeers();
        logger.i(IrohNode.TAG, "Iroh: broadcasting news to " + peers.size() + " peers");
        for (String peer : peers) {
            if (!peer.equals(excludedPeer)) {
                node.sendMessage(peer, payload);
            }
        }
    }

    void handleIncomingNews(String from, String payload) {
        Context ctx = context();
        if (ctx == null) {
            return;
        }
        try {
            JSONObject item = new JSONObject(payload);
            boolean accepted = new NewsManager(ctx).handleIncomingNews(item);
            logger.d("News", "News from " + from + (accepted ? " accepted" : " ignored"));
            if (accepted) {
                broadcastNewsExcept(from == null ? "" : from, item);
            }
        } catch (Throwable t) {
            logger.w(IrohNode.TAG, "News: invalid broadcast from " + from, t);
        }
    }

    /** Отправляет сохранённые объявления новому пиру. */
    void sendMarketItemsTo(String peer) {
        Context ctx = context();
        String target = peer == null ? "" : peer.trim();
        if (ctx == null || target.isEmpty()) {
            return;
        }
        for (MarketItem item : new MarketManager(ctx).getItems()) {
            node.sendMessage(target, IrohNode.MARKET_ITEM_PREFIX + item.toJson().toString());
        }
    }

    void handleIncomingMarketItem(String from, String payload) {
        Context ctx = context();
        if (ctx == null) {
            return;
        }
        try {
            JSONObject item = new JSONObject(payload);
            boolean added = new MarketManager(ctx).handleIncomingItem(item);
            node.log("Market: item from " + from + (added ? " accepted" : " ignored"));
        } catch (Throwable t) {
            logger.w(IrohNode.TAG, "Market: invalid item from " + from, t);
        }
    }

    void handleIncomingMarketMakerRequest(String from, String payload) {
        Context ctx = context();
        if (ctx == null || node.isSelfEndpoint(from)) {
            return;
        }
        try {
            JSONObject request = new JSONObject(payload);
            String action = request.optString("action", "").trim()
                    .toLowerCase(java.util.Locale.US);
            if (action.isEmpty()) {
                action = request.has("orderType") || request.has("isBuy")
                        ? "place" : "orders";
            }
            JSONObject response = new JSONObject();
            response.put("type", "MARKET_MAKER_RESP");
            response.put("action", action);
            response.put("endpointId", from);
            if ("register".equals(action)) {
                response.put("success", MarketMakerAPI.registerMarketMaker(from));
            } else if (!MarketMakerAPI.isRegistered(from)) {
                response.put("success", false);
                response.put("error", "not_registered");
            } else if ("place".equals(action)) {
                String type = request.optString("orderType",
                        request.optString("type", ""));
                boolean isBuy = request.has("isBuy")
                        ? request.optBoolean("isBuy", true)
                        : !"SELL".equalsIgnoreCase(type);
                P2PExchangeManager.Result result = MarketMakerAPI.placeOrder(from,
                        isBuy,
                        request.optDouble("amountTRG", 0.0),
                        request.optDouble("priceFiat", 0.0),
                        request.optString("currency", ""));
                response.put("success", result.success);
                response.put("message", result.message);
                if (result.order != null) {
                    response.put("orderId", result.order.getId());
                    response.put("order", result.order.toJson());
                }
            } else if ("cancel".equals(action)) {
                P2PExchangeManager.Result result = MarketMakerAPI.cancelOrder(from,
                        request.optString("orderId", ""));
                response.put("success", result.success);
                response.put("message", result.message);
            } else if ("orders".equals(action)) {
                JSONArray orders = new JSONArray();
                for (Order order : MarketMakerAPI.getOpenOrders()) {
                    orders.put(order.toJson());
                }
                response.put("success", true);
                response.put("orders", orders);
            } else {
                response.put("success", false);
                response.put("error", "unknown_action");
            }
            node.sendMessage(from, IrohNode.MARKET_MAKER_RESP_PREFIX + response.toString());
        } catch (Throwable t) {
            logger.w(IrohNode.TAG, "Market maker: invalid request from " + from, t);
        }
    }

    /** Рассылает объявление P2P-обменника всем подключённым пирам. */
    public void broadcastExchangeOffer(JSONObject offer) {
        if (offer == null) {
            return;
        }
        String payload = IrohNode.P2P_EXCHANGE_PREFIX + offer.toString();
        for (String peer : node.getConnectedPeers()) {
            node.sendMessage(peer, payload);
        }
    }

    /** Рассылает заявку на P2P-обмен всем подключённым пирам. */
    public void broadcastExchangeRequest(JSONObject request) {
        if (request == null) {
            return;
        }
        String payload = IrohNode.P2P_EXCHANGE_REQUEST_PREFIX + request.toString();
        for (String peer : node.getConnectedPeers()) {
            node.sendMessage(peer, payload);
        }
    }

    /** Рассылает статус P2P-обмена. */
    public void broadcastExchangeStatus(JSONObject status) {
        if (status == null) {
            return;
        }
        String payload = IrohNode.P2P_EXCHANGE_STATUS_PREFIX + status.toString();
        for (String peer : node.getConnectedPeers()) {
            node.sendMessage(peer, payload);
        }
    }

    /** Рассылает P2P-ордер всем подключённым пирам. */
    public void broadcastOrder(JSONObject order) {
        if (order == null) {
            return;
        }
        Context ctx = context();
        if (ctx != null && !order.has(MessageAuth.FIELD_SIG_R)) {
            MessageAuth.sign(ctx, order, ExchangeNetworkManager.orderSignFields());
        }
        String payload = IrohNode.P2P_ORDER_PREFIX + order.toString();
        for (String peer : node.getConnectedPeers()) {
            node.sendMessage(peer, payload);
        }
    }

    /** Совместимый алиас для рассылки P2P-ордера. */
    public void broadcastExchangeOrder(JSONObject order) {
        broadcastOrder(order);
    }

    /** Рассылает статус P2P-ордера. */
    public void broadcastExchangeOrderStatus(JSONObject status) {
        if (status == null) {
            return;
        }
        String payload = IrohNode.P2P_EXCHANGE_ORDER_STATUS_PREFIX + status.toString();
        for (String peer : node.getConnectedPeers()) {
            node.sendMessage(peer, payload);
        }
    }

    /** Рассылает обновление цены TRG (VWAP + сделка) всем подключённым пирам. */
    public void broadcastPriceUpdate(JSONObject update) {
        if (update == null) {
            return;
        }
        String payload = IrohNode.PRICE_UPDATE_PREFIX + update.toString();
        for (String peer : node.getConnectedPeers()) {
            node.sendMessage(peer, payload);
        }
    }

    /** Рассылает спор с назначенными арбитрами. */
    public void broadcastDispute(JSONObject dispute) {
        if (dispute == null) {
            return;
        }
        String payload = IrohNode.P2P_DISPUTE_PREFIX + dispute.toString();
        for (String peer : node.getConnectedPeers()) {
            node.sendMessage(peer, payload);
        }
    }

    /** Рассылает голос арбитра по спору. */
    public void broadcastDisputeVote(JSONObject vote) {
        if (vote == null) {
            return;
        }
        String payload = IrohNode.P2P_DISPUTE_VOTE_PREFIX + vote.toString();
        for (String peer : node.getConnectedPeers()) {
            node.sendMessage(peer, payload);
        }
    }

    /** Рассылает итог разрешения спора. */
    public void broadcastDisputeStatus(JSONObject status) {
        if (status == null) {
            return;
        }
        String payload = IrohNode.P2P_DISPUTE_STATUS_PREFIX + status.toString();
        for (String peer : node.getConnectedPeers()) {
            node.sendMessage(peer, payload);
        }
    }

    /** Сообщает пирам, что объявление P2P-обмена снято. */
    public void broadcastExchangeOfferRemoved(String offerId) {
        Context ctx = context();
        if (ctx == null || offerId == null || offerId.trim().isEmpty()) {
            return;
        }
        JSONObject object = new P2PExchangeManager(ctx).offerRemovedJson(offerId);
        if (object != null) {
            broadcastExchangeOfferRemoved(object);
        }
    }

    public void broadcastExchangeOfferRemoved(JSONObject object) {
        if (object == null) {
            return;
        }
        String payload = IrohNode.P2P_EXCHANGE_REMOVE_PREFIX + object.toString();
        for (String peer : node.getConnectedPeers()) {
            node.sendMessage(peer, payload);
        }
    }

    /** Отправляет новому пиру сделки за 24 часа для синхронизации VWAP. */
    void sendPriceUpdatesTo(String peer) {
        Context ctx = context();
        String target = peer == null ? "" : peer.trim();
        if (ctx == null || target.isEmpty()) {
            return;
        }
        PriceOracle oracle = new PriceOracle(ctx);
        for (JSONObject update : oracle.getRecentTradeUpdates()) {
            node.sendMessage(target, IrohNode.PRICE_UPDATE_PREFIX + update.toString());
        }
    }

    void handleIncomingDispute(String from, String payload) {
        Context ctx = context();
        if (ctx == null) {
            return;
        }
        try {
            new DisputeManager(ctx).handleIncomingDispute(new JSONObject(payload));
        } catch (Throwable t) {
            logger.w(IrohNode.TAG, "Dispute: invalid dispute from " + from, t);
        }
    }

    void handleIncomingDisputeVote(String from, String payload) {
        Context ctx = context();
        if (ctx == null) {
            return;
        }
        try {
            new DisputeManager(ctx).handleIncomingDisputeVote(new JSONObject(payload));
        } catch (Throwable t) {
            logger.w(IrohNode.TAG, "Dispute: invalid vote from " + from, t);
        }
    }

    void handleIncomingDisputeStatus(String from, String payload) {
        Context ctx = context();
        if (ctx == null) {
            return;
        }
        try {
            new DisputeManager(ctx).handleIncomingDisputeStatus(new JSONObject(payload));
        } catch (Throwable t) {
            logger.w(IrohNode.TAG, "Dispute: invalid status from " + from, t);
        }
    }

    void handleIncomingExchangeOffer(String from, String payload) {
        Context ctx = context();
        if (ctx == null) {
            return;
        }
        try {
            JSONObject object = new JSONObject(payload);
            boolean added = new P2PExchangeManager(ctx).handleIncomingOffer(object);
            node.log("Exchange: offer from " + from + (added ? " accepted" : " ignored"));
        } catch (Throwable t) {
            logger.w(IrohNode.TAG, "Exchange: invalid offer from " + from, t);
        }
    }

    void handleIncomingExchangeRequest(String from, String payload) {
        Context ctx = context();
        if (ctx == null) {
            return;
        }
        try {
            JSONObject object = new JSONObject(payload);
            boolean added = new P2PExchangeManager(ctx).handleIncomingRequest(object);
            node.log("Exchange: request from " + from + (added ? " accepted" : " ignored"));
        } catch (Throwable t) {
            logger.w(IrohNode.TAG, "Exchange: invalid request from " + from, t);
        }
    }

    void handleIncomingExchangeStatus(String from, String payload) {
        Context ctx = context();
        if (ctx == null || node.isSelfEndpoint(from)) {
            return;
        }
        try {
            new P2PExchangeManager(ctx).handleIncomingStatus(new JSONObject(payload));
        } catch (Throwable t) {
            logger.w(IrohNode.TAG, "Exchange: invalid status from " + from, t);
        }
    }

    void handleIncomingExchangeOrder(String from, String payload) {
        Context ctx = context();
        if (ctx == null) {
            return;
        }
        try {
            P2PExchangeManager exchange = new P2PExchangeManager(ctx);
            ExchangeNetworkManager network = new ExchangeNetworkManager(ctx, exchange);
            boolean added = network.handleIncomingExchangeOrder(from, payload);
            node.log("Exchange: order from " + from + (added ? " accepted" : " ignored"));
        } catch (Throwable t) {
            logger.w(IrohNode.TAG, "Exchange: invalid order from " + from, t);
        }
    }

    void handleIncomingPriceUpdate(String from, String payload) {
        Context ctx = context();
        if (ctx == null || node.isSelfEndpoint(from)) {
            return;
        }
        try {
            JSONObject update = new JSONObject(payload);
            String senderDeviceId = update.optString("deviceId", "").trim();
            String localDeviceId = node.getDeviceId() == null ? "" : node.getDeviceId().trim();
            if (!senderDeviceId.isEmpty() && !localDeviceId.isEmpty()
                    && senderDeviceId.equals(localDeviceId)) {
                return;
            }
            String signer = IrohNode.normalizeWalletAddress(
                    update.optString(MessageAuth.FIELD_SIGNER, ""));
            String peerWallet = ProfileManager.getPeerWalletAddress(from);
            if (signer.isEmpty() || peerWallet.isEmpty() || !signer.equals(peerWallet)
                    || !MessageAuth.verify(update, PRICE_UPDATE_SIGN_FIELDS, signer)) {
                logger.w(IrohNode.TAG, "Price: rejected unsigned/untrusted update from " + from);
                return;
            }
            boolean added = new PriceOracle(ctx).applyPriceUpdate(update);
            if (added) {
                PriceOracle.notifyPriceChanged();
                broadcastPriceUpdate(update);
                node.log("Price: update from " + from + " accepted");
            }
        } catch (Throwable t) {
            logger.w(IrohNode.TAG, "Price: invalid update from " + from, t);
        }
    }

    void handleIncomingExchangeOrderStatus(String from, String payload) {
        Context ctx = context();
        if (ctx == null) {
            return;
        }
        try {
            P2PExchangeManager exchange = new P2PExchangeManager(ctx);
            new ExchangeNetworkManager(ctx, exchange)
                    .handleIncomingOrderStatus(from, payload);
        } catch (Throwable t) {
            logger.w(IrohNode.TAG, "Exchange: invalid order status from " + from, t);
        }
    }

    void handleIncomingExchangeRemove(String from, String payload) {
        Context ctx = context();
        if (ctx == null) {
            return;
        }
        try {
            new P2PExchangeManager(ctx).handleIncomingOfferRemoved(new JSONObject(payload));
        } catch (Throwable t) {
            logger.w(IrohNode.TAG, "Exchange: invalid remove from " + from, t);
        }
    }
}
