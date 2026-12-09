package com.triger.poc

import computer.iroh.BiStream
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointAddr
import computer.iroh.Incoming
import computer.iroh.RecvStream
import computer.iroh.SendStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

import computer.iroh.Accepting
import computer.iroh.GossipNode
import computer.iroh.TopicDiscoveryOptions
import computer.iroh.TopicEvent
import computer.iroh.TopicSubscription
import kotlinx.coroutines.TimeoutCancellationException

object IrohIo {
    private const val MAX_MESSAGE_BYTES = 1 shl 20
    const val MAX_FILE_CHUNK_BYTES = 64 * 1024
    private const val MAX_FILE_HEADER_BYTES = 64 * 1024
    private const val ANNOUNCE_PAYLOAD = "triger-global/announce/v1"

    @JvmStatic
    fun defaultTopicDiscoveryOptions(): TopicDiscoveryOptions = TopicDiscoveryOptions(
        maxPeersPerRound = 5u,
        connectionTimeoutMs = 15_000u,
        announceIntervalMs = 60_000u,
        discoveryIntervalMs = 30_000u,
        discoveryIntervalNoPeersMs = 5_000u,
    )

    @JvmStatic
    fun spawnGossipNode(endpoint: Endpoint): GossipNode = runBlocking {
        GossipNode.spawn(endpoint)
    }

    @JvmStatic
    fun subscribeWithDiscovery(
        node: GossipNode,
        topicId: ByteArray,
        bootstrapPeers: List<String>,
        options: TopicDiscoveryOptions?
    ): TopicSubscription = runBlocking {
        node.subscribeWithDiscovery(topicId, bootstrapPeers, options)
    }

    @JvmStatic
    fun subscribeWithDiscovery(
        node: GossipNode,
        topicId: ByteArray,
        bootstrapPeers: List<String>,
        options: TopicDiscoveryOptions?,
        timeoutMs: Long
    ): TopicSubscription = runBlocking {
        withTimeout(timeoutMs) {
            node.subscribeWithDiscovery(topicId, bootstrapPeers, options)
        }
    }

    @JvmStatic
    fun subscribeWithDiscoveryJoined(
        node: GossipNode,
        topicId: ByteArray,
        bootstrapPeers: List<String>,
        options: TopicDiscoveryOptions?
    ): TopicSubscription = runBlocking {
        node.subscribeWithDiscoveryJoined(topicId, bootstrapPeers, options)
    }

    @JvmStatic
    fun nextTopicEvent(sub: TopicSubscription, timeoutMs: Long = 30_000L): TopicEvent? = runBlocking {
        try {
            withTimeout(timeoutMs) { sub.nextEvent() }
        } catch (_: TimeoutCancellationException) {
            null
        }
    }

    @JvmStatic
    fun discoveredPeerCount(sub: TopicSubscription): Int = runBlocking {
        sub.discoveredPeerCount().toInt()
    }

    @JvmStatic
    fun broadcastTopicMessage(sub: TopicSubscription, message: ByteArray): Unit = runBlocking {
        sub.broadcast(message)
    }

    @JvmStatic
    fun acceptNext(endpoint: Endpoint): Incoming? = runBlocking {
        endpoint.acceptNext()
    }

    @JvmStatic
    fun beginAcceptIncoming(incoming: Incoming): Accepting = runBlocking {
        incoming.accept()
    }

    @JvmStatic
    fun acceptingAlpn(accepting: Accepting): String = runBlocking {
        String(accepting.alpn(), StandardCharsets.UTF_8)
    }

    @JvmStatic
    fun finishAcceptIncoming(accepting: Accepting): Connection =
        finishAcceptIncoming(accepting, 30_000L)

    @JvmStatic
    fun finishAcceptIncoming(accepting: Accepting, timeoutMs: Long): Connection = runBlocking {
        withTimeout(timeoutMs) {
            accepting.connect()
        }
    }

    @JvmStatic
    fun handleGossipConnection(
        node: GossipNode,
        connection: Connection,
        timeoutMs: Long = 30_000L
    ): Unit = runBlocking {
        withTimeout(timeoutMs) {
            node.handleConnection(connection)
        }
    }

    @JvmStatic
    fun closeAccepting(accepting: Accepting) {
        try {
            accepting.close()
        } catch (ignored: Throwable) {
            android.util.Log.e("IrohIo", "Ignored exception closing accepting", ignored)
        }
    }

    @JvmStatic
    fun connectWithTimeout(
        endpoint: Endpoint,
        addr: EndpointAddr,
        alpn: ByteArray,
        timeoutMs: Long
    ): Connection = runBlocking {
        withTimeout(timeoutMs) {
            endpoint.connect(addr, alpn)
        }
    }

