package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

public class LogTextTest {

    @Test
    public void redactKeepsOnlyLength() {
        assertEquals("", LogText.redact(null));
        assertEquals("<redacted:5 chars>", LogText.redact("hello"));
    }

    @Test
    public void alpnDecodesUtf8() {
        assertEquals("", LogText.alpn(null));
        assertEquals("triger/1", LogText.alpn("triger/1".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void alpnsJoinsWithComma() {
        assertEquals("", LogText.alpns(null));
        assertEquals("", LogText.alpns(Collections.emptyList()));
        assertEquals("a, b", LogText.alpns(Arrays.asList(
                "a".getBytes(StandardCharsets.UTF_8),
                "b".getBytes(StandardCharsets.UTF_8))));
    }
}
