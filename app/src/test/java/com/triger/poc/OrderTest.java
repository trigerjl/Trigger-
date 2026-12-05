package com.triger.poc;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class OrderTest {

    private Order newOrder(String type, double amount, double price) {
        return new Order("id-1", "addr-1", "nick-1", type, amount, -1.0, price,
                "rub", "CARD", "details", "escrow-1", 42L, "");
    }

    @Test
    public void constructorTrimsAndNormalizesFields() {
        Order order = new Order(" id ", " addr ", " nick ", "sell", 10.0, -1.0, 100.0,
                "rub", " CARD ", " details ", " escrow ", 42L, "");

        assertEquals("id", order.getId());
        assertEquals("addr", order.getCreatorAddress());
        assertEquals("nick", order.getCreatorNickname());
        assertEquals(Order.TYPE_SELL, order.getType());
        assertEquals("RUB", order.getCurrency());
        assertEquals("CARD", order.getPaymentMethod());
        assertEquals("details", order.getPaymentDetails());
        assertEquals("escrow", order.getEscrowAddress());
        assertEquals(Order.STATUS_OPEN, order.getStatus());
        assertEquals(10.0, order.getRemainingTRG(), 0.0);
    }

    @Test
    public void unitPriceIsPricePerToken() {
        assertEquals(10.0, newOrder(Order.TYPE_SELL, 10.0, 100.0).unitPrice(), 0.0);
        assertEquals(0.0, newOrder(Order.TYPE_SELL, 0.0, 100.0).unitPrice(), 0.0);
    }

    @Test
    public void textHelpersStripTrailingZeros() {
        Order order = newOrder(Order.TYPE_SELL, 10.500, 100.00);

        assertEquals("10.5", order.amountText());
        assertEquals("100", order.priceText());
        assertEquals("10.5", order.remainingText());
    }

    @Test
    public void partialFillKeepsOrderOpenAndFullFillMatches() {
        Order order = newOrder(Order.TYPE_SELL, 10.0, 100.0);

        order.fill(4.0);
        assertEquals(6.0, order.getRemainingTRG(), 0.0);
        assertTrue(order.isOpen());

        order.fill(6.0);
        assertEquals(0.0, order.getRemainingTRG(), 0.0);
        assertFalse(order.isOpen());
        assertEquals(Order.STATUS_MATCHED, order.getStatus());
    }

    @Test
    public void fillIgnoresNonPositiveAmounts() {
        Order order = newOrder(Order.TYPE_SELL, 10.0, 100.0);

        order.fill(0.0);
        order.fill(-5.0);

        assertEquals(10.0, order.getRemainingTRG(), 0.0);
    }

    @Test
    public void dealTextFallsBackToOrderValuesAfterClear() {
        Order order = newOrder(Order.TYPE_SELL, 10.0, 100.0);

        order.setDeal("deal-1", "5", "50", "counterparty");
        assertEquals("deal-1", order.getDealId());
        assertEquals("5", order.getDealAmountText());
        assertEquals("50", order.getDealPriceText());
        assertEquals("counterparty", order.getCounterpartyAddress());

        order.clearDeal();
        assertEquals("", order.getDealId());
        assertEquals("", order.getCounterpartyAddress());
        assertEquals("10", order.getDealAmountText());
        assertEquals("100", order.getDealPriceText());
    }

    @Test
    public void jsonRoundTripPreservesFields() {
        Order order = newOrder(Order.TYPE_BUY, 12.5, 250.0);
        order.setDeal("deal-9", "3", "30", "counterparty-9");
        order.setMarketMaker(true);
        order.setPaidAt(999L);

        JSONObject json = order.toJson();
        Order restored = Order.fromJson(json);

        assertEquals("P2P_EXCHANGE_ORDER", json.optString("type"));
        assertEquals(order.getId(), restored.getId());
        assertEquals(order.getType(), restored.getType());
        assertEquals(order.getCurrency(), restored.getCurrency());
        assertEquals(order.getAmountTRG(), restored.getAmountTRG(), 0.0);
        assertEquals(order.getRemainingTRG(), restored.getRemainingTRG(), 0.0);
        assertEquals(order.getPriceFiat(), restored.getPriceFiat(), 0.0);
        assertEquals(order.getDealId(), restored.getDealId());
        assertEquals(order.getCounterpartyAddress(), restored.getCounterpartyAddress());
        assertTrue(restored.isMarketMaker());
        assertEquals(999L, restored.getPaidAt());
    }

    @Test
    public void fromJsonReturnsNullForNullObject() {
        assertEquals(null, Order.fromJson(null));
    }

    @Test
    public void signingPayloadIsDeterministicAndOrderSensitive() {
        Order order = newOrder(Order.TYPE_SELL, 10.0, 100.0);
        String payload = order.signingPayload();

        assertTrue(payload.startsWith("id-1|addr-1|nick-1|SELL|"));
        assertEquals(payload, order.signingPayload());

        Order other = newOrder(Order.TYPE_BUY, 10.0, 100.0);
        assertNotEquals(payload, other.signingPayload());
    }

    @Test
    public void verifySignatureFailsWithoutSignature() {
        assertFalse(newOrder(Order.TYPE_SELL, 10.0, 100.0).verifySignature());
    }
}
