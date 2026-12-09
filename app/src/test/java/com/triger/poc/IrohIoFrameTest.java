package com.triger.poc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Random;

import org.junit.Test;

public class IrohIoFrameTest {

    @Test
    public void headerFrame_roundTrip() throws Exception {
        String json = "{\"type\":\"file\",\"msgId\":\"abc-123\",\"name\":\"pic.png\",\"size\":12345}";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        IrohIo.writeFrameTo(out, json.getBytes("UTF-8"));

        byte[] framed = out.toByteArray();
        // 4-byte BE length + payload
        assertEquals(4 + json.getBytes("UTF-8").length, framed.length);
        int len = ByteBuffer.wrap(framed, 0, 4).getInt();
        assertEquals(json.getBytes("UTF-8").length, len);

        ByteArrayInputStream in = new ByteArrayInputStream(framed);
        byte[] payload = IrohIo.readFrameFrom(in, 64 * 1024);
        assertEquals(json, new String(payload, "UTF-8"));
    }

    @Test
    public void chunkFrames_roundTrip_multiple() throws Exception {
        byte[] chunk1 = new byte[64 * 1024];
        byte[] chunk2 = new byte[1024];
        new Random(1).nextBytes(chunk1);
        new Random(2).nextBytes(chunk2);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        IrohIo.writeFrameTo(out, chunk1);
        IrohIo.writeFrameTo(out, chunk2); // same "stream" carries multiple frames

        ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());
        byte[] r1 = IrohIo.readFrameFrom(in, 64 * 1024);
        byte[] r2 = IrohIo.readFrameFrom(in, 64 * 1024);
        assertArrayEquals(chunk1, r1);
        assertArrayEquals(chunk2, r2);
        assertEquals(0, in.available());
    }

    @Test
    public void encodeFrame_layout() {
        byte[] payload = new byte[]{1, 2, 3};
        byte[] framed = IrohIo.encodeFrame(payload);
        assertArrayEquals(new byte[]{0, 0, 0, 3, 1, 2, 3}, framed);
    }
}
