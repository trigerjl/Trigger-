package com.triger.poc;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class OrderMatcherTest {

    private static final class FakeHost implements OrderMatcher.Host {
        final List<Order> orders = new ArrayList<>();
        String secret;
        int executed;

        @Override
        public List<Order> getOrders() {
            return orders;
        }

        @Override
        public void saveOrder(Order order) {
        }

        @Override
        public String getOrderSecret(String orderId) {
            return secret;
        }

        @Override
        public void onMatchExecuted(String tradeId, double price, double amount,
                                    String currency, long timestamp, Order sell, Order buy) {
            executed++;
        }
    }

    private OrderMatcher matcher(FakeHost host) {
        return new OrderMatcher(null, host);
    }

    private Order order(String id, String type, String status, double remaining,
                        String currency, String creator, String dealId) {
        Order order = new Order(id, creator, "nick", type, 10.0, remaining, 100.0,
                currency, Order.PAYMENT_CARD, "", "escrow", 1L, status);
        order.setDeal(dealId, "", "", "");
        return order;
    }

    @Test
    public void nullAndEmptyOrderListsProduceNoMatches() {
        OrderMatcher matcher = matcher(new FakeHost());

        assertEquals(0, matcher.matchOrders(null));
        assertEquals(0, matcher.matchOrders(new ArrayList<>()));
    }

    @Test
    public void sellWithoutSecretIsSkipped() {
        FakeHost host = new FakeHost();
        host.orders.add(order("s1", Order.TYPE_SELL, Order.STATUS_OPEN, 10.0,
                "RUB", "sell-addr", ""));
        host.orders.add(order("b1", Order.TYPE_BUY, Order.STATUS_OPEN, 10.0,
                "RUB", "buy-addr", ""));
        host.secret = null;

        assertEquals(0, matcher(host).matchOrders(host.orders));
        assertEquals(0, host.executed);
    }

    @Test
    public void nonOpenOrdersAreIgnored() {
        FakeHost host = new FakeHost();
        host.orders.add(order("s1", Order.TYPE_SELL, Order.STATUS_MATCHED, 10.0,
                "RUB", "sell-addr", "deal-1"));
        host.orders.add(order("b1", Order.TYPE_BUY, Order.STATUS_CANCELLED, 10.0,
                "RUB", "buy-addr", ""));

        assertEquals(0, matcher(host).matchOrders(host.orders));
    }

    @Test
    public void validOrderStatusesAreAccepted() {
        for (String status : Arrays.asList(Order.STATUS_OPEN, Order.STATUS_MATCHED,
                Order.STATUS_PAID, Order.STATUS_SETTLED, Order.STATUS_FILLED,
                Order.STATUS_CANCELLED, Order.STATUS_REFUNDED)) {
            assertTrue(status, OrderMatcher.isValidOrderStatus(status));
        }
        assertFalse(OrderMatcher.isValidOrderStatus(null));
        assertFalse(OrderMatcher.isValidOrderStatus("UNKNOWN"));
    }

    @Test
    public void statusRankFollowsLifecycleOrder() {
        assertTrue(OrderMatcher.statusRank(Order.STATUS_OPEN)
                < OrderMatcher.statusRank(Order.STATUS_MATCHED));
        assertTrue(OrderMatcher.statusRank(Order.STATUS_MATCHED)
                < OrderMatcher.statusRank(Order.STATUS_PAID));
        assertTrue(OrderMatcher.statusRank(Order.STATUS_PAID)
                < OrderMatcher.statusRank(Order.STATUS_SETTLED));
        assertTrue(OrderMatcher.statusRank(Order.STATUS_SETTLED)
                < OrderMatcher.statusRank(Order.STATUS_REFUNDED));
        assertTrue(OrderMatcher.statusRank(Order.STATUS_REFUNDED)
                < OrderMatcher.statusRank(Order.STATUS_CANCELLED));
        assertEquals(-1, OrderMatcher.statusRank("UNKNOWN"));
    }

    @Test
    public void terminalStatusesAreFinal() {
        assertTrue(OrderMatcher.isTerminalStatus(Order.STATUS_SETTLED));
        assertTrue(OrderMatcher.isTerminalStatus(Order.STATUS_CANCELLED));
        assertTrue(OrderMatcher.isTerminalStatus(Order.STATUS_REFUNDED));
        assertFalse(OrderMatcher.isTerminalStatus(Order.STATUS_OPEN));
        assertFalse(OrderMatcher.isTerminalStatus(Order.STATUS_PAID));
    }

    @Test
    public void reopenedPartialRequiresSmallerRemainingOpenOrder() {
        Order existing = order("s1", Order.TYPE_SELL, Order.STATUS_MATCHED, 5.0,
                "RUB", "addr", "deal-1");

        assertTrue(OrderMatcher.isReopenedPartial(existing,
                order("s1", Order.TYPE_SELL, Order.STATUS_OPEN, 3.0, "RUB", "addr", "")));
        assertFalse(OrderMatcher.isReopenedPartial(existing,
                order("s1", Order.TYPE_SELL, Order.STATUS_OPEN, 6.0, "RUB", "addr", "")));
        assertFalse(OrderMatcher.isReopenedPartial(existing,
                order("s1", Order.TYPE_SELL, Order.STATUS_OPEN, 3.0, "RUB", "addr", "deal-2")));

        Order existingWithoutDeal = order("s1", Order.TYPE_SELL, Order.STATUS_MATCHED, 5.0,
                "RUB", "addr", "");
        assertFalse(OrderMatcher.isReopenedPartial(existingWithoutDeal,
                order("s1", Order.TYPE_SELL, Order.STATUS_OPEN, 3.0, "RUB", "addr", "")));
    }

    @Test
    public void updateDealStatusRepeatedPaidIsIdempotent() {
        FakeHost host = new FakeHost();
        Order sell = order("s1", Order.TYPE_SELL, Order.STATUS_MATCHED, 5.0,
                "RUB", "sell-addr", "deal-1");
        sell.setPaidAt(100L);
        Order buy = order("b1", Order.TYPE_BUY, Order.STATUS_MATCHED, 5.0,
                "RUB", "buy-addr", "deal-1");
        buy.setPaidAt(100L);
        host.orders.add(sell);
        host.orders.add(buy);
        host.secret = "1";
        OrderMatcher matcher = matcher(host);

        matcher.updateDealStatus("deal-1", Order.STATUS_PAID);
        assertEquals(Order.STATUS_PAID, sell.getStatus());
        assertEquals(Order.STATUS_PAID, buy.getStatus());
        assertEquals(100L, sell.getPaidAt());
        assertEquals(100L, buy.getPaidAt());
    }

    @Test
    public void finalizeDealOrdersRepeatedSettledIsIdempotent() {
        FakeHost host = new FakeHost();
        Order sell = order("s1", Order.TYPE_SELL, Order.STATUS_MATCHED, 0.0,
                "RUB", "sell-addr", "deal-1");
        Order buy = order("b1", Order.TYPE_BUY, Order.STATUS_MATCHED, 0.0,
                "RUB", "buy-addr", "deal-1");
        host.orders.add(sell);
        host.orders.add(buy);
        host.secret = "1";
        OrderMatcher matcher = matcher(host);

        matcher.finalizeDealOrders("deal-1", Order.STATUS_SETTLED);
        assertEquals(Order.STATUS_SETTLED, sell.getStatus());
        assertEquals(Order.STATUS_SETTLED, buy.getStatus());

        matcher.finalizeDealOrders("deal-1", Order.STATUS_SETTLED);
        assertEquals(Order.STATUS_SETTLED, sell.getStatus());
        assertEquals(Order.STATUS_SETTLED, buy.getStatus());
    }

    @Test
    public void amountValidationRejectsNonPositiveAndTooPreciseValues() {
        assertTrue(OrderMatcher.isValidAmount(1.0));
        assertTrue(OrderMatcher.isValidAmount(0.12345678));
        assertFalse(OrderMatcher.isValidAmount(0.0));
        assertFalse(OrderMatcher.isValidAmount(-1.0));
        assertFalse(OrderMatcher.isValidAmount(Double.NaN));
        assertFalse(OrderMatcher.isValidAmount(Double.POSITIVE_INFINITY));
        assertFalse(OrderMatcher.isValidAmount(0.123456789));
    }

    @Test
    public void keyPairParsingHandlesHexPrefixesAndInvalidInput() {
        assertNotNull(OrderMatcher.keyPairFromHex("1"));
        assertNotNull(OrderMatcher.keyPairFromHex("0x1"));
        assertNotNull(OrderMatcher.keyPairFromHex("0000000000000000000000000000000000000000000000000000000000000001"));
        assertNull(OrderMatcher.keyPairFromHex(null));
        assertNull(OrderMatcher.keyPairFromHex(""));
        assertNull(OrderMatcher.keyPairFromHex("zz"));
    }
}
