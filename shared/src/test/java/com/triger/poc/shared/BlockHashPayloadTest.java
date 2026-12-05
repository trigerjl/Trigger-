package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class BlockHashPayloadTest {

    @Test
    public void buildConcatenatesFieldsInOrder() {
        String payload = BlockHashPayload.build(
                7, "prev", 1234L, "validator", "device", "sim", "data");
        assertEquals("7prev1234validatordevicesimdata", payload);
    }

    @Test
    public void buildTreatsNullsAsEmptyStrings() {
        String payload = BlockHashPayload.build(0, null, 0L, null, null, null, null);
        assertEquals("00", payload);
    }

    @Test
    public void buildKeepsEmptyStrings() {
        String payload = BlockHashPayload.build(1, "", 2L, "", "", "", "");
        assertEquals("12", payload);
    }

    @Test
    public void buildIsStableForSameInputs() {
        String first = BlockHashPayload.build(5, "a", 9L, "v", "d", "s", "x");
        String second = BlockHashPayload.build(5, "a", 9L, "v", "d", "s", "x");
        assertEquals(first, second);
    }
}
