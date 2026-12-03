package com.triger.poc;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class BlockManager {

    public interface OnBlockReceivedListener {
        void onBlock(String fromEndpointId, String blockJson);
    }

    public enum Result {
        VALID,
        INVALID,
        DUPLICATE
    }

    public static final String BLOCK_RESP_PREFIX = "__triger_block_resp__";

    private static final String TAG = "BlockManager";

    private final CopyOnWriteArrayList<OnBlockReceivedListener> listeners =
            new CopyOnWriteArrayList<>();
    private Context appContext;

    public synchronized void init(Context context) {
        if (context != null) {
            appContext = context.getApplicationContext();
        }
    }

    public void addListener(OnBlockReceivedListener listener) {
        if (listener != null) {
            listeners.addIfAbsent(listener);
        }
    }

    public void removeListener(OnBlockReceivedListener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    public void broadcastBlock(String blockJson, List<String> connectedPeers,
                               Consumer<String> sender) {
        if (sender == null) {
            return;
        }
        broadcastBlock(blockJson, connectedPeers,
                (peer, payload) -> sender.accept(payload));
    }

    public void broadcastBlock(String blockJson, List<String> connectedPeers,
                               BiConsumer<String, String> sender) {
        if (blockJson == null || blockJson.isEmpty() || connectedPeers == null
                || connectedPeers.isEmpty() || sender == null) {
            return;
        }
        Log.i(TAG, "Iroh: broadcasting block to " + connectedPeers.size() + " peers");
        for (String peer : connectedPeers) {
            if (peer != null && !peer.isEmpty()) {
                sender.accept(peer, blockJson);
            }
        }
    }

    public void handleBlockRequest(String fromPeerId, String payload,
                                   Consumer<String> responder,
                                   Consumer<String> logger) {
        Context ctx = appContext;
        if (ctx == null || responder == null) {
            return;
        }
        try {
            int index = new JSONObject(payload).optInt("index", -1);
            BlockStorage storage = new BlockStorage(ctx);
            String block = index < 0 ? null : storage.getStoredBlock(index);
            JSONObject response = new JSONObject();
            response.put("index", index);
            response.put("found", block != null);
            if (block != null) {
                response.put("block", new JSONObject(block));
            }
            responder.accept(BLOCK_RESP_PREFIX + response.toString());
            String message = "SPV: BLOCK_RESP sent to " + fromPeerId
                    + ", index=" + index + ", found=" + (block != null);
            Log.i(TAG, message);
            if (logger != null) {
                logger.accept(message);
            }
        } catch (Throwable t) {
            Log.w(TAG, "SPV: failed to handle block request from "
                    + fromPeerId, t);
        }
    }

    public void notifyBlock(String fromPeerId, String blockJson) {
        SignerService.recordBlockReceived(appContext);
        for (OnBlockReceivedListener listener : listeners) {
            try {
                listener.onBlock(fromPeerId, blockJson);
            } catch (Throwable t) {
                Log.w(TAG, "Iroh: block listener failed", t);
            }
        }
    }

    public Result handleIncomingBlock(String fromPeerId, String blockJson) {
        Context ctx = appContext;
        if (ctx == null || blockJson == null || blockJson.trim().isEmpty()) {
            return Result.INVALID;
        }
        try {
            JSONObject obj = new JSONObject(blockJson);
            int index = obj.optInt("index", -1);
            if (index < 0) {
                Log.w(TAG, "Iroh: invalid block index from " + fromPeerId);
                return Result.INVALID;
            }
            BlockStorage storage = new BlockStorage(ctx);
            String hash = obj.optString("hash", "");
            if (storage.hasBlock(index)
                    || (!hash.isEmpty() && storage.hasBlockHash(hash))) {
                return Result.DUPLICATE;
            }
            if (!BlockStorage.isBlockValid(ctx, obj)) {
                Log.w(TAG, "Iroh: invalid block ignored from " + fromPeerId
                        + ", index=" + index);
                return Result.INVALID;
            }
            boolean prevHashMatches = obj.optString("prevHash", "")
                    .equals(storage.getLastBlockHash());
            boolean spv = storage.isSpvMode();
            if (spv) {
                for (JSONObject tx : TransferManager.extractTransactions(
                        obj.optString("data", ""))) {
                    if (!TransferManager.isValidTransaction(tx)) {
                        Log.w(TAG, "Iroh: invalid transaction in block " + index);
                        return Result.INVALID;
                    }
                }
            } else if (!TransferManager.validateBlockData(
                    ctx, storage.getAllBlocks(), obj.optString("data", ""),
                    obj.optString("validator", ""))) {
                Log.w(TAG, "Iroh: block rejected, invalid transaction at index "
                        + index);
                return Result.INVALID;
            }

            notifyBlock(fromPeerId, blockJson);
            if (!prevHashMatches) {
                Log.w(TAG, "Iroh: block " + index
                        + " has unknown prevHash, ignored");
                return Result.INVALID;
            }
            if (!storage.hasBlock(index)) {
                storage.saveBlock(blockJson);
            }
            return Result.VALID;
        } catch (Throwable t) {
            Log.w(TAG, "Iroh: failed to handle block from " + fromPeerId, t);
            return Result.INVALID;
        }
    }

    public static boolean isBlockJson(String text) {
        if (text == null) {
            return false;
        }
        String trimmed = text.trim();
        if (!trimmed.startsWith("{") || !trimmed.contains("\"index\"")
                || !trimmed.contains("\"hash\"")) {
            return false;
        }
        try {
            JSONObject obj = new JSONObject(trimmed);
            return obj.has("index") && obj.has("hash");
        } catch (Throwable ignored) {
            return false;
        }
    }
}
