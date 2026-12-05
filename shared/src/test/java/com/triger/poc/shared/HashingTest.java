package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class HashingTest {

    @Test
    public void sha256MatchesKnownVector() {
        assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Hashing.sha256Hex("abc"));
        assertEquals(
                "0xba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Hashing.sha256Hex0x("abc"));
        assertEquals(
                Hashing.sha256Hex("abc"),
                Hashing.sha256Hex("abc".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void hexEncodesBytesWithLeadingZeros() {
        assertEquals("000f10ff", Hashing.hex(new byte[]{0x00, 0x0F, 0x10, (byte) 0xFF}));
        assertEquals("", Hashing.hex(null));
    }

    @Test
    public void nullStringHashesAsEmptyInput() {
        assertEquals(Hashing.sha256Hex(""), Hashing.sha256Hex((String) null));
        assertEquals(32, Hashing.sha256(null).length);
        assertTrue(Hashing.sha256Hex("abc").matches("[0-9a-f]{64}"));
    }
}
