package com.triger.poc;

import android.content.Context;

import org.web3j.crypto.ECKeyPair;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Сводит встречные P2P-ордера (BUY >= SELL), создаёт эскроу-сделки
 * и переводит ордера в соответствующие статусы.
 */
public final class OrderMatcher {

    /** Мост к хранилищу и побочным эффектам обменника. */
    public interface Host {
        List<Order> getOrders();

        void saveOrder(Order order);

        /** Возвращает приватный ключ эскроу или {@code null}, если его нет. */
        String getOrderSecret(String orderId);

        void onMatchExecuted(String tradeId, double price, double amount,
                             String currency, long timestamp, Order sell, Order buy);
    }

    private final Context context;
    private final Host host;

    public OrderMatcher(Context context, Host host) {
        this.context = context == null ? null : context.getApplicationContext();
        this.host = host;
    }

    public int matchOrders(List<Order> openOrders) {
        int matches = 0;
        if (openOrders == null) {
            return matches;
        }
        boolean progress = true;
        while (progress) {
            progress = false;
            List<Order> sells = new ArrayList<>();
            List<Order> buys = new ArrayList<>();
            for (Order order : openOrders) {
                if (!order.isOpen()) {
                    continue;
                }
                if (order.isSell()) {
                    sells.add(order);
                } else if (order.isBuy()) {
                    buys.add(order);
                }
            }
            sells.sort(Comparator.comparingDouble(Order::unitPrice)
                    .thenComparingLong(Order::getTimestamp));
            buys.sort(Comparator.comparingDouble(Order::unitPrice).reversed()
                    .thenComparingLong(Order::getTimestamp));
            for (Order sell : sells) {
                if (host.getOrderSecret(sell.getId()) == null) {
                    continue;
                }
                for (Order buy : buys) {
                    if (!sell.getCurrency().equals(buy.getCurrency())) {
                        continue;
                    }
                    if (TransferManager.normalizeAddress(sell.getCreatorAddress())
                            .equals(TransferManager.normalizeAddress(
                                    buy.getCreatorAddress()))) {
                        continue;
                    }
                    if (buy.unitPrice() + 0.00000001 < sell.unitPrice()) {
                        continue;
                    }
                    if (executeMatch(sell, buy)) {
                        matches++;
                        progress = true;
                    }
                    break;
                }
                if (progress) {
                    break;
                }
            }
        }
        return matches;
    }

    private boolean executeMatch(Order sell, Order buy) {
        double amount = Math.min(sell.getRemainingTRG(), buy.getRemainingTRG());
        if (!isValidAmount(amount)) {
            return false;
        }
        String secret = host.getOrderSecret(sell.getId());
        ECKeyPair escrowKey = keyPairFromHex(secret);
        if (escrowKey == null) {
            return false;
        }
        BigDecimal amountValue = BigDecimal.valueOf(amount)
                .setScale(8, RoundingMode.HALF_UP);
        String amountText = amountValue.stripTrailingZeros().toPlainString();
        String escrowAmountText = amountValue.add(
                TransferManager.calculateFee(amountValue))
                .stripTrailingZeros().toPlainString();
        BigDecimal fiatValue = BigDecimal.valueOf(sell.unitPrice())
                .multiply(amountValue)
                .setScale(8, RoundingMode.HALF_UP);
        String fiatText = fiatValue.stripTrailingZeros().toPlainString();
        String title = "P2P " + amountText + " TRG";
        EscrowDeal deal = EscrowManager.createExchangeDeal(context,
                sell.getId() + ":" + UUID.randomUUID(),
                buy.getCreatorAddress(), sell.getCreatorAddress(),
                sell.getEscrowAddress(), secret, amountText, escrowAmountText, title);
        if (deal == null) {
            return false;
        }
        sell.setDeal(deal.getId(), amountText, fiatText, buy.getCreatorAddress());
        buy.setDeal(deal.getId(), amountText, fiatText, sell.getCreatorAddress());
        sell.fill(amount);
        buy.fill(amount);
        sell.setStatus(Order.STATUS_MATCHED);
        buy.setStatus(Order.STATUS_MATCHED);
        host.saveOrder(sell);
        host.saveOrder(buy);
        host.onMatchExecuted(deal.getId(), sell.unitPrice(), amount,
                sell.getCurrency(), System.currentTimeMillis(), sell, buy);
        return true;
    }

