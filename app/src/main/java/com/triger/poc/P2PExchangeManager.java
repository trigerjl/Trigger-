package com.triger.poc;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.triger.poc.shared.TradeStateMachine;

import org.json.JSONObject;
import org.web3j.crypto.ECKeyPair;
import org.web3j.crypto.Keys;
import org.web3j.utils.Numeric;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * P2P-обменник TRG на фиат. Объявления и заявки подписываются ключом
 * инициатора, а TRG продавца удерживаются в эскроу до подтверждения фиата.
 */
public class P2PExchangeManager implements OrderMatcher.Host,
        ExchangeNetworkManager.OnIncomingOrderListener {
    private static final String TAG = "P2PExchangeManager";
    private static final String PREFS_NAME = "triger_p2p_exchange";
    private static final String OFFER_PREFIX = "offer_";
    private static final String OFFER_SECRET_PREFIX = "osecret_";
    private static final String OFFER_STATE_PREFIX = "ostate_";
    private static final String REQUEST_PREFIX = "request_";
    private static final String REQUEST_SECRET_PREFIX = "rsecret_";
    private static final String REQUEST_STATE_PREFIX = "rstate_";
    private static final String ORDER_PREFIX = "order_";
    private static final String ORDER_SECRET_PREFIX = "osecret_order_";

    public static final String OFFER_STATE_NONE = "NONE";
    public static final String OFFER_STATE_LOCKED = "LOCKED";
    public static final String OFFER_STATE_RELEASED = "RELEASED";
    public static final String OFFER_STATE_REFUNDED = "REFUNDED";

    public static final String ACTION_EXCHANGE_CHANGED =
            "com.triger.poc.action.EXCHANGE_CHANGED";

    /** Валюты, поддерживаемые обменником. RUB — валюта по умолчанию. */
    public static final List<String> SUPPORTED_CURRENCIES = java.util.Collections.unmodifiableList(
            java.util.Arrays.asList(
                    ExchangeOffer.CURRENCY_RUB,
                    ExchangeOffer.CURRENCY_USD,
                    ExchangeOffer.CURRENCY_EUR,
                    ExchangeOffer.CURRENCY_KZT,
                    ExchangeOffer.CURRENCY_UAH,
                    ExchangeOffer.CURRENCY_BYN,
                    ExchangeOffer.CURRENCY_TRY,
                    ExchangeOffer.CURRENCY_CNY,
                    ExchangeOffer.CURRENCY_INR));

    /** Символы поддерживаемых валют. */
    public static String currencySymbol(String currency) {
        String value = currency == null ? "" : currency.trim()
                .toUpperCase(java.util.Locale.US);
        switch (value) {
            case ExchangeOffer.CURRENCY_USD:
                return "$";
            case ExchangeOffer.CURRENCY_EUR:
                return "€";
            case ExchangeOffer.CURRENCY_KZT:
                return "₸";
            case ExchangeOffer.CURRENCY_UAH:
                return "₴";
            case ExchangeOffer.CURRENCY_BYN:
                return "Br";
            case ExchangeOffer.CURRENCY_TRY:
                return "₺";
            case ExchangeOffer.CURRENCY_CNY:
                return "¥";
            case ExchangeOffer.CURRENCY_INR:
                return "₹";
            default:
                return "₽";
        }
    }

    private static final Object ACTION_LOCK = new Object();
    private static final CopyOnWriteArrayList<Listener> listeners =
            new CopyOnWriteArrayList<>();

    public interface Listener {
        void onExchangeChanged();
    }

    public static final class Result {
        public final boolean success;
        public final String message;
        public final ExchangeOffer offer;
        public final ExchangeRequest request;
        public final Order order;

        private Result(boolean success, String message, ExchangeOffer offer,
                       ExchangeRequest request, Order order) {
            this.success = success;
            this.message = message;
            this.offer = offer;
            this.request = request;
            this.order = order;
        }

        static Result offer(Context context, ExchangeOffer offer) {
            return new Result(true, context.getString(R.string.exchange_offer_created),
                    offer, null, null);
        }

        static Result request(Context context, ExchangeRequest request) {
            return new Result(true, context.getString(R.string.exchange_request_sent),
                    null, request, null);
        }

        static Result success(Context context, int messageRes) {
            return new Result(true, context.getString(messageRes), null, null, null);
        }

        static Result order(Context context, Order order, boolean matched) {
            int messageRes = matched
                    ? R.string.order_executed : R.string.exchange_order_placed;
            return new Result(true, context.getString(messageRes), null, null, order);
        }

        static Result error(String message) {
            return new Result(false, message, null, null, null);
        }
    }


    private final Context context;
    private final SharedPreferences prefs;
    private final SharedPreferences securePrefs;
    private final boolean secureAvailable;
    private final PriceOracle priceOracle;
    private final OrderMatcher orderMatcher;
    private final ExchangeNetworkManager networkManager;

    public P2PExchangeManager(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        SharedPreferences secure = SecurePrefs.get(this.context);
        this.secureAvailable = secure != null;
        this.securePrefs = secure != null ? secure : this.prefs;
        migrateSecretsToSecure();
        this.priceOracle = new PriceOracle(this.context);
        this.orderMatcher = new OrderMatcher(this.context, this);
        this.networkManager = new ExchangeNetworkManager(this.context, this);
        MarketMakerAPI.initialize(this.context);
    }

    /**
     * Переносит приватные ключи эскроу из старых открытых prefs
     * (osecret_, rsecret_, osecret_order_) в шифрованное хранилище.
     */
    private void migrateSecretsToSecure() {
        if (!secureAvailable) {
            return;
        }
        try {
            SharedPreferences.Editor plainEditor = null;
            for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
                String key = entry.getKey();
                if (!(entry.getValue() instanceof String)) {
                    continue;
                }
                if (!key.startsWith(OFFER_SECRET_PREFIX)
                        && !key.startsWith(REQUEST_SECRET_PREFIX)
                        && !key.startsWith(ORDER_SECRET_PREFIX)) {
                    continue;
                }
                if (!securePrefs.contains(key)) {
                    // Синхронная запись: удалять plaintext можно только после того,
                    // как зашифрованная копия гарантированно сохранена.
                    if (!securePrefs.edit()
                            .putString(key, (String) entry.getValue()).commit()) {
                        Log.w(TAG, "failed to migrate secret " + key);
                        continue;
                    }
                }
                if (plainEditor == null) {
                    plainEditor = prefs.edit();
                }
                plainEditor.remove(key);
            }
            if (plainEditor != null) {
                plainEditor.commit();
            }
        } catch (Throwable t) {
            Log.w(TAG, "secret migration failed", t);
        }
    }

    /**
     * Синхронно сохраняет секрет эскроу. Возвращает false, если шифрованное
     * хранилище недоступно или запись не удалась.
     */
    private boolean storeSecret(String key, String value) {
        if (!secureAvailable || value == null || value.isEmpty()) {
            return false;
        }
        try {
            return securePrefs.edit().putString(key, value).commit();
        } catch (Throwable t) {
            Log.w(TAG, "failed to store secret " + key, t);
            return false;
        }
    }

    private String readSecret(String key) {
        try {
            String value = securePrefs.getString(key, "");
            return value == null ? "" : value;
        } catch (Throwable t) {
            Log.w(TAG, "failed to read secret " + key, t);
            return "";
        }
    }

    private void removeSecret(String key) {
        if (!secureAvailable) {
            return;
        }
        try {
            securePrefs.edit().remove(key).apply();
        } catch (Throwable t) {
            Log.w(TAG, "failed to remove secret " + key, t);
        }
    }

    public static void addListener(Listener listener) {
        if (listener != null) {
            listeners.addIfAbsent(listener);
        }
    }

    public static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /** Создаёт и подписывает объявление. Для SELL TRG сразу уходят в эскроу. */
    public Result createOffer(String type, double amountTRG, double priceFiat,
                              String currency, String paymentMethod,
                              String paymentDetails) {
        synchronized (ACTION_LOCK) {
            String cleanType = normalizeType(type);
            String cleanCurrency = normalizeCurrency(currency);
            String cleanMethod = trim(paymentMethod);
            String cleanDetails = trim(paymentDetails);
            if (cleanType.isEmpty() || cleanCurrency.isEmpty()
                    || !isValidAmount(amountTRG) || !isValidAmount(priceFiat)
                    || cleanMethod.isEmpty() || cleanMethod.length() > 100
                    || cleanDetails.length() > 300) {
                return Result.error(context.getString(R.string.exchange_invalid));
            }
            try {
                ECKeyPair keyPair = KeyManager.getOrCreateKeyPair(context);
                if (keyPair == null) {
                    return Result.error(context.getString(
                            R.string.error_signing_key_unavailable));
                }
                String creator;
                try {
                    creator = TransferManager.normalizeAddress(KeyManager.getOrCreateAddress(context));
                } catch (SecureStorageUnavailableException e) {
                    return Result.error(context.getString(R.string.error_secure_storage_unavailable));
                }
                String nickname = IrohNode.getInstance().getLocalUsername();
                String escrowAddress = "";
                String escrowPrivateKey = "";
                String id = UUID.randomUUID().toString();

                if (ExchangeOffer.TYPE_SELL.equals(cleanType)) {
                    if (!secureAvailable) {
                        return Result.error(context.getString(
                                R.string.error_secure_storage_unavailable));
                    }
                    ECKeyPair escrowKey = Keys.createEcKeyPair(new SecureRandom());
                    escrowAddress = TransferManager.normalizeAddress(
                            "0x" + Keys.getAddress(escrowKey));
                    escrowPrivateKey = Numeric.toHexStringNoPrefixZeroPadded(
                            escrowKey.getPrivateKey(), 64);
                    // Ключ эскроу должен быть сохранён ДО блокировки средств,
                    // иначе падение процесса оставит TRG без возможности возврата.
                    if (!storeSecret(OFFER_SECRET_PREFIX + id, escrowPrivateKey)) {
                        return Result.error(context.getString(
                                R.string.error_secure_storage_unavailable));
                    }
                    EscrowManager.trackAddress(context, escrowAddress);
                    BigDecimal amount = BigDecimal.valueOf(amountTRG)
                            .setScale(8, RoundingMode.HALF_UP);
                    BigDecimal escrowAmount = amount.add(
                            TransferManager.calculateFee(amount));
                    TransferManager.Result locked = TransferManager.sendTransfer(
                            context, escrowAddress, escrowAmount.toPlainString());
                    if (!locked.success) {
                        removeSecret(OFFER_SECRET_PREFIX + id);
                        return Result.error(locked.message);
                    }
                }

                long timestamp = System.currentTimeMillis();
                ExchangeOffer unsigned = new ExchangeOffer(id, creator, nickname,
                        cleanType, amountTRG, priceFiat, cleanCurrency,
                        cleanMethod, cleanDetails, escrowAddress, timestamp, "");
                String signature = ExchangeOffer.sign(unsigned.signingPayload(), keyPair);
                ExchangeOffer offer = new ExchangeOffer(id, creator, nickname,
                        cleanType, amountTRG, priceFiat, cleanCurrency,
                        cleanMethod, cleanDetails, escrowAddress, timestamp, signature);

                saveOffer(offer);
                setOfferState(id, ExchangeOffer.TYPE_SELL.equals(cleanType)
                        ? OFFER_STATE_LOCKED : OFFER_STATE_NONE);
                broadcastOffer(offer);
                notifyChanged();
                return Result.offer(context, offer);
            } catch (Throwable t) {
                Log.w(TAG, "failed to create exchange offer", t);
                return Result.error(context.getString(R.string.exchange_invalid));
            }
        }
    }

    public List<ExchangeOffer> getOffers() {
        List<ExchangeOffer> result = new ArrayList<>();
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            if (!entry.getKey().startsWith(OFFER_PREFIX)) {
                continue;
            }
            Object value = entry.getValue();
            if (!(value instanceof String)) {
                continue;
            }
            try {
                ExchangeOffer offer = ExchangeOffer.fromJson(
                        new JSONObject((String) value));
                if (isValidOffer(offer)) {
                    offer.setState(getOfferState(offer.getId()));
                    result.add(offer);
                }
            } catch (Throwable ignored) {
                android.util.Log.e("P2PExchangeManager", "Ignored exception in P2PExchangeManager", ignored);
            }
        }
        result.sort(Comparator.comparingLong(ExchangeOffer::getTimestamp).reversed());
        return result;
    }

    public ExchangeOffer getOffer(String offerId) {
        if (offerId == null) {
            return null;
        }
        String raw = prefs.getString(OFFER_PREFIX + offerId, null);
        if (raw == null) {
            return null;
        }
        try {
            ExchangeOffer offer = ExchangeOffer.fromJson(new JSONObject(raw));
            if (offer != null) {
                offer.setState(getOfferState(offerId));
            }
            return offer;
        } catch (Throwable t) {
            return null;
        }
    }

    public Result removeOffer(String offerId) {
        synchronized (ACTION_LOCK) {
            ExchangeOffer offer = getOffer(offerId);
            if (offer == null) {
                return Result.error(context.getString(R.string.exchange_error_missing));
            }
            String local;
            try {
                local = TransferManager.normalizeAddress(KeyManager.getOrCreateAddress(context));
            } catch (SecureStorageUnavailableException e) {
                return Result.error(context.getString(R.string.error_secure_storage_unavailable));
            }
            if (!local.equals(TransferManager.normalizeAddress(
                    offer.getCreatorAddress()))) {
                return Result.error(context.getString(R.string.exchange_error_forbidden));
            }
            if (offer.isSell() && OFFER_STATE_LOCKED.equals(offer.getState())) {
                if (hasActiveRequests(offerId)) {
                    return Result.error(context.getString(
                            R.string.exchange_error_active_deal));
                }
                String secret = readSecret(OFFER_SECRET_PREFIX + offerId);
                ECKeyPair escrowKey = OrderMatcher.keyPairFromHex(secret);
                if (escrowKey == null || !TransferManager.isValidAddress(
                        offer.getEscrowAddress())) {
                    return Result.error(context.getString(
                            R.string.error_signing_key_unavailable));
                }
                TransferManager.Result refund = TransferManager.sendTransferFromEscrow(
                        context, offer.getEscrowAddress(), escrowKey,
                        offer.getCreatorAddress(), offer.amountText());
                if (!refund.success) {
                    return Result.error(refund.message);
                }
                setOfferState(offerId, OFFER_STATE_REFUNDED);
            }
            prefs.edit()
                    .remove(OFFER_PREFIX + offerId)
                    .remove(OFFER_STATE_PREFIX + offerId)
                    .apply();
            removeSecret(OFFER_SECRET_PREFIX + offerId);
            broadcastOfferRemoved(offerId);
            notifyChanged();
            return Result.success(context, R.string.exchange_offer_removed);
        }
    }

    /** Создаёт ордер. Для SELL TRG сразу блокируются в эскроу до исполнения или отмены. */
    public Result placeOrder(Order order) {
        synchronized (ACTION_LOCK) {
            if (order == null) {
                return Result.error(context.getString(R.string.exchange_invalid));
            }
            String type = normalizeType(order.getType());
            String currency = normalizeCurrency(order.getCurrency());
            String method = trim(order.getPaymentMethod());
            String details = trim(order.getPaymentDetails());
            String nickname = trim(order.getCreatorNickname());
            if (type.isEmpty() || currency.isEmpty()
                    || !isValidAmount(order.getAmountTRG())
                    || !isValidAmount(order.getPriceFiat())
                    || method.length() > 100 || details.length() > 300
                    || nickname.length() > 100
                    || (Order.TYPE_SELL.equals(type) && details.isEmpty())) {
                return Result.error(context.getString(R.string.exchange_invalid));
            }
            String local;
            try {
                local = TransferManager.normalizeAddress(KeyManager.getOrCreateAddress(context));
            } catch (SecureStorageUnavailableException e) {
                return Result.error(context.getString(R.string.error_secure_storage_unavailable));
            }
            if (!TransferManager.isValidAddress(local)) {
                return Result.error(context.getString(
                        R.string.error_signing_key_unavailable));
            }
            ECKeyPair keyPair = KeyManager.getOrCreateKeyPair(context);
            if (keyPair == null) {
                return Result.error(context.getString(
                        R.string.error_signing_key_unavailable));
            }
            if (nickname.isEmpty()) {
                nickname = trim(IrohNode.getInstance().getLocalUsername());
            }
            String id = order.getId().trim().isEmpty()
                    ? UUID.randomUUID().toString() : order.getId().trim();
            long timestamp = order.getTimestamp() <= 0L
                    ? System.currentTimeMillis() : order.getTimestamp();
            String escrowAddress = "";
            String escrowAmountText = "";
            if (Order.TYPE_SELL.equals(type)) {
                try {
                    if (!secureAvailable) {
                        return Result.error(context.getString(
                                R.string.error_secure_storage_unavailable));
                    }
                    ECKeyPair escrowKey = Keys.createEcKeyPair(new SecureRandom());
                    escrowAddress = TransferManager.normalizeAddress(
                            "0x" + Keys.getAddress(escrowKey));
                    BigDecimal amount = BigDecimal.valueOf(order.getAmountTRG())
                            .setScale(8, RoundingMode.HALF_UP);
                    BigDecimal escrowAmount = amount.add(
                            TransferManager.calculateFee(amount));
                    String escrowSecret = Numeric.toHexStringNoPrefixZeroPadded(
                            escrowKey.getPrivateKey(), 64);
                    // Сохраняем ключ эскроу синхронно до отправки средств.
                    if (!storeSecret(ORDER_SECRET_PREFIX + id, escrowSecret)) {
                        return Result.error(context.getString(
                                R.string.error_secure_storage_unavailable));
                    }
                    EscrowManager.trackAddress(context, escrowAddress);
                    TransferManager.Result locked = TransferManager.sendTransfer(
                            context, escrowAddress, escrowAmount.toPlainString());
                    if (!locked.success) {
                        removeSecret(ORDER_SECRET_PREFIX + id);
                        return Result.error(locked.message);
                    }
                    escrowAmountText = escrowAmount.toPlainString();
                } catch (Throwable t) {
                    Log.w(TAG, "failed to lock order escrow", t);
                    return Result.error(context.getString(R.string.exchange_invalid));
                }
            }
            Order placed = new Order(id, local, nickname, type,
                    order.getAmountTRG(), order.getAmountTRG(),
                    order.getPriceFiat(), currency, method, details,
                    escrowAddress, timestamp, Order.STATUS_OPEN);
            placed.setEscrow(escrowAddress, escrowAmountText);
            placed.setMarketMaker(order.isMarketMaker());
            placed.sign(keyPair);
            if (!ExchangeNetworkManager.isValidOrder(placed)) {
                return Result.error(context.getString(R.string.exchange_invalid));
            }
            saveOrder(placed);
            networkManager.broadcastOrder(placed);
            boolean matched = placed.isMarketMaker()
                    && orderMatcher.matchOrders(getOpenOrders()) > 0;
            notifyChanged();
            Order result = getOrder(id);
            return Result.order(context, result == null ? placed : result, matched);
        }
    }

    public List<Order> getOpenOrders() {
        List<Order> result = new ArrayList<>();
        for (Order order : getOrders()) {
            if (order.isOpen()) {
                result.add(order);
            }
        }
        return result;
    }

    public List<Order> getOrders() {
        List<Order> result = new ArrayList<>();
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            if (!entry.getKey().startsWith(ORDER_PREFIX)) {
                continue;
            }
            Object value = entry.getValue();
            if (!(value instanceof String)) {
                continue;
            }
            try {
                Order order = Order.fromJson(new JSONObject((String) value));
                if (ExchangeNetworkManager.isValidOrder(order)) {
                    result.add(order);
                }
            } catch (Throwable ignored) {
                android.util.Log.e("P2PExchangeManager", "Ignored exception in P2PExchangeManager", ignored);
            }
        }
        result.sort(Comparator.comparingLong(Order::getTimestamp).reversed());
        return result;
    }

    public Order getOrder(String orderId) {
        if (orderId == null) {
            return null;
        }
        String raw = prefs.getString(ORDER_PREFIX + orderId, null);
        if (raw == null) {
            return null;
        }
        try {
            Order order = Order.fromJson(new JSONObject(raw));
            return ExchangeNetworkManager.isValidOrder(order) ? order : null;
        } catch (Throwable t) {
            return null;
        }
    }

    public Order getOrderByDealId(String dealId, boolean sell) {
        return orderMatcher.getOrderByDealId(dealId, sell);
    }

    public List<Order> getOrdersForDeal(String dealId) {
        return orderMatcher.getOrdersForDeal(dealId);
    }

    public int matchOrders() {
        synchronized (ACTION_LOCK) {
            return orderMatcher.matchOrders(getOpenOrders());
        }
    }

    public Result cancelOrder(String orderId) {
        synchronized (ACTION_LOCK) {
            Order order = getOrder(orderId);
            if (order == null) {
                return Result.error(context.getString(R.string.exchange_error_missing));
            }
            String local;
            try {
                local = TransferManager.normalizeAddress(KeyManager.getOrCreateAddress(context));
            } catch (SecureStorageUnavailableException e) {
                return Result.error(context.getString(R.string.error_secure_storage_unavailable));
            }
            if (!local.equals(TransferManager.normalizeAddress(
                    order.getCreatorAddress()))) {
                return Result.error(context.getString(R.string.exchange_error_forbidden));
            }
            if (!order.isOpen()) {
                return Result.error(context.getString(R.string.exchange_error_status));
            }
            if (!order.getDealId().isEmpty()) {
                EscrowDeal deal = EscrowManager.getDeal(context, order.getDealId());
                if (deal != null && (EscrowManager.STATUS_ESCROW.equals(deal.getStatus())
                        || EscrowManager.STATUS_PENDING.equals(deal.getStatus()))) {
                    return Result.error(context.getString(
                            R.string.exchange_error_active_deal));
                }
            }
            if (order.isSell() && TransferManager.isValidAddress(order.getEscrowAddress())) {
                String secret = readSecret(ORDER_SECRET_PREFIX + order.getId());
                ECKeyPair escrowKey = OrderMatcher.keyPairFromHex(secret);
                if (escrowKey == null) {
                    return Result.error(context.getString(
                            R.string.error_signing_key_unavailable));
                }
                BigDecimal remaining = BigDecimal.valueOf(order.getRemainingTRG())
                        .setScale(8, RoundingMode.HALF_UP);
                if (remaining.signum() <= 0) {
                    remaining = BigDecimal.valueOf(order.getAmountTRG())
                            .setScale(8, RoundingMode.HALF_UP);
                }
                String refundAmount = remaining.add(
                        TransferManager.calculateFee(remaining))
                        .stripTrailingZeros().toPlainString();
                TransferManager.Result refund = TransferManager.sendTransferFromEscrow(
                        context, order.getEscrowAddress(), escrowKey,
                        order.getCreatorAddress(), refundAmount);
                if (!refund.success) {
                    return Result.error(refund.message);
                }
            }
            order.setStatus(Order.STATUS_CANCELLED);
            saveOrder(order);
            networkManager.broadcastOrder(order);
            notifyChanged();
            return Result.success(context, R.string.exchange_order_cancelled);
        }
    }

    public Result markOrderPaid(String orderId) {
        synchronized (ACTION_LOCK) {
            Order order = getOrder(orderId);
            if (order == null || order.getDealId().isEmpty()) {
                return Result.error(context.getString(R.string.exchange_error_missing));
            }
            if (!TradeStateMachine.canTransitionOrder(order.getStatus(),
                    Order.STATUS_PAID)) {
                return Result.error(context.getString(R.string.exchange_error_status));
            }
            String local;
            try {
                local = TransferManager.normalizeAddress(KeyManager.getOrCreateAddress(context));
            } catch (SecureStorageUnavailableException e) {
                return Result.error(context.getString(R.string.error_secure_storage_unavailable));
            }
            String buyer = order.isBuy() ? order.getCreatorAddress()
                    : order.getCounterpartyAddress();
            if (!local.equals(TransferManager.normalizeAddress(buyer))) {
                return Result.error(context.getString(R.string.exchange_error_forbidden));
            }
            orderMatcher.updateDealStatus(order.getDealId(), Order.STATUS_PAID);
            networkManager.broadcastStatus(
                    order.getId(), order.getDealId(), "FIAT_PAID");
            notifyChanged();
            return Result.success(context, R.string.exchange_fiat_marked_paid);
        }
    }

    public Result confirmOrderPayment(String orderId) {
        synchronized (ACTION_LOCK) {
            Order order = getOrder(orderId);
            if (order == null || order.getDealId().isEmpty()) {
                return Result.error(context.getString(R.string.exchange_error_missing));
            }
            String local;
            try {
                local = TransferManager.normalizeAddress(KeyManager.getOrCreateAddress(context));
            } catch (SecureStorageUnavailableException e) {
                return Result.error(context.getString(R.string.error_secure_storage_unavailable));
            }
            String seller = order.isSell() ? order.getCreatorAddress()
                    : order.getCounterpartyAddress();
            if (!local.equals(TransferManager.normalizeAddress(seller))) {
                return Result.error(context.getString(R.string.exchange_error_forbidden));
            }
            EscrowDeal deal = EscrowManager.getDeal(context, order.getDealId());
            if (deal == null) {
                return Result.error(context.getString(R.string.exchange_error_missing));
            }
            if (!order.isPaid() && !order.isMatched()) {
                return Result.error(context.getString(R.string.exchange_error_status));
            }
            TransferManager.Result released =
                    EscrowManager.releaseExchangeToBuyer(context, deal.getId());
            if (!released.success) {
                return Result.error(released.message);
            }
            networkManager.broadcastStatus(
                    order.getId(), order.getDealId(), "SETTLED");
            orderMatcher.finalizeDealOrders(order.getDealId(), Order.STATUS_SETTLED);
            KeyManager.refreshLocalBalance(context);
            notifyChanged();
            return Result.success(context, R.string.exchange_confirm_done);
        }
    }

    @Override
    public void saveIncomingOrder(Order order) {
        if (order == null) {
            return;
        }
        saveOrder(order);
        orderMatcher.matchOrders(getOpenOrders());
        notifyChanged();
    }

    @Override
    public void updateDealStatus(String dealId, String status) {
        orderMatcher.updateDealStatus(dealId, status);
    }

    @Override
    public void finalizeDealOrders(String dealId, String status) {
        orderMatcher.finalizeDealOrders(dealId, status);
    }

    @Override
    public void onFiatPaidReceived(String dealId, String senderPeerId) {
        Order sell = getOrderByDealId(dealId, true);
        String local;
        try {
            local = TransferManager.normalizeAddress(KeyManager.getOrCreateAddress(context));
        } catch (SecureStorageUnavailableException e) {
            return;
        }
        if (sell != null && local.equals(TransferManager.normalizeAddress(
                sell.getCreatorAddress()))) {
            NotificationHelper.showMessageNotification(context, senderPeerId,
                    context.getString(R.string.exchange_title),
                    context.getString(R.string.exchange_notify_paid));
        }
    }

    @Override
    public void notifyExchangeChanged() {
        notifyChanged();
    }

    public void handleLocalDealRefunded(String dealId) {
        if (dealId == null || dealId.trim().isEmpty()) {
            return;
        }
        synchronized (ACTION_LOCK) {
            networkManager.broadcastStatus("", dealId, "REFUNDED");
            orderMatcher.finalizeDealOrders(dealId, Order.STATUS_REFUNDED);
            notifyChanged();
        }
    }

    public interface DealFinalizer {
        void finalizeDeal(String dealId, String status);
    }

    public interface StatusBroadcaster {
        void broadcastDealStatus(String dealId, String status);
    }

    /** Завершает ордера сделки после решения арбитров. */
    public void handleDisputeResolved(String dealId, boolean releaseToBuyer) {
        synchronized (ACTION_LOCK) {
            handleDisputeResolvedCore(
                    dealId,
                    releaseToBuyer,
                    (d, s) -> orderMatcher.finalizeDealOrders(d, s),
                    (d, s) -> networkManager.broadcastStatus("", d, s),
                    this::notifyChanged);
        }
    }

    static void handleDisputeResolvedCore(String dealId, boolean releaseToBuyer,
                                          DealFinalizer finalizer,
                                          StatusBroadcaster broadcaster,
                                          Runnable onChanged) {
        if (dealId == null || dealId.trim().isEmpty()) {
            return;
        }
        String status = TradeStateMachine.disputeResolutionStatus(releaseToBuyer);
        broadcaster.broadcastDealStatus(dealId, status);
        finalizer.finalizeDeal(dealId, status);
        onChanged.run();
    }

    private static final java.util.List<String> OFFER_SIGN_FIELDS =
            java.util.Arrays.asList("id", "creatorAddress", "creatorNickname", "offerType",
                    "amountTRG", "priceFiat", "currency", "paymentMethod", "paymentDetails",
                    "escrowAddress", "timestamp");
    private static final java.util.List<String> OFFER_REMOVE_SIGN_FIELDS =
            java.util.Arrays.asList("type", "offerId", "deviceId", "timestamp");
    private static final java.util.List<String> REQUEST_SIGN_FIELDS =
            java.util.Arrays.asList("id", "offerId", "requestType", "buyerAddress", "sellerAddress",
                    "amountTRG", "priceFiat", "currency", "paymentMethod", "paymentDetails",
                    "escrowAddress", "timestamp");
    private static final java.util.List<String> REQUEST_STATUS_SIGN_FIELDS =
            java.util.Arrays.asList("type", "requestId", "status", "deviceId", "timestamp");
    public static java.util.List<String> offerRemoveSignFields() {
        return OFFER_REMOVE_SIGN_FIELDS;
    }

    public JSONObject offerRemovedJson(String offerId) {
        String id = offerId == null ? "" : offerId.trim();
        if (id.isEmpty()) {
            return null;
        }
        JSONObject json = new JSONObject();
        try {
            json.put("type", "EXCHANGE_OFFER_REMOVED");
            json.put("offerId", id);
            json.put("deviceId", DeviceIdentity.getOrCreateDeviceId(context));
            json.put("timestamp", System.currentTimeMillis());
            MessageAuth.sign(context, json, OFFER_REMOVE_SIGN_FIELDS);
            return json;
        } catch (Throwable t) {
            return null;
        }
    }

    public void broadcastOfferRemoved(String offerId) {
        JSONObject json = offerRemovedJson(offerId);
        if (json != null) {
            IrohNode.getInstance().broadcastExchangeOfferRemoved(json);
        }
    }

    public void broadcastOffer(ExchangeOffer offer) {
        if (offer == null || !isValidOffer(offer)) {
            return;
        }
        JSONObject json = offer.toJson();
        MessageAuth.sign(context, json, OFFER_SIGN_FIELDS);
        IrohNode.getInstance().broadcastExchangeOffer(json);
    }

    /** Принимает объявление от пира и сохраняет его после проверки подписи. */
    public boolean handleIncomingOffer(JSONObject json) {
        if (json == null) {
            return false;
        }
        ExchangeOffer offer = ExchangeOffer.fromJson(json);
        if (!isValidOffer(offer)) {
            Log.w(TAG, "rejected invalid exchange offer");
            return false;
        }
        if (!MessageAuth.verify(json, OFFER_SIGN_FIELDS, offer.getCreatorAddress())) {
            Log.w(TAG, "rejected unsigned/invalid exchange offer: " + offer.getId());
            return false;
        }
        if (prefs.contains(OFFER_PREFIX + offer.getId())) {
            return false;
        }
        saveOffer(offer);
        if (offer.isSell()) {
            setOfferState(offer.getId(), OFFER_STATE_LOCKED);
        }
        notifyChanged();
        return true;
    }

    public void handleIncomingOfferRemoved(String offerId) {
        if (offerId == null || offerId.trim().isEmpty()) {
            return;
        }
        prefs.edit()
                .remove(OFFER_PREFIX + offerId)
                .remove(OFFER_STATE_PREFIX + offerId)
                .apply();
        notifyChanged();
    }

    /**
     * Создаёт заявку на обмен.
     * Для SELL-объявления покупатель сообщает, что фиат отправлен.
     * Для BUY-объявления продавец TRG сразу замораживает свои TRG в эскроу.
     */
    public Result sendExchangeRequest(ExchangeOffer offer, String paymentMethod,
                                      String paymentDetails) {
        synchronized (ACTION_LOCK) {
            if (offer == null || !isValidOffer(offer)) {
                return Result.error(context.getString(R.string.exchange_error_missing));
            }
            String local;
            try {
                local = TransferManager.normalizeAddress(KeyManager.getOrCreateAddress(context));
            } catch (SecureStorageUnavailableException e) {
                return Result.error(context.getString(R.string.error_secure_storage_unavailable));
            }
            String creator = TransferManager.normalizeAddress(
                    offer.getCreatorAddress());
            if (local.equals(creator)) {
                return Result.error(context.getString(R.string.exchange_error_own_offer));
            }
            try {
                ECKeyPair keyPair = KeyManager.getOrCreateKeyPair(context);
                if (keyPair == null) {
                    return Result.error(context.getString(
                            R.string.error_signing_key_unavailable));
                }
                String buyer;
                String seller;
                String escrowAddress;
                String method;
                String details;
                String requestSecret = "";
                String id = UUID.randomUUID().toString();

                if (offer.isSell()) {
                    buyer = local;
                    seller = creator;
                    escrowAddress = TransferManager.normalizeAddress(
                            offer.getEscrowAddress());
                    method = offer.getPaymentMethod();
                    details = offer.getPaymentDetails();
                } else {
                    if (!secureAvailable) {
                        return Result.error(context.getString(
                                R.string.error_secure_storage_unavailable));
                    }
                    buyer = creator;
                    seller = local;
                    method = trim(paymentMethod);
                    details = trim(paymentDetails);
                    if (method.isEmpty() || method.length() > 100
                            || details.length() > 300) {
                        return Result.error(context.getString(
                                R.string.exchange_invalid));
                    }
                    ECKeyPair escrowKey = Keys.createEcKeyPair(new SecureRandom());
                    escrowAddress = TransferManager.normalizeAddress(
                            "0x" + Keys.getAddress(escrowKey));
                    requestSecret = Numeric.toHexStringNoPrefixZeroPadded(
                            escrowKey.getPrivateKey(), 64);
                    if (!storeSecret(REQUEST_SECRET_PREFIX + id, requestSecret)) {
                        return Result.error(context.getString(
                                R.string.error_secure_storage_unavailable));
                    }
                    EscrowManager.trackAddress(context, escrowAddress);
                    BigDecimal amount = BigDecimal.valueOf(offer.getAmountTRG())
                            .setScale(8, RoundingMode.HALF_UP);
                    BigDecimal escrowAmount = amount.add(
                            TransferManager.calculateFee(amount));
                    TransferManager.Result locked = TransferManager.sendTransfer(
                            context, escrowAddress, escrowAmount.toPlainString());
                    if (!locked.success) {
                        removeSecret(REQUEST_SECRET_PREFIX + id);
                        return Result.error(locked.message);
                    }
                }
                if (!TransferManager.isValidAddress(escrowAddress)) {
                    return Result.error(context.getString(R.string.exchange_error_missing));
                }

                long timestamp = System.currentTimeMillis();
                ExchangeRequest unsigned = new ExchangeRequest(id, offer.getId(),
                        offer.getType(), buyer, seller, offer.getAmountTRG(),
                        offer.getPriceFiat(), offer.getCurrency(), method, details,
                        escrowAddress, timestamp, "");
                String signature = ExchangeRequest.sign(unsigned.signingPayload(), keyPair);
                ExchangeRequest request = new ExchangeRequest(id, offer.getId(),
                        offer.getType(), buyer, seller, offer.getAmountTRG(),
                        offer.getPriceFiat(), offer.getCurrency(), method, details,
                        escrowAddress, timestamp, signature);
                saveRequest(request);
                setRequestStatus(id, ExchangeRequest.STATUS_PENDING);
                JSONObject reqJson = request.toJson();
                MessageAuth.sign(context, reqJson, REQUEST_SIGN_FIELDS);
                IrohNode.getInstance().broadcastExchangeRequest(reqJson);
                notifyChanged();
                return Result.request(context, request);
            } catch (Throwable t) {
                Log.w(TAG, "failed to send exchange request", t);
                return Result.error(context.getString(R.string.exchange_invalid));
            }
        }
    }

    public List<ExchangeRequest> getRequests() {
        List<ExchangeRequest> result = new ArrayList<>();
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            if (!entry.getKey().startsWith(REQUEST_PREFIX)) {
                continue;
            }
            Object value = entry.getValue();
            if (!(value instanceof String)) {
                continue;
            }
            try {
                ExchangeRequest request = ExchangeRequest.fromJson(
                        new JSONObject((String) value));
                if (isValidRequest(request)) {
                    request.setStatus(getRequestStatus(request.getId()));
                    result.add(request);
                }
            } catch (Throwable ignored) {
                android.util.Log.e("P2PExchangeManager", "Ignored exception in P2PExchangeManager", ignored);
            }
        }
        result.sort(Comparator.comparingLong(ExchangeRequest::getTimestamp).reversed());
        return result;
    }

    public ExchangeRequest getRequest(String requestId) {
        if (requestId == null) {
            return null;
        }
        String raw = prefs.getString(REQUEST_PREFIX + requestId, null);
        if (raw == null) {
            return null;
        }
        try {
            ExchangeRequest request = ExchangeRequest.fromJson(new JSONObject(raw));
            if (request != null) {
                request.setStatus(getRequestStatus(requestId));
            }
            return request;
        } catch (Throwable t) {
            return null;
        }
    }

    public boolean handleIncomingRequest(JSONObject json) {
        if (json == null) {
            return false;
        }
        ExchangeRequest request = ExchangeRequest.fromJson(json);
        if (!isValidRequest(request)) {
            Log.w(TAG, "rejected invalid exchange request");
            return false;
        }
        if (!MessageAuth.verify(json, REQUEST_SIGN_FIELDS, request.initiatorAddress())) {
            Log.w(TAG, "rejected unsigned/invalid exchange request: " + request.getId());
            return false;
        }
        String local;
        try {
            local = TransferManager.normalizeAddress(KeyManager.getOrCreateAddress(context));
        } catch (SecureStorageUnavailableException e) {
            return false;
        }
        boolean involved = local.equals(TransferManager.normalizeAddress(
                request.getBuyerAddress()))
                || local.equals(TransferManager.normalizeAddress(
                request.getSellerAddress()));
        if (!involved) {
            return false;
        }
        if (prefs.contains(REQUEST_PREFIX + request.getId())) {
            return false;
        }
        saveRequest(request);
        setRequestStatus(request.getId(), ExchangeRequest.STATUS_PENDING);
        notifyChanged();
        return true;
    }

    /** Покупатель TRG отмечает, что перевёл фиат продавцу (BUY-объявление). */
    public Result markFiatPaid(String requestId) {
        synchronized (ACTION_LOCK) {
            ExchangeRequest request = getRequest(requestId);
            if (request == null) {
                return Result.error(context.getString(R.string.exchange_error_missing));
            }
            String local;
            try {
                local = TransferManager.normalizeAddress(KeyManager.getOrCreateAddress(context));
            } catch (SecureStorageUnavailableException e) {
                return Result.error(context.getString(R.string.error_secure_storage_unavailable));
            }
            if (!local.equals(TransferManager.normalizeAddress(
                    request.getBuyerAddress()))) {
                return Result.error(context.getString(R.string.exchange_error_forbidden));
            }
            if (!applyRequestStatus(requestId, TradeStateMachine.REQUEST_PAID)) {
                return Result.error(context.getString(R.string.exchange_error_status));
            }
            IrohNode.getInstance().broadcastExchangeStatus(
                    statusJson(requestId, ExchangeRequest.STATUS_PAID));
            notifyChanged();
            return Result.success(context, R.string.exchange_fiat_marked_paid);
        }
    }

    /**
     * Продавец TRG подтверждает получение фиата и освобождает эскроу
     * в пользу покупателя TRG.
     */
    public Result confirmFiatReceived(String requestId) {
        synchronized (ACTION_LOCK) {
            ExchangeRequest request = getRequest(requestId);
            if (request == null) {
                return Result.error(context.getString(R.string.exchange_error_missing));
            }
            String local;
            try {
                local = TransferManager.normalizeAddress(KeyManager.getOrCreateAddress(context));
            } catch (SecureStorageUnavailableException e) {
                return Result.error(context.getString(R.string.error_secure_storage_unavailable));
            }
            if (!local.equals(TransferManager.normalizeAddress(
                    request.getSellerAddress()))) {
                return Result.error(context.getString(R.string.exchange_error_forbidden));
            }
            if (!TradeStateMachine.canTransitionRequest(request.getStatus(),
                    TradeStateMachine.REQUEST_CONFIRMED)) {
                return Result.error(context.getString(R.string.exchange_error_status));
            }
            String secret;
            String escrowAddress;
            if (request.isSell()) {
                secret = readSecret(
                        OFFER_SECRET_PREFIX + request.getOfferId());
                escrowAddress = request.getEscrowAddress();
            } else {
                secret = readSecret(
                        REQUEST_SECRET_PREFIX + request.getId());
                escrowAddress = request.getEscrowAddress();
            }
            ECKeyPair escrowKey = OrderMatcher.keyPairFromHex(secret);
            if (escrowKey == null || !TransferManager.isValidAddress(escrowAddress)) {
                return Result.error(context.getString(
                        R.string.error_signing_key_unavailable));
            }
            TransferManager.Result released = TransferManager.sendTransferFromEscrow(
                    context, escrowAddress, escrowKey,
                    request.getBuyerAddress(), request.amountText());
            if (!released.success) {
                return Result.error(released.message);
            }
            applyRequestStatus(requestId, TradeStateMachine.REQUEST_CONFIRMED);
            if (request.isSell()) {
                setOfferState(request.getOfferId(), OFFER_STATE_RELEASED);
            }
            IrohNode.getInstance().broadcastExchangeStatus(
                    statusJson(requestId, ExchangeRequest.STATUS_CONFIRMED));
            if (request.isSell()) {
                broadcastOfferRemoved(
                        request.getOfferId());
                prefs.edit()
                        .remove(OFFER_PREFIX + request.getOfferId())
                        .apply();
                removeSecret(OFFER_SECRET_PREFIX + request.getOfferId());
            }
            KeyManager.refreshLocalBalance(context);
            notifyChanged();
            return Result.success(context, R.string.exchange_confirm_done);
        }
    }

    public void handleIncomingStatus(JSONObject json) {
        if (json == null) {
            return;
        }
        String senderDeviceId = json.optString("deviceId", "").trim();
        String localDeviceId = DeviceIdentity.getOrCreateDeviceId(context).trim();
        if (!senderDeviceId.isEmpty() && senderDeviceId.equalsIgnoreCase(localDeviceId)) {
            Log.w(TAG, "Ignoring own exchange status (device_id match)");
            return;
        }
        String requestId = json.optString("requestId", "");
        String status = json.optString("status", "");
        if (requestId.isEmpty()
                || !(ExchangeRequest.STATUS_PAID.equals(status)
                || ExchangeRequest.STATUS_CONFIRMED.equals(status)
                || ExchangeRequest.STATUS_CANCELLED.equals(status))) {
            return;
        }
        ExchangeRequest request = getRequest(requestId);
        if (request == null) {
            return;
        }
        boolean valid;
        if (ExchangeRequest.STATUS_CANCELLED.equals(status)) {
            valid = MessageAuth.verify(json, REQUEST_STATUS_SIGN_FIELDS,
                    request.getBuyerAddress())
                    || MessageAuth.verify(json, REQUEST_STATUS_SIGN_FIELDS,
                    request.getSellerAddress());
        } else {
            String expectedSigner = ExchangeRequest.STATUS_PAID.equals(status)
                    ? request.getBuyerAddress() : request.getSellerAddress();
            valid = MessageAuth.verify(json, REQUEST_STATUS_SIGN_FIELDS, expectedSigner);
        }
        if (!valid) {
            Log.w(TAG, "rejected unsigned/invalid exchange status: " + requestId
                    + " -> " + status);
            return;
        }
        if (!applyRequestStatus(requestId, status)) {
            Log.w(TAG, "ignored stale/invalid exchange status: " + requestId
                    + " -> " + status);
            return;
        }
        notifyChanged();
    }

    /** Исходящие заявки, которые ещё актуальны и могут быть переотправлены пиру. */
    public List<JSONObject> getPendingRequestPayloads() {
        List<JSONObject> result = new ArrayList<>();
        String local;
        try {
            local = TransferManager.normalizeAddress(KeyManager.getOrCreateAddress(context));
        } catch (SecureStorageUnavailableException e) {
            return result;
        }
        for (ExchangeRequest request : getRequests()) {
            if (ExchangeRequest.STATUS_CONFIRMED.equals(request.getStatus())
                    || ExchangeRequest.STATUS_CANCELLED.equals(request.getStatus())) {
                continue;
            }
            if (!local.equals(TransferManager.normalizeAddress(
                    request.initiatorAddress()))) {
                continue;
            }
            result.add(request.toJson());
        }
        return result;
    }

    public void handleIncomingOfferRemoved(JSONObject json) {
        if (json == null) {
            return;
        }
        String id = json.optString("offerId", "").trim();
        if (id.isEmpty()) {
            return;
        }
        ExchangeOffer offer = getOffer(id);
        if (offer == null) {
            return;
        }
        java.util.List<String> fields = offerRemoveSignFields();
        if (!MessageAuth.verify(json, fields, "")) {
            Log.w(TAG, "rejected unsigned/invalid offer removal: " + id);
            return;
        }
        String signer = TransferManager.normalizeAddress(
                json.optString(MessageAuth.FIELD_SIGNER, ""));
        boolean allowed = signer.equals(TransferManager.normalizeAddress(
                offer.getCreatorAddress()));
        if (!allowed) {
            for (ExchangeRequest request : getRequests()) {
                if (!id.equals(request.getOfferId())) {
                    continue;
                }
                if (signer.equals(TransferManager.normalizeAddress(request.getBuyerAddress()))
                        || signer.equals(TransferManager.normalizeAddress(
                        request.getSellerAddress()))) {
                    allowed = true;
                    break;
                }
            }
        }
        if (!allowed) {
            Log.w(TAG, "rejected unauthorized offer removal: " + id);
            return;
        }
        handleIncomingOfferRemoved(id);
    }

    private JSONObject statusJson(String requestId, String status) {
        JSONObject object = new JSONObject();
        try {
            object.put("type", "EXCHANGE_STATUS");
            object.put("requestId", requestId);
            object.put("status", status);
            object.put("deviceId", DeviceIdentity.getOrCreateDeviceId(context));
            object.put("timestamp", System.currentTimeMillis());
            MessageAuth.sign(context, object, REQUEST_STATUS_SIGN_FIELDS);
        } catch (Throwable ignored) {
            android.util.Log.e("P2PExchangeManager", "Ignored exception in P2PExchangeManager", ignored);
        }
        return object;
    }

    private String getOfferState(String offerId) {
        return prefs.getString(OFFER_STATE_PREFIX + offerId, OFFER_STATE_NONE);
    }

    private void setOfferState(String offerId, String state) {
        prefs.edit().putString(OFFER_STATE_PREFIX + offerId, state).apply();
    }

    private String getRequestStatus(String requestId) {
        return prefs.getString(REQUEST_STATE_PREFIX + requestId,
                ExchangeRequest.STATUS_PENDING);
    }

    private boolean applyRequestStatus(String requestId, String status) {
        if (requestId == null || requestId.trim().isEmpty()) {
            return false;
        }
        synchronized (ACTION_LOCK) {
            String current = getRequestStatus(requestId);
            if (!TradeStateMachine.canTransitionRequest(current, status)) {
                return false;
            }
            if (!status.equals(current)) {
                setRequestStatus(requestId, status);
            }
            return true;
        }
    }

    private void setRequestStatus(String requestId, String status) {
        prefs.edit().putString(REQUEST_STATE_PREFIX + requestId, status).apply();
    }

    public void saveOrder(Order order) {
        if (order == null) {
            return;
        }
        prefs.edit().putString(ORDER_PREFIX + order.getId(),
                order.toJson().toString()).apply();
    }

    private void saveOffer(ExchangeOffer offer) {
        prefs.edit().putString(OFFER_PREFIX + offer.getId(),
                offer.toJson().toString()).apply();
    }

    private void saveRequest(ExchangeRequest request) {
        prefs.edit().putString(REQUEST_PREFIX + request.getId(),
                request.toJson().toString()).apply();
    }

    private boolean hasActiveRequests(String offerId) {
        for (ExchangeRequest request : getRequests()) {
            if (!offerId.equals(request.getOfferId())) {
                continue;
            }
            if (ExchangeRequest.STATUS_PENDING.equals(request.getStatus())
                    || ExchangeRequest.STATUS_PAID.equals(request.getStatus())) {
                return true;
            }
        }
        return false;
    }

    private boolean isValidOffer(ExchangeOffer offer) {
        if (offer == null) {
            return false;
        }
        String id = offer.getId().trim();
        String creator = TransferManager.normalizeAddress(offer.getCreatorAddress());
        String type = normalizeType(offer.getType());
        String currency = normalizeCurrency(offer.getCurrency());
        if (id.isEmpty() || id.length() > 128
                || type.isEmpty() || currency.isEmpty()
                || !isValidAmount(offer.getAmountTRG())
                || !isValidAmount(offer.getPriceFiat())
                || offer.getPaymentMethod().length() > 100
                || offer.getPaymentDetails().length() > 300
                || offer.getCreatorNickname().length() > 100
                || offer.getTimestamp() <= 0L
                || !TransferManager.isValidAddress(creator)) {
            return false;
        }
        if (offer.isSell() && !TransferManager.isValidAddress(
                TransferManager.normalizeAddress(offer.getEscrowAddress()))) {
            return false;
        }
        return offer.verifySignature();
    }

    private boolean isValidRequest(ExchangeRequest request) {
        if (request == null) {
            return false;
        }
        String id = request.getId().trim();
        String type = normalizeType(request.getType());
        String buyer = TransferManager.normalizeAddress(request.getBuyerAddress());
        String seller = TransferManager.normalizeAddress(request.getSellerAddress());
        if (id.isEmpty() || id.length() > 128
                || request.getOfferId().trim().isEmpty()
                || type.isEmpty()
                || !isValidAmount(request.getAmountTRG())
                || !isValidAmount(request.getPriceFiat())
                || !TransferManager.isValidAddress(buyer)
                || !TransferManager.isValidAddress(seller)
                || buyer.equals(seller)
                || !TransferManager.isValidAddress(TransferManager.normalizeAddress(
                request.getEscrowAddress()))
                || request.getPaymentMethod().length() > 100
                || request.getPaymentDetails().length() > 300
                || request.getTimestamp() <= 0L) {
            return false;
        }
        return request.verifySignature();
    }

    static boolean isValidAmount(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value) && value > 0.0
                && BigDecimal.valueOf(value).scale() <= 8;
    }

    static String normalizeType(String type) {
        String value = trim(type).toUpperCase(java.util.Locale.US);
        if (ExchangeOffer.TYPE_SELL.equals(value) || ExchangeOffer.TYPE_BUY.equals(value)) {
            return value;
        }
        return "";
    }

    static String normalizeCurrency(String currency) {
        String value = trim(currency).toUpperCase(java.util.Locale.US);
        if (SUPPORTED_CURRENCIES.contains(value)) {
            return value;
        }
        return "";
    }

    static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    @Override
    public String getOrderSecret(String orderId) {
        String key = ORDER_SECRET_PREFIX + orderId;
        if (secureAvailable) {
            try {
                return securePrefs.contains(key) ? readSecret(key) : null;
            } catch (Throwable t) {
                Log.w(TAG, "failed to read order secret " + orderId, t);
                return null;
            }
        }
        return prefs.contains(key) ? prefs.getString(key, "") : null;
    }

    @Override
    public void onMatchExecuted(String tradeId, double price, double amount,
                                String currency, long timestamp, Order sell, Order buy) {
        priceOracle.recordTrade(tradeId, price, amount, currency, timestamp);
        IrohNode.getInstance().broadcastPriceUpdate(priceOracle.createPriceUpdate(
                tradeId, price, amount, currency, timestamp));
        PriceOracle.notifyPriceChanged();
        networkManager.broadcastOrder(sell);
        networkManager.broadcastOrder(buy);
        notifyChanged();
    }

    private void notifyChanged() {
        for (Listener listener : listeners) {
            try {
                listener.onExchangeChanged();
            } catch (Throwable t) {
                Log.w(TAG, "exchange listener failed", t);
            }
        }
        try {
            androidx.localbroadcastmanager.content.LocalBroadcastManager
                    .getInstance(context)
                    .sendBroadcast(new android.content.Intent(ACTION_EXCHANGE_CHANGED));
        } catch (Throwable ignored) {
            android.util.Log.e("P2PExchangeManager", "Ignored exception in P2PExchangeManager", ignored);
        }
    }
}
