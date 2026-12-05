package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PeerNamesTest {

    @Test
    public void emptyEndpointReturnsFallback() {
        assertEquals("Unknown Peer", PeerNames.generate(null));
        assertEquals("Unknown Peer", PeerNames.generate("   "));
        assertEquals("Peer", PeerNames.generate("", null, null, "Peer"));
    }

    @Test
    public void nameIsDeterministicAndTrimsInput() {
        String id = "abcdefghijklmnopqrstuvwxyz234567";
        String name = PeerNames.generate(id);

        assertNotNull(name);
        assertEquals(name, PeerNames.generate(id));
        assertEquals(name, PeerNames.generate("  " + id + "  "));
        assertTrue(name.contains(" "));
    }

    @Test
    public void shortIdTruncatesLongEndpoints() {
        assertEquals("abc", PeerNames.shortId("abc"));
        assertEquals("abcdefghijkl…", PeerNames.shortId("abcdefghijklmnopqrstuvwxyz"));
        assertEquals("", PeerNames.shortId(null));
    }
}
