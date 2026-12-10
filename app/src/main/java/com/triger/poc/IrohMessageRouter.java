package com.triger.poc;

import android.content.Context;
import android.util.Log;
import com.triger.poc.shared.ProtocolJson;
import com.triger.poc.shared.ProtocolValidation;
import com.triger.poc.shared.WireProtocol;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** Routes a single incoming Iroh wire message to the appropriate subsystem. */
final class IrohMessageRouter {

    private final IrohNode node;
    private final PexManager pexManager;
    private final BlockManager blockManager;
    private final ChainSyncManager chainSyncManager;
    private final Context context;
    private final String fromPeerId;
    private final String fullMessage;

    IrohMessageRouter(IrohNode node, PexManager pexManager, BlockManager blockManager,
            ChainSyncManager chainSyncManager, Context context,
            String fromPeerId, String fullMessage) {
        this.node = node;
        this.pexManager = pexManager;
        this.blockManager = blockManager;
        this.chainSyncManager = chainSyncManager;
        this.context = context;
        this.fromPeerId = fromPeerId;
        this.fullMessage = fullMessage;
    }

    void routeMessage() {
        String text = fullMessage;
        Log.d("IrohDebug", "Received raw (len="
                + (text == null ? 0 : text.length()) + "): " + IrohLogUtils.logSnippet(text));
        if (text == null || (!text.startsWith(IrohNode.PING_PREFIX)
                && !text.startsWith(IrohNode.PONG_PREFIX))) {
            Log.i(IrohNode.TAG, "Received raw: " + IrohLogUtils.logSnippet(text));
        }
        if (text == null || text.isEmpty()) {
            return;
        }
        ProtocolValidation.Result validation = validateIncoming(text);
        if (!validation.accepted()) {
            Log.w(IrohNode.TAG, "Protocol: dropping message from " + fromPeerId
                    + ": " + validation.describe() + ", payload="
                    + IrohLogUtils.logSnippet(text));
            NetworkFileLogger.log("IrohNode", "Protocol: dropped message from "
                    + fromPeerId + ": " + validation.describe());
            return;
        }
        if (text.startsWith(IrohNode.PING_PREFIX)) {
            node.sendMessage(fromPeerId, IrohNode.PONG_PREFIX);
            Log.d("Heartbeat", "Pong sent to " + fromPeerId);
        } else if (text.startsWith(IrohNode.PONG_PREFIX)) {
            node.notePongReceived(fromPeerId);
            Log.d("Heartbeat", "Pong received from " + fromPeerId);
        } else if (text.startsWith(ProfileManager.PROFILE_PREFIX)) {
            ProfileManager.PeerProfile profile = ProfileManager.parseIncomingProfile(
                    text.substring(ProfileManager.PROFILE_PREFIX.length()));
            if (profile != null) {
                ProfileManager.savePeerProfile(fromPeerId, profile.username,
                        profile.walletAddress, profile.deviceId,
                        profile.strongBox, profile.frame, profile.avatar);
                node.handleProfile(fromPeerId, profile);
            }
        } else if (text.startsWith(PexManager.PEX_PREFIX)) {
            PexManager.PexResult pex = pexManager.handlePexMessage(
                    context, fromPeerId,
                    text.substring(PexManager.PEX_PREFIX.length()),
                    response -> node.sendMessage(fromPeerId, response));
            for (String peer : pex.announcedPeers) {
                node.notifyPeerDiscovered(peer);
                node.rememberPexPeerAddressing(peer);
                node.sendPexListQuery(peer);
            }
            if (pex.changed) {
                node.connectKnownPeers();
            }
        } else if (text.startsWith(IrohNode.SEARCH_REQUEST_PREFIX)) {
            node.handleSearchRequest(fromPeerId,
                    text.substring(IrohNode.SEARCH_REQUEST_PREFIX.length()));
        } else if (text.startsWith(IrohNode.SEARCH_RESPONSE_PREFIX)) {
            node.handleSearchResponse(
                    text.substring(IrohNode.SEARCH_RESPONSE_PREFIX.length()));
        } else if (text.startsWith(GroupManager.GROUP_FILE_REQ_PREFIX)) {
            GroupManager.getInstance(context).handleFileRequest(fromPeerId,
                    text.substring(GroupManager.GROUP_FILE_REQ_PREFIX.length()));
        } else if (text.startsWith(GroupManager.GROUP_FILE_REQ_ERR_PREFIX)) {
            GroupManager.getInstance(context).handleFileRequestError(fromPeerId,
                    text.substring(GroupManager.GROUP_FILE_REQ_ERR_PREFIX.length()));
        } else if (text.startsWith(IrohNode.CHAT_MSG_PREFIX)) {
            node.handleChatMessage(fromPeerId,
                    text.substring(IrohNode.CHAT_MSG_PREFIX.length()));
        } else if (text.startsWith(IrohNode.TYPING_START_PREFIX)) {
            node.notifyTypingStart(fromPeerId);
        } else if (text.startsWith(IrohNode.TYPING_STOP_PREFIX)) {
            node.notifyTypingStop(fromPeerId);
        } else if (text.startsWith(IrohNode.READ_RECEIPT_PREFIX)) {
            node.handleReadReceipt(fromPeerId,
                    text.substring(IrohNode.READ_RECEIPT_PREFIX.length()));
        } else if (text.startsWith(TransferManager.TRANSFER_PREFIX)) {
            TransferManager.handleIncomingTransfer(context, fromPeerId,
                    text.substring(TransferManager.TRANSFER_PREFIX.length()));
        } else if (text.startsWith(IrohNode.MARKET_ITEM_PREFIX)) {
            node.handleIncomingMarketItem(fromPeerId,
                    text.substring(IrohNode.MARKET_ITEM_PREFIX.length()));
        } else if (text.startsWith(IrohNode.MARKET_MAKER_REQ_PREFIX)) {
            node.handleIncomingMarketMakerRequest(fromPeerId,
                    text.substring(IrohNode.MARKET_MAKER_REQ_PREFIX.length()));
        } else if (text.startsWith(IrohNode.P2P_DISPUTE_VOTE_PREFIX)) {
            node.handleIncomingDisputeVote(fromPeerId,
                    text.substring(IrohNode.P2P_DISPUTE_VOTE_PREFIX.length()));
        } else if (text.startsWith(IrohNode.P2P_DISPUTE_STATUS_PREFIX)) {
            node.handleIncomingDisputeStatus(fromPeerId,
                    text.substring(IrohNode.P2P_DISPUTE_STATUS_PREFIX.length()));
        } else if (text.startsWith(IrohNode.P2P_DISPUTE_PREFIX)) {
            node.handleIncomingDispute(fromPeerId,
                    text.substring(IrohNode.P2P_DISPUTE_PREFIX.length()));
        } else if (text.startsWith(IrohNode.P2P_EXCHANGE_REQUEST_PREFIX)) {
            node.handleIncomingExchangeRequest(fromPeerId,
                    text.substring(IrohNode.P2P_EXCHANGE_REQUEST_PREFIX.length()));
        } else if (text.startsWith(IrohNode.P2P_EXCHANGE_ORDER_STATUS_PREFIX)) {
            node.handleIncomingExchangeOrderStatus(fromPeerId,
                    text.substring(IrohNode.P2P_EXCHANGE_ORDER_STATUS_PREFIX.length()));
        } else if (text.startsWith(
                ExchangeNetworkManager.P2P_ORDER_STATUS_PREFIX)) {
            node.handleIncomingExchangeOrderStatus(fromPeerId,
                    text.substring(ExchangeNetworkManager
                            .P2P_ORDER_STATUS_PREFIX.length()));
        } else if (text.startsWith(IrohNode.P2P_ORDER_PREFIX)) {
            node.handleIncomingExchangeOrder(fromPeerId,
                    text.substring(IrohNode.P2P_ORDER_PREFIX.length()));
        } else if (text.startsWith(IrohNode.P2P_EXCHANGE_ORDER_PREFIX)) {
            node.handleIncomingExchangeOrder(fromPeerId,
                    text.substring(IrohNode.P2P_EXCHANGE_ORDER_PREFIX.length()));
        } else if (text.startsWith(IrohNode.P2P_EXCHANGE_STATUS_PREFIX)) {
            node.handleIncomingExchangeStatus(fromPeerId,
                    text.substring(IrohNode.P2P_EXCHANGE_STATUS_PREFIX.length()));
        } else if (text.startsWith(IrohNode.P2P_EXCHANGE_REMOVE_PREFIX)) {
            node.handleIncomingExchangeRemove(fromPeerId,
                    text.substring(IrohNode.P2P_EXCHANGE_REMOVE_PREFIX.length()));
        } else if (text.startsWith(IrohNode.P2P_EXCHANGE_PREFIX)) {
            node.handleIncomingExchangeOffer(fromPeerId,
                    text.substring(IrohNode.P2P_EXCHANGE_PREFIX.length()));
        } else if (text.startsWith(IrohNode.PRICE_UPDATE_PREFIX)) {
            node.handleIncomingPriceUpdate(fromPeerId,
                    text.substring(IrohNode.PRICE_UPDATE_PREFIX.length()));
        } else if (text.startsWith(IrohNode.GET_BLOCK_REQ_PREFIX)) {
            blockManager.handleBlockRequest(fromPeerId,
                    text.substring(IrohNode.GET_BLOCK_REQ_PREFIX.length()),
                    response -> node.sendMessage(fromPeerId, response),
                    node::log);
        } else if (text.startsWith(BlockManager.BLOCK_RESP_PREFIX)) {
            node.handleBlockResponse(fromPeerId,
                    text.substring(BlockManager.BLOCK_RESP_PREFIX.length()));
        } else if (chainSyncManager != null
                && text.startsWith(ChainSyncManager.GET_CHAIN_REQ_PREFIX)) {
            chainSyncManager.handleChainRequest(fromPeerId,
                    text.substring(ChainSyncManager.GET_CHAIN_REQ_PREFIX.length()),
                    response -> node.sendMessage(fromPeerId, response));
        } else if (chainSyncManager != null
                && text.startsWith(ChainSyncManager.CHAIN_RESP_PREFIX)) {
            handleChainResponse(
                    text.substring(ChainSyncManager.CHAIN_RESP_PREFIX.length()));
        } else if (text.startsWith(IrohNode.NEWS_BROADCAST_PREFIX)) {
            node.handleIncomingNews(fromPeerId,
                    text.substring(IrohNode.NEWS_BROADCAST_PREFIX.length()));
        } else if (BlockManager.isBlockJson(text)) {
            blockManager.handleIncomingBlock(fromPeerId, text);
        } else {
            handleUnrecognized(text);
        }
    }

