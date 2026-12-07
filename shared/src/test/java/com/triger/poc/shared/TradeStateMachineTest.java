package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TradeStateMachineTest {

    @Test
    public void repeatedOrderStatusIsIdempotent() {
        for (String status : new String[]{OrderStatus.OPEN, OrderStatus.MATCHED,
                OrderStatus.PAID, OrderStatus.SETTLED, OrderStatus.CANCELLED,
                OrderStatus.REFUNDED, OrderStatus.FILLED}) {
            assertTrue(status, TradeStateMachine.canTransitionOrder(status, status));
            assertEquals(status, TradeStateMachine.mergeOrderStatus(status, status));
        }
    }

    @Test
    public void orderFollowsExpectedForwardTransitions() {
        assertTrue(TradeStateMachine.canTransitionOrder(OrderStatus.OPEN, OrderStatus.MATCHED));
        assertTrue(TradeStateMachine.canTransitionOrder(OrderStatus.MATCHED, OrderStatus.PAID));
        assertTrue(TradeStateMachine.canTransitionOrder(OrderStatus.MATCHED, OrderStatus.SETTLED));
        assertTrue(TradeStateMachine.canTransitionOrder(OrderStatus.PAID, OrderStatus.SETTLED));
        assertTrue(TradeStateMachine.canTransitionOrder(OrderStatus.OPEN, OrderStatus.CANCELLED));
        assertTrue(TradeStateMachine.canTransitionOrder(OrderStatus.MATCHED, OrderStatus.REFUNDED));

        assertFalse(TradeStateMachine.canTransitionOrder(OrderStatus.OPEN, OrderStatus.PAID));
        assertFalse(TradeStateMachine.canTransitionOrder(OrderStatus.PAID, OrderStatus.OPEN));
        assertFalse(TradeStateMachine.canTransitionOrder(OrderStatus.OPEN, "UNKNOWN"));
    }

    @Test
    public void terminalOrderStatusNeverRegresses() {
        for (String terminal : new String[]{OrderStatus.SETTLED, OrderStatus.CANCELLED,
                OrderStatus.REFUNDED, OrderStatus.FILLED}) {
            assertTrue(terminal, TradeStateMachine.isOrderTerminal(terminal));
            assertEquals(terminal,
                    TradeStateMachine.mergeOrderStatus(terminal, OrderStatus.PAID));
            assertEquals(terminal,
                    TradeStateMachine.mergeOrderStatus(terminal, OrderStatus.OPEN));
            assertFalse(TradeStateMachine.canTransitionOrder(terminal, OrderStatus.PAID));
        }
    }

    @Test
    public void staleOrInvalidIncomingOrderEventDoesNotChangeOutcome() {
        assertEquals(OrderStatus.PAID,
                TradeStateMachine.mergeOrderStatus(OrderStatus.PAID, OrderStatus.MATCHED));
        assertEquals(OrderStatus.PAID,
                TradeStateMachine.mergeOrderStatus(OrderStatus.PAID, "UNKNOWN"));
        assertEquals(OrderStatus.PAID,
                TradeStateMachine.mergeOrderStatus(OrderStatus.PAID, null));
        assertEquals(OrderStatus.MATCHED,
                TradeStateMachine.mergeOrderStatus("UNKNOWN", OrderStatus.MATCHED));
    }

    @Test
    public void escrowTransitionsAreGuarded() {
        assertTrue(TradeStateMachine.canTransitionEscrow(
                TradeStateMachine.ESCROW_PENDING, TradeStateMachine.ESCROW_LOCKED));
        assertTrue(TradeStateMachine.canTransitionEscrow(
                TradeStateMachine.ESCROW_LOCKED, TradeStateMachine.ESCROW_COMPLETED));
        assertTrue(TradeStateMachine.canTransitionEscrow(
                TradeStateMachine.ESCROW_LOCKED, TradeStateMachine.ESCROW_REFUNDED));

        assertFalse(TradeStateMachine.canTransitionEscrow(
                TradeStateMachine.ESCROW_PENDING, TradeStateMachine.ESCROW_COMPLETED));
        assertFalse(TradeStateMachine.canTransitionEscrow(
                TradeStateMachine.ESCROW_LOCKED, TradeStateMachine.ESCROW_PENDING));
    }

    @Test
    public void completedEscrowCannotBeRefundedOrReleasedTwice() {
        for (String terminal : new String[]{TradeStateMachine.ESCROW_COMPLETED,
                TradeStateMachine.ESCROW_REFUNDED}) {
            assertTrue(TradeStateMachine.isEscrowTerminal(terminal));
            assertEquals(terminal, TradeStateMachine.mergeEscrowStatus(
                    terminal, TradeStateMachine.ESCROW_REFUNDED));
            assertEquals(terminal, TradeStateMachine.mergeEscrowStatus(
                    terminal, TradeStateMachine.ESCROW_COMPLETED));
            assertFalse(TradeStateMachine.canTransitionEscrow(
                    terminal, TradeStateMachine.ESCROW_LOCKED));
        }
    }

    @Test
    public void partialOrdersReopenAfterDealButTerminalOnesDoNot() {
        assertEquals(OrderStatus.OPEN, TradeStateMachine.mergeOrderAfterDeal(
                OrderStatus.MATCHED, OrderStatus.SETTLED, true));
        assertEquals(OrderStatus.OPEN, TradeStateMachine.mergeOrderAfterDeal(
                OrderStatus.PAID, OrderStatus.REFUNDED, true));
        for (String terminal : new String[]{OrderStatus.SETTLED, OrderStatus.CANCELLED,
                OrderStatus.REFUNDED, OrderStatus.FILLED}) {
            assertEquals(terminal, TradeStateMachine.mergeOrderAfterDeal(
                    terminal, OrderStatus.SETTLED, true));
            assertEquals(terminal, TradeStateMachine.mergeOrderAfterDeal(
                    terminal, OrderStatus.REFUNDED, false));
        }
    }

    @Test
    public void fullyFilledOrderTakesDealOutcomeOnce() {
        assertEquals(OrderStatus.SETTLED, TradeStateMachine.mergeOrderAfterDeal(
                OrderStatus.PAID, OrderStatus.SETTLED, false));
        assertEquals(OrderStatus.SETTLED, TradeStateMachine.mergeOrderAfterDeal(
                OrderStatus.MATCHED, OrderStatus.SETTLED, false));
        assertEquals(OrderStatus.REFUNDED, TradeStateMachine.mergeOrderAfterDeal(
                OrderStatus.PAID, OrderStatus.REFUNDED, false));
        assertEquals(OrderStatus.SETTLED, TradeStateMachine.mergeOrderAfterDeal(
                OrderStatus.SETTLED, OrderStatus.REFUNDED, false));
    }

    @Test
    public void onlyLockedEscrowCanExpire() {
        assertTrue(TradeStateMachine.canExpireEscrow(TradeStateMachine.ESCROW_LOCKED));
        assertFalse(TradeStateMachine.canExpireEscrow(TradeStateMachine.ESCROW_PENDING));
        assertFalse(TradeStateMachine.canExpireEscrow(TradeStateMachine.ESCROW_COMPLETED));
        assertFalse(TradeStateMachine.canExpireEscrow(TradeStateMachine.ESCROW_REFUNDED));
    }

    @Test
    public void expirationRequiresPositivePastDeadline() {
        assertTrue(TradeStateMachine.isExpired(1000L, 1000L));
        assertTrue(TradeStateMachine.isExpired(1000L, 2000L));
        assertFalse(TradeStateMachine.isExpired(1000L, 999L));
        assertFalse(TradeStateMachine.isExpired(0L, 999999L));
        assertFalse(TradeStateMachine.isExpired(-5L, 999999L));
    }

    @Test
    public void disputeResolutionStatusMatchesDestination() {
        assertEquals(OrderStatus.SETTLED,
                TradeStateMachine.disputeResolutionStatus(true));
        assertEquals(OrderStatus.REFUNDED,
                TradeStateMachine.disputeResolutionStatus(false));
    }

    @Test
    public void exchangeRequestTransitionsAreGuarded() {
        assertTrue(TradeStateMachine.canTransitionRequest(
                TradeStateMachine.REQUEST_PENDING, TradeStateMachine.REQUEST_PAID));
        assertTrue(TradeStateMachine.canTransitionRequest(
                TradeStateMachine.REQUEST_PENDING, TradeStateMachine.REQUEST_CONFIRMED));
        assertTrue(TradeStateMachine.canTransitionRequest(
                TradeStateMachine.REQUEST_PENDING, TradeStateMachine.REQUEST_CANCELLED));
        assertTrue(TradeStateMachine.canTransitionRequest(
                TradeStateMachine.REQUEST_PAID, TradeStateMachine.REQUEST_CONFIRMED));
        assertTrue(TradeStateMachine.canTransitionRequest(
                TradeStateMachine.REQUEST_PAID, TradeStateMachine.REQUEST_CANCELLED));

        assertFalse(TradeStateMachine.canTransitionRequest(
                TradeStateMachine.REQUEST_PAID, TradeStateMachine.REQUEST_PENDING));
        assertFalse(TradeStateMachine.canTransitionRequest(
                TradeStateMachine.REQUEST_CONFIRMED, TradeStateMachine.REQUEST_PAID));
        assertFalse(TradeStateMachine.canTransitionRequest(
                TradeStateMachine.REQUEST_CANCELLED, TradeStateMachine.REQUEST_PAID));
    }

    @Test
    public void terminalExchangeRequestNeverRegresses() {
        for (String terminal : new String[]{TradeStateMachine.REQUEST_CONFIRMED,
                TradeStateMachine.REQUEST_CANCELLED}) {
            assertTrue(TradeStateMachine.isRequestTerminal(terminal));
            assertTrue(TradeStateMachine.canTransitionRequest(terminal, terminal));
            assertEquals(terminal, TradeStateMachine.mergeRequestStatus(
                    terminal, TradeStateMachine.REQUEST_PAID));
            assertEquals(terminal, TradeStateMachine.mergeRequestStatus(
                    terminal, TradeStateMachine.REQUEST_CANCELLED));
        }
        assertEquals(TradeStateMachine.REQUEST_PAID,
                TradeStateMachine.mergeRequestStatus(TradeStateMachine.REQUEST_PAID,
                        TradeStateMachine.REQUEST_PENDING));
    }
}
