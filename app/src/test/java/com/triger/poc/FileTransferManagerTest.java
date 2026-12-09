package com.triger.poc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Random;

import org.junit.Test;

public class FileTransferManagerTest {

    @Test
    public void chunkedCopy_roundTrip_preservesBytesAndSha256() throws Exception {
        File dir = Files.createTempDirectory("ftm").toFile();
        File src = new File(dir, "src.bin");
        File dst = new File(dir, "dst.bin");

        byte[] data = new byte[1024 * 1024]; // 1 MiB
        new Random(42).nextBytes(data);
        try (FileOutputStream fos = new FileOutputStream(src)) {
            fos.write(data);
        }

        FileTransferManager.FileTransferState state =
                FileTransferManager.prepareOutgoing(src, "peer1");
        assertEquals(FileTransferManager.Status.PENDING, state.status);
        assertEquals(data.length, state.size);
        assertEquals(FileTransferManager.computeSha256(src), state.sha256);

        int chunkSize = 64 * 1024;
        int total = state.totalChunks(chunkSize);
        assertEquals(16, total);

        // write chunks to memory, then feed back into receiveChunkToFile
        for (int i = 0; i < total; i++) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            FileTransferManager.writeChunkToStream(bos, src, i, chunkSize);
            byte[] chunk = bos.toByteArray();
            int expected = (int) Math.min(chunkSize, (long) data.length - (long) i * chunkSize);
            assertEquals(expected, chunk.length);

            long offset = (long) i * chunkSize;
            boolean ok = FileTransferManager.receiveChunkToFile(
                    new ByteArrayInputStream(chunk), dst, offset, chunk.length);
            assertTrue(ok);
        }

        byte[] got = Files.readAllBytes(dst.toPath());
        assertArrayEquals(data, got);
        assertEquals(state.sha256, FileTransferManager.computeSha256(dst));
        deleteRecursively(dir);
    }

    @Test
    public void prepareOutgoing_rejectsTooLargeFile() throws Exception {
        File dir = Files.createTempDirectory("ftm").toFile();
        File big = new File(dir, "big.bin");
        // create sparse-like by writing just over limit marker? no, must be real size; use RAF setLength
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(big, "rw")) {
            raf.setLength(FileMessage.MAX_FILE_BYTES + 1);
        }
        FileTransferManager.FileTransferState state =
                FileTransferManager.prepareOutgoing(big, "peer1");
        assertEquals(FileTransferManager.Status.FAILED, state.status);
        assertEquals(FileMessage.MAX_FILE_BYTES + 1, state.size);
        assertTrue(state.sha256.isEmpty());
        deleteRecursively(dir);
    }

    @Test
    public void prepareOutgoing_rejectsMissingFile() {
        File missing = new File("/tmp/no-such-file-123456.bin");
        FileTransferManager.FileTransferState state =
                FileTransferManager.prepareOutgoing(missing, "peer1");
        assertEquals(FileTransferManager.Status.FAILED, state.status);
    }

    @Test
    public void computeSha256_knownVector() throws Exception {
        File dir = Files.createTempDirectory("ftm").toFile();
        File f = new File(dir, "abc.txt");
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write("abc".getBytes("UTF-8"));
        }
        // SHA-256("abc") known vector
        String expected = "ba7816bf8f01cfea414140de5dae2223"
                + "b00361a396177a9cb410ff61f20015ad";
        assertEquals(expected, FileTransferManager.computeSha256(f));

        // also confirm our toHex matches MessageDigest directly
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update("abc".getBytes("UTF-8"));
        assertEquals(expected, FileTransferManager.toHex(md.digest()));
        deleteRecursively(dir);
    }

    @Test
    public void receiveChunkToFile_returnsFalseOnTruncatedInput() throws Exception {
        File dir = Files.createTempDirectory("ftm").toFile();
        File dst = new File(dir, "dst.bin");
        byte[] truncated = new byte[10];
        boolean ok = FileTransferManager.receiveChunkToFile(
                new ByteArrayInputStream(truncated), dst, 0, 64);
        assertFalse(ok);
        deleteRecursively(dir);
    }

    @Test
    public void fileHeader_buildParse_roundTrip() throws Exception {
        File dir = Files.createTempDirectory("ftm").toFile();
        File src = new File(dir, "pic.png");
        byte[] data = new byte[128];
        new Random(1).nextBytes(data);
        try (FileOutputStream fos = new FileOutputStream(src)) { fos.write(data); }
        FileTransferManager.FileTransferState state = FileTransferManager.prepareOutgoing(src, "peer1");
        String json = FileTransferManager.buildFileHeader(state, "image/png", FileMessage.CHUNK_SIZE);
        assertTrue(FileTransferManager.isFileHeader(json));
        FileTransferManager.FileHeader h = FileTransferManager.parseFileHeader(json);
        assertNotNull(h);
        assertEquals(state.msgId, h.msgId);
        assertEquals("pic.png", h.name);
        assertEquals(128L, h.size);
        assertEquals("image/png", h.mime);
        assertEquals(state.sha256, h.sha256);
        assertEquals(1, h.chunks);
        assertEquals(FileMessage.CHUNK_SIZE, h.chunkSize);
        deleteRecursively(dir);
    }

    @Test
    public void parseFileHeader_rejectsInvalid() {
        assertFalse(FileTransferManager.isFileHeader("{\"type\":\"text\"}"));
        assertFalse(FileTransferManager.isFileHeader("not-json"));
        assertEquals(null, FileTransferManager.parseFileHeader("{\"type\":\"file\",\"name\":\"x\"}"));
    }

    @Test
    public void readWriteChunkBytes_roundTrip() throws Exception {
        File dir = Files.createTempDirectory("ftm").toFile();
        File src = new File(dir, "src.bin");
        File dst = new File(dir, "dst.bin");
        byte[] data = new byte[200000];
        new Random(7).nextBytes(data);
        try (FileOutputStream fos = new FileOutputStream(src)) { fos.write(data); }

        int chunkSize = 64 * 1024;
        int chunks = (data.length + chunkSize - 1) / chunkSize;
        long off = 0;
        for (int i = 0; i < chunks; i++) {
            byte[] chunk = FileTransferManager.readChunk(src, i, chunkSize);
            assertTrue(FileTransferManager.writeChunkBytes(dst, off, chunk, chunk.length));
            off += chunk.length;
        }
        assertArrayEquals(data, Files.readAllBytes(dst.toPath()));
        deleteRecursively(dir);
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursively(c);
        }
        f.delete();
    }
}