    /**
     * Проверяет версионированный конверт до маршрутизации. Legacy-сообщения без
     * поля {@code v} пропускаются без изменений; для сообщений с версией
     * проверяются диапазон версий и обязательные поля типа сообщения.
     */
    private ProtocolValidation.Result validateIncoming(String text) {
        String prefix = WireProtocol.match(text);
        if (prefix != null) {
            String payload = text.substring(prefix.length());
            if (!ProtocolValidation.isJsonObject(payload)) {
                return ProtocolValidation.legacy();
            }
            return ProtocolValidation.validate(payload,
                    ProtocolValidation.requiredFieldsFor(prefix));
        }
        if (BlockManager.isBlockJson(text)) {
            return ProtocolValidation.validate(text, ProtocolJson.Block.REQUIRED);
        }
        if (ProtocolValidation.isJsonObject(text)) {
            String[] required = TransferManager.isTechnicalTransferPayload(text)
                    ? ProtocolJson.Transfer.REQUIRED : null;
            return ProtocolValidation.validate(text, required);
        }
        return ProtocolValidation.legacy();
    }

    private void handleChainResponse(String chainPayload) {
        int parsedRemoteHeight = 0;
        String parsedRemoteLastHash = "";
        try {
            JSONObject response = new JSONObject(chainPayload);
            parsedRemoteHeight = response.optInt("height", 0);
            parsedRemoteLastHash = response.optString("lastHash", "");
        } catch (Throwable t) {
            Log.e(IrohNode.TAG, "Ignored exception parsing chain response", t);
        }
        final int remoteHeight = parsedRemoteHeight;
        final String remoteLastHash = parsedRemoteLastHash;
        chainSyncManager.handleChainResponse(fromPeerId, chainPayload,
                blocks -> {
                    List<String> jsons = new ArrayList<>();
                    for (ChainSyncManager.Block block : blocks) {
                        jsons.add(block.json);
                    }
                    node.notifyChainSync(fromPeerId, remoteHeight,
                            remoteLastHash, jsons);
                });
    }

    private void handleUnrecognized(String text) {
        if (TransferManager.isTechnicalTransferPayload(text)) {
            Log.i(IrohNode.TAG, "Iroh: routing raw transfer payload from "
                    + fromPeerId + " to TransferManager");
            TransferManager.handleIncomingTransfer(context, fromPeerId, text);
            return;
        }
        if (node.firstIncomingMessageTimingLogged.compareAndSet(false, true)) {
            IrohLogUtils.timing("first message received: peer=" + fromPeerId
                    + ", bytes=" + text.length());
        }
        node.notifyMessage(fromPeerId, text);
    }
}