    public Order getOrderByDealId(String dealId, boolean sell) {
        if (dealId == null || dealId.trim().isEmpty()) {
            return null;
        }
        for (Order order : host.getOrders()) {
            if (sell != order.isSell()) {
                continue;
            }
            if (dealId.equals(order.getDealId())) {
                return order;
            }
        }
        return null;
    }

    public List<Order> getOrdersForDeal(String dealId) {
        List<Order> result = new ArrayList<>();
        if (dealId == null || dealId.trim().isEmpty()) {
            return result;
        }
        for (Order order : host.getOrders()) {
            if (dealId.equals(order.getDealId())) {
                result.add(order);
            }
        }
        return result;
    }

    void updateDealStatus(String dealId, String status) {
        for (Order order : getOrdersForDeal(dealId)) {
            order.setStatus(status);
            if (Order.STATUS_PAID.equals(status) && order.getPaidAt() <= 0L) {
                order.setPaidAt(System.currentTimeMillis());
            }
            host.saveOrder(order);
            IrohNode.getInstance().broadcastOrder(order.toJson());
        }
    }

    void finalizeDealOrders(String dealId, String status) {
        List<Order> affected = getOrdersForDeal(dealId);
        for (Order order : affected) {
            if (order.getRemainingTRG() > 0.00000001) {
                order.setStatus(Order.STATUS_OPEN);
                order.clearDeal();
            } else {
                order.setStatus(status);
            }
            host.saveOrder(order);
            IrohNode.getInstance().broadcastOrder(order.toJson());
        }
    }

    static boolean isValidOrderStatus(String status) {
        return Order.STATUS_OPEN.equals(status)
                || Order.STATUS_MATCHED.equals(status)
                || Order.STATUS_PAID.equals(status)
                || Order.STATUS_SETTLED.equals(status)
                || Order.STATUS_FILLED.equals(status)
                || Order.STATUS_CANCELLED.equals(status)
                || Order.STATUS_REFUNDED.equals(status);
    }

    static int statusRank(String status) {
        if (Order.STATUS_OPEN.equals(status)) {
            return 0;
        }
        if (Order.STATUS_MATCHED.equals(status) || Order.STATUS_FILLED.equals(status)) {
            return 1;
        }
        if (Order.STATUS_PAID.equals(status)) {
            return 2;
        }
        if (Order.STATUS_SETTLED.equals(status)) {
            return 3;
        }
        if (Order.STATUS_REFUNDED.equals(status)) {
            return 4;
        }
        if (Order.STATUS_CANCELLED.equals(status)) {
            return 5;
        }
        return -1;
    }

    static boolean isTerminalStatus(String status) {
        return Order.STATUS_SETTLED.equals(status)
                || Order.STATUS_CANCELLED.equals(status)
                || Order.STATUS_REFUNDED.equals(status);
    }

    static boolean isReopenedPartial(Order existing, Order incoming) {
        if (!incoming.isOpen() || !incoming.getDealId().isEmpty()) {
            return false;
        }
        if (existing.getDealId().isEmpty()) {
            return false;
        }
        if (incoming.getRemainingTRG() <= 0.00000001
                || incoming.getRemainingTRG() > existing.getRemainingTRG() + 0.00000001) {
            return false;
        }
        String status = existing.getStatus();
        return Order.STATUS_MATCHED.equals(status)
                || Order.STATUS_PAID.equals(status)
                || Order.STATUS_SETTLED.equals(status)
                || Order.STATUS_REFUNDED.equals(status);
    }

    static boolean isValidAmount(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value) && value > 0.0
                && BigDecimal.valueOf(value).scale() <= 8;
    }

    static ECKeyPair keyPairFromHex(String hex) {
        try {
            String clean = hex == null ? "" : hex.trim();
            if (clean.startsWith("0x") || clean.startsWith("0X")) {
                clean = clean.substring(2);
            }
            if (clean.isEmpty()) {
                return null;
            }
            return ECKeyPair.create(new BigInteger(clean, 16));
        } catch (Throwable t) {
            return null;
        }
    }
}
