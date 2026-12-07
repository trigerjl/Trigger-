package com.triger.poc;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class P2PExchangeManagerDisputeTest {

    private static final class RecordingFinalizer implements P2PExchangeManager.DealFinalizer {
        final AtomicInteger calls = new AtomicInteger();
        volatile String lastDealId;
        volatile String lastStatus;
        RuntimeException toThrow;

        @Override
        public void finalizeDeal(String dealId, String status) {
            calls.incrementAndGet();
            lastDealId = dealId;
            lastStatus = status;
            if (toThrow != null) {
                throw toThrow;
            }
        }
    }

    private static final class RecordingBroadcaster implements P2PExchangeManager.StatusBroadcaster {
        final AtomicInteger calls = new AtomicInteger();
        volatile String lastDealId;
        volatile String lastStatus;
        RuntimeException toThrow;

        @Override
        public void broadcastDealStatus(String dealId, String status) {
            calls.incrementAndGet();
            lastDealId = dealId;
            lastStatus = status;
            if (toThrow != null) {
                throw toThrow;
            }
        }
    }

    private static final class RecordingNotify implements Runnable {
        final AtomicInteger calls = new AtomicInteger();

        @Override
        public void run() {
            calls.incrementAndGet();
        }
    }

    private void runCore(String dealId, boolean releaseToBuyer,
                         RecordingFinalizer f, RecordingBroadcaster b, RecordingNotify n) {
        P2PExchangeManager.handleDisputeResolvedCore(dealId, releaseToBuyer, f, b, n);
    }

    @Test
    public void releaseToBuyerTrue_broadcastsAndFinalizesSettled_andNotifies() {
        RecordingFinalizer f = new RecordingFinalizer();
        RecordingBroadcaster b = new RecordingBroadcaster();
        RecordingNotify n = new RecordingNotify();

        runCore("deal-1", true, f, b, n);

        assertEquals(1, b.calls.get());
        assertEquals("deal-1", b.lastDealId);
        assertEquals("SETTLED", b.lastStatus);
        assertEquals(1, f.calls.get());
        assertEquals("deal-1", f.lastDealId);
        assertEquals("SETTLED", f.lastStatus);
        assertEquals(1, n.calls.get());
    }

    @Test
    public void releaseToBuyerFalse_broadcastsAndFinalizesRefunded_andNotifies() {
        RecordingFinalizer f = new RecordingFinalizer();
        RecordingBroadcaster b = new RecordingBroadcaster();
        RecordingNotify n = new RecordingNotify();

        runCore("deal-2", false, f, b, n);

        assertEquals(1, b.calls.get());
        assertEquals("deal-2", b.lastDealId);
        assertEquals("REFUNDED", b.lastStatus);
        assertEquals(1, f.calls.get());
        assertEquals("deal-2", f.lastDealId);
        assertEquals("REFUNDED", f.lastStatus);
        assertEquals(1, n.calls.get());
    }

    @Test
    public void nullOrBlankDealId_isNoop() {
        RecordingFinalizer f = new RecordingFinalizer();
        RecordingBroadcaster b = new RecordingBroadcaster();
        RecordingNotify n = new RecordingNotify();

        runCore(null, true, f, b, n);
        runCore("", true, f, b, n);
        runCore("   ", false, f, b, n);

        assertEquals(0, b.calls.get());
        assertEquals(0, f.calls.get());
        assertEquals(0, n.calls.get());
    }

    @Test
    public void repeatedCallInvokesDelegatesTwice_documentsCurrentBehavior() {
        RecordingFinalizer f = new RecordingFinalizer();
        RecordingBroadcaster b = new RecordingBroadcaster();
        RecordingNotify n = new RecordingNotify();

        runCore("deal-3", true, f, b, n);
        runCore("deal-3", true, f, b, n);

        assertEquals(2, b.calls.get());
        assertEquals("deal-3", b.lastDealId);
        assertEquals("SETTLED", b.lastStatus);
        assertEquals(2, f.calls.get());
        assertEquals("deal-3", f.lastDealId);
        assertEquals("SETTLED", f.lastStatus);
        assertEquals(2, n.calls.get());
    }

    @Test
    public void exceptionFromFinalizer_isPropagated() {
        RecordingFinalizer f = new RecordingFinalizer();
        f.toThrow = new RuntimeException("boom-finalizer");
        RecordingBroadcaster b = new RecordingBroadcaster();
        RecordingNotify n = new RecordingNotify();

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> runCore("deal-4", true, f, b, n));
        assertEquals("boom-finalizer", ex.getMessage());
        assertEquals(1, b.calls.get());
        assertEquals(1, f.calls.get());
        assertEquals(0, n.calls.get());
    }

    @Test
    public void exceptionFromBroadcaster_isPropagated() {
        RecordingFinalizer f = new RecordingFinalizer();
        RecordingBroadcaster b = new RecordingBroadcaster();
        b.toThrow = new RuntimeException("boom-broadcast");
        RecordingNotify n = new RecordingNotify();

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> runCore("deal-5", false, f, b, n));
        assertEquals("boom-broadcast", ex.getMessage());
        assertEquals(1, b.calls.get());
        assertEquals(0, f.calls.get());
        assertEquals(0, n.calls.get());
    }
}
