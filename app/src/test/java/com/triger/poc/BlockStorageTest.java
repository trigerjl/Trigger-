package com.triger.poc;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class BlockStorageTest {

    private static final String VALIDATOR =
            "0x1234567890abcdef1234567890abcdef12345678";

    private static JSONObject newBlock(String prevHash) throws Exception {
        JSONObject block = new JSONObject();
        block.put("index", 1);
        block.put("prevHash", prevHash);
        block.put("timestamp", 1770000000000L);
        block.put("validator", VALIDATOR);
        block.put(BlockStorage.FIELD_VALIDATOR_DEVICE_ID, "device-1");
        block.put("validator_sim_hash", "sim-1");
        block.put("data", "");
        return block;
    }

    @Test
    public void computedBlockHashPassesValidation() throws Exception {
        JSONObject block = newBlock("0xabc");
        String hash = BlockStorage.computeBlockHash(block);

        assertTrue(hash.startsWith("0x"));
        assertEquals(66, hash.length());

        block.put("hash", hash);
        assertTrue(BlockStorage.verifyBlockHash(block));
    }

    @Test
    public void tamperedPrevHashFailsValidation() throws Exception {
        JSONObject block = newBlock("0xabc");
        String originalHash = BlockStorage.computeBlockHash(block);
        block.put("hash", originalHash);

        block.put("prevHash", "0xdeadbeef");

        assertNotEquals(originalHash, BlockStorage.computeBlockHash(block));
        assertFalse(BlockStorage.verifyBlockHash(block));
    }
}
