package com.triger.poc

import computer.iroh.BiStream
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointAddr
import computer.iroh.Incoming
import computer.iroh.RecvStream
import computer.iroh.SendStream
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
}