    @JvmStatic
    fun openBi(connection: Connection): BiStream = runBlocking {
        connection.openBi()
    }

    @JvmStatic
    fun acceptBi(connection: Connection): BiStream = runBlocking {
        connection.acceptBi()
    }

    @JvmStatic
    fun sendText(stream: SendStream, text: String) {
        val payload = text.toByteArray(StandardCharsets.UTF_8)
        require(payload.size <= MAX_MESSAGE_BYTES) { "frame too large: ${payload.size}" }
        val frame = ByteBuffer.allocate(4 + payload.size).putInt(payload.size).put(payload).array()
        runBlocking {
            withTimeout(30_000L) {
                stream.writeAll(frame)
                stream.finish()
            }
        }
    }

    @JvmStatic
    fun receiveText(stream: RecvStream): String = runBlocking {
        withTimeout(30_000L) {
            val header = stream.readExact(4u)
            val length = ByteBuffer.wrap(header).int
            require(length in 0..MAX_MESSAGE_BYTES) { "invalid frame length: $length" }
            val payload = if (length == 0) ByteArray(0) else stream.readExact(length.toUInt())
            String(payload, StandardCharsets.UTF_8)
        }
    }

    // --- File transfer framing (one bi-stream: header + N chunks, no finish per frame) ---

    @JvmStatic
    fun encodeFrame(payload: ByteArray): ByteArray {
        require(payload.size <= MAX_MESSAGE_BYTES) { "frame too large: ${payload.size}" }
        return ByteBuffer.allocate(4 + payload.size).putInt(payload.size).put(payload).array()
    }

    @JvmStatic
    fun writeFrameTo(out: OutputStream, payload: ByteArray) {
        out.write(encodeFrame(payload))
        out.flush()
    }

    @JvmStatic
    fun readFrameFrom(input: InputStream, maxLen: Int = MAX_MESSAGE_BYTES): ByteArray {
        val header = ByteArray(4)
        readFully(input, header, 4)
        val length = ByteBuffer.wrap(header).int
        require(length in 0..maxLen) { "invalid frame length: $length" }
        if (length == 0) return ByteArray(0)
        val payload = ByteArray(length)
        readFully(input, payload, length)
        return payload
    }

    @JvmStatic
    fun sendFileHeader(stream: SendStream, headerJson: String) {
        val payload = headerJson.toByteArray(StandardCharsets.UTF_8)
        require(payload.size <= MAX_FILE_HEADER_BYTES) { "file header too large: ${payload.size}" }
        val frame = encodeFrame(payload)
        runBlocking {
            withTimeout(30_000L) {
                stream.writeAll(frame)
            }
        }
    }

    @JvmStatic
    fun sendFileChunk(stream: SendStream, chunkBytes: ByteArray) {
        require(chunkBytes.size <= MAX_FILE_CHUNK_BYTES) {
            "chunk too large: ${chunkBytes.size} (max $MAX_FILE_CHUNK_BYTES)"
        }
        val frame = encodeFrame(chunkBytes)
        runBlocking {
            withTimeout(30_000L) {
                stream.writeAll(frame)
            }
        }
    }

    @JvmStatic
    fun receiveFileHeader(stream: RecvStream): String = runBlocking {
        withTimeout(30_000L) {
            val header = stream.readExact(4u)
            val length = ByteBuffer.wrap(header).int
            require(length in 0..MAX_FILE_HEADER_BYTES) { "invalid file header length: $length" }
            val payload = if (length == 0) ByteArray(0) else stream.readExact(length.toUInt())
            String(payload, StandardCharsets.UTF_8)
        }
    }

    @JvmStatic
    fun receiveFileChunk(stream: RecvStream, expectedLen: Int): ByteArray = runBlocking {
        require(expectedLen in 0..MAX_FILE_CHUNK_BYTES) {
            "invalid expected chunk length: $expectedLen"
        }
        withTimeout(30_000L) {
            val header = stream.readExact(4u)
            val length = ByteBuffer.wrap(header).int
            require(length == expectedLen) {
                "chunk length mismatch: got $length expected $expectedLen"
            }
            if (length == 0) ByteArray(0) else stream.readExact(length.toUInt())
        }
    }

    @JvmStatic
    fun finishSend(stream: SendStream) {
        runBlocking {
            withTimeout(30_000L) {
                stream.finish()
            }
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray, len: Int) {
        var off = 0
        while (off < len) {
            val n = input.read(buf, off, len - off)
            if (n < 0) throw java.io.IOException("Unexpected EOF: $off/$len")
            off += n
        }
    }
}
