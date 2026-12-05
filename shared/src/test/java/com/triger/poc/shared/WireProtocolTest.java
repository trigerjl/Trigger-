package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

public class WireProtocolTest {

    @Test
    public void allPrefixesAreUnique() {
        Set<String> unique = new HashSet<>(WireProtocol.ALL);
        assertEquals(WireProtocol.ALL.size(), unique.size());
    }

    @Test
    public void legacyOrderPrefixIsAlsoPresent() {
        assertTrue(WireProtocol.ALL.contains(WireProtocol.P2P_ORDER));
        assertTrue(WireProtocol.ALL.contains(WireProtocol.P2P_EXCHANGE_ORDER));
    }

    @Test
    public void keyPrefixesKeepWireFormat() {
        assertEquals("__triger_msg__", WireProtocol.CHAT_MESSAGE);
        assertEquals("__triger_transfer__", WireProtocol.TRANSFER);
        assertEquals("P2P_ORDER:", WireProtocol.P2P_ORDER);
        assertEquals("PRICE_UPDATE:", WireProtocol.PRICE_UPDATE);
    }
}
