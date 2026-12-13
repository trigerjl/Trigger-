package com.triger.poc;

import android.content.Context;
import android.text.TextUtils;
import android.util.Log;

import com.triger.poc.shared.ProtocolVersion;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class ChainSyncManager {

    public static final String GET_CHAIN_REQ_PREFIX = "__triger_get_chain_req__";
    public static final String CHAIN_RESP_PREFIX = "__triger_chain_resp__";

    private static final String TAG = "ChainSyncManager";
    private static final String MINING_TAG = "Mining";
    private static final int MAX_CHAIN_SYNC_BLOCKS = 10;
    private static final long VALIDATOR_RESYNC_INTERVAL_MS = 5000L;
    private static final int MAX_EMPTY_CHAIN_RESPONSES = 3;
    private static final long EMPTY_CHAIN_RETRY_MIN_INTERVAL_MS = 5000L;

    private final Context context;
    private final BiConsumer<String, String> sender;
    private final Runnable validatorResync;
    private final Map<String, RetryState> retryStates = new ConcurrentHashMap<>();
    private final AtomicLong lastValidatorResyncMs = new AtomicLong();
    private final ScheduledExecutorService retryExecutor = Executors.newSingleThreadScheduledExecutor();

    public static final class Block {
        public final String json;
        public final int index;
        public final String hash;
        public final String prevHash;
        private final JSONObject object;

        private Block(String json, JSONObject object, int index, String hash, String prevHash) {
            this.json = json;
            this.object = object;
            this.index = index;
            this.hash = hash;
            this.prevHash = prevHash;
        }
    }

    private static final class RetryState {
        long lastEmptyAtMs;
        int emptyCount;
        boolean retryScheduled;
    }

    public ChainSyncManager(Context context, BiConsumer<String, String> sender,
                            Runnable validatorResync) {
        this.context = context == null ? null : context.getApplicationContext();
        this.sender = sender;
        this.validatorResync = validatorResync;
    }

    public void requestChainFromPeer(String peerId, Consumer<String> requestSender) {
        String peer = peerId == null ? "" : peerId.trim();
        Consumer<String> target = senderFor(peer, requestSender);
        if (peer.isEmpty() || context == null || target == null) {
            return;
        }
        BlockStorage storage = new BlockStorage(context);
        sendChainRequestNow(peer, storage.getBlockCount(), storage.getLastBlockHash(), target);
    }

    public void handleChainRequest(String jsonPayload, Consumer<String> responseSender) {
        handleChainRequest("", jsonPayload, responseSender);
    }

    public void handleChainRequest(String from, String jsonPayload,
                                   Consumer<String> responseSender) {
        if (context == null || responseSender == null) {
            return;
        }
        try {
            BlockStorage storage = new BlockStorage(context);
            int last = storage.getLastBlockIndex();
            int height = Math.max(0, last + 1);
            int remoteHeight = 0;
            try {
                remoteHeight = new JSONObject(jsonPayload == null ? "" : jsonPayload)
                        .optInt("height", 0);
            } catch (Throwable ignored) {
                android.util.Log.e("ChainSyncManager", "Ignored exception in ChainSyncManager", ignored);
                NetworkFileLogger.log("ChainSyncManager", "Ignored exception: " + ignored.getMessage());
            }
            int start = Math.max(0, remoteHeight);
            int end = Math.min(last, start + MAX_CHAIN_SYNC_BLOCKS - 1);
            JSONArray blocks = new JSONArray();
            for (int i = start; i <= end; i++) {
                String block = storage.getBlock(i);
                if (block != null) {
                    blocks.put(block);
                }
            }
            JSONArray validators = new JSONArray();
            for (String validator : ValidatorManager.getValidators(context)) {
                validators.put(validator);
            }
            JSONObject response = new JSONObject();
            response.put(ProtocolVersion.FIELD, ProtocolVersion.CURRENT);
            response.put("height", height);
            response.put("lastHash", storage.getLastBlockHash());
            response.put("blocks", blocks);
            response.put("validators", validators);
            responseSender.accept(CHAIN_RESP_PREFIX + response.toString());
            log("Chain: CHAIN_RESP sent" + describeTarget(from) + ", height=" + height
                    + ", blocks=" + blocks.length() + ", validators=" + validators.length());
            Log.d(MINING_TAG, "Chain height reported: " + height
                    + describeTarget(from) + ", blocks=" + blocks.length());
        } catch (Throwable t) {
            Log.w(TAG, "Chain: failed to handle request" + describeTarget(from), t);
        }
    }

    public void handleChainResponse(String jsonPayload,
                                    Consumer<List<Block>> blockApplier) {
        handleChainResponse("", jsonPayload, blockApplier);
    }

    public void handleChainResponse(String from, String jsonPayload,
                                    Consumer<List<Block>> blockApplier) {
        if (context == null) {
            return;
        }
        String peer = from == null ? "" : from.trim();
        Consumer<String> requestSender = senderFor(peer, null);
        try {
            JSONObject response = new JSONObject(jsonPayload == null ? "" : jsonPayload);
            int remoteHeight = response.optInt("height", 0);
            String remoteLastHash = response.optString("lastHash", "");
            handleValidators(peer, response);

            List<Block> blocks = parseBlocks(response.optJSONArray("blocks"));
            BlockStorage storage = new BlockStorage(context);
            int before = storage.getBlockCount();
            String localLastHash = storage.getLastBlockHash();
            if (remoteHeight <= 0 || blocks.isEmpty()) {
                if (remoteHeight > 0) {
                    handleEmptyChainResponse(peer, remoteHeight, requestSender);
                } else {
                    clearChainRetryState(peer);
                }
                return;
            }
            clearChainRetryState(peer);
            if (before > 0 && remoteHeight > before) {
                for (Block block : blocks) {
                    if (block.index != before) {
                        continue;
                    }
                    if (!block.prevHash.equals(localLastHash)) {
                        log("Chain: fork detected, requesting full chain");
                        sendChainRequestNow(peer, 0, localLastHash, requestSender);
                        return;
                    }
                    break;
                }
            }
            if (remoteHeight <= before) {
                log("Chain: peer " + peer + " is not ahead ("
                        + remoteHeight + " <= " + before + ")");
                return;
            }
            List<Block> valid = validateBlocks(storage, blocks);
            if (valid.isEmpty()) {
                handleEmptyChainResponse(peer, remoteHeight, requestSender);
                return;
            }
            log("Chain: CHAIN_RESP from " + peer + ", remoteHeight=" + remoteHeight
                    + ", blocks=" + valid.size() + ", lastHash=" + remoteLastHash);
            if (blockApplier != null) {
                blockApplier.accept(valid);
            }
            int after = storage.getBlockCount();
            Log.d(MINING_TAG, "Chain updated, height: " + after
                    + " (remoteHeight=" + remoteHeight + ", accepted=" + valid.size()
                    + ", from=" + peer + ")");
            if (after > before && after < remoteHeight) {
                requestChainFromPeer(peer, requestSender);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Chain: failed to handle response" + describeTarget(peer), t);
        }
    }

    private void handleValidators(String peer, JSONObject response) {
        if (!response.has("validators")) {
            return;
        }
        List<String> remoteValidators = new ArrayList<>();
        JSONArray validatorsArray = response.optJSONArray("validators");
        if (validatorsArray != null) {
            for (int i = 0; i < validatorsArray.length(); i++) {
                String validator = validatorsArray.optString(i, "").trim();
                if (!validator.isEmpty()) {
                    remoteValidators.add(validator);
                }
            }
        }
        boolean adopted = ValidatorManager.voteForValidators(context, peer, remoteValidators);
        if (adopted) {
            log("Chain: validator list updated by consensus, size="
                    + ValidatorManager.getValidatorCount(context));
        }
        List<String> localValidators = ValidatorManager.getValidators(context);
        List<String> remoteSorted = new ArrayList<>(remoteValidators);
        Collections.sort(remoteSorted);
        if (!remoteValidators.isEmpty()) {
            ValidatorManager.markSyncedWithPeers();
        }
        Log.d(TAG, "Chain: validators local=" + localValidators
                + ", remote=" + remoteSorted);
        if (!remoteSorted.isEmpty() && !localValidators.containsAll(remoteSorted)) {
            long now = System.currentTimeMillis();
            long last = lastValidatorResyncMs.get();
            if (now - last >= VALIDATOR_RESYNC_INTERVAL_MS
                    && lastValidatorResyncMs.compareAndSet(last, now)) {
                log("Chain: validator lists differ, requesting chain from all peers");
                if (validatorResync != null) {
                    validatorResync.run();
                }
            }
        }
    }

    private List<Block> parseBlocks(JSONArray array) {
        List<Block> blocks = new ArrayList<>();
        if (array == null) {
            return blocks;
        }
        for (int i = 0; i < array.length(); i++) {
            String raw = array.optString(i, null);
            if (raw == null || raw.trim().isEmpty()) {
                continue;
            }
            try {
                JSONObject obj = new JSONObject(raw);
                int index = obj.optInt("index", -1);
                String hash = obj.optString("hash", "").trim();
                if (index < 0 || hash.isEmpty()) {
                    continue;
                }
                blocks.add(new Block(raw, obj, index, hash, obj.optString("prevHash", "")));
            } catch (Throwable ignored) {
                android.util.Log.e("ChainSyncManager", "Ignored exception in ChainSyncManager", ignored);
                NetworkFileLogger.log("ChainSyncManager", "Ignored exception: " + ignored.getMessage());
            }
        }
        return blocks;
    }

    private List<Block> validateBlocks(BlockStorage storage, List<Block> blocks) {
        List<Block> valid = new ArrayList<>();
        boolean spv = storage.isSpvMode();
        for (Block block : blocks) {
            JSONObject obj = block.object;
            if (obj == null) {
                continue;
            }
            boolean headerOnly = !obj.has("signature") || !obj.has("data");
            boolean accepted = headerOnly
                    ? spv && BlockStorage.verifyHeader(context, obj)
                    : BlockStorage.isBlockValid(context, obj);
            if (accepted) {
                valid.add(block);
            }
        }
        return valid;
    }

    private void handleEmptyChainResponse(String peer, int remoteHeight,
                                          Consumer<String> requestSender) {
        if (peer.isEmpty() || context == null || requestSender == null) {
            return;
        }
        BlockStorage storage = new BlockStorage(context);
        int localHeight = storage.getBlockCount();
        String localLastHash = storage.getLastBlockHash();
        long now = System.currentTimeMillis();
        RetryState state = retryStates.computeIfAbsent(peer, key -> new RetryState());
        synchronized (state) {
            long elapsed = now - state.lastEmptyAtMs;
            if (state.lastEmptyAtMs > 0L && elapsed < EMPTY_CHAIN_RETRY_MIN_INTERVAL_MS) {
                if (!state.retryScheduled) {
                    state.retryScheduled = true;
                    long delay = EMPTY_CHAIN_RETRY_MIN_INTERVAL_MS - elapsed;
                    retryExecutor.schedule(() -> {
                        synchronized (state) {
                            state.retryScheduled = false;
                        }
                        BlockStorage retryStorage = context == null ? null
                                : new BlockStorage(context);
                        int retryHeight = retryStorage == null ? localHeight
                                : retryStorage.getBlockCount();
                        String retryHash = retryStorage == null ? localLastHash
                                : retryStorage.getLastBlockHash();
                        sendChainRequestNow(peer, retryHeight, retryHash, requestSender);
                    }, delay, TimeUnit.MILLISECONDS);
                    log("Chain: empty CHAIN_RESP from " + peer
                            + " arrived too fast, retry in " + delay + "ms");
                }
                return;
            }
            state.lastEmptyAtMs = now;
            state.retryScheduled = false;
            state.emptyCount++;
            if (state.emptyCount < MAX_EMPTY_CHAIN_RESPONSES) {
                log("Chain: empty CHAIN_RESP " + state.emptyCount + "/"
                        + MAX_EMPTY_CHAIN_RESPONSES + " from " + peer
                        + ", remoteHeight=" + remoteHeight + ", retry at height=" + localHeight);
                sendChainRequestNow(peer, localHeight, localLastHash, requestSender);
                return;
            }
            retryStates.remove(peer, state);
            Log.w(TAG, "Chain: fork detected after " + state.emptyCount
                    + " empty responses from " + peer);
        }
    }

    private void clearChainRetryState(String peer) {
        if (peer != null && !peer.trim().isEmpty()) {
            retryStates.remove(peer.trim());
        }
    }

    private void sendChainRequestNow(String peer, int height, String lastHash,
                                     Consumer<String> requestSender) {
        if (peer == null || peer.isEmpty() || requestSender == null) {
            return;
        }
        try {
            String knownHash = lastHash;
            if (TextUtils.isEmpty(knownHash)) {
                knownHash = context == null ? "" : new BlockStorage(context).getLastBlockHash();
            }
            int requestHeight = Math.max(0, height);
            JSONObject request = new JSONObject();
            request.put(ProtocolVersion.FIELD, ProtocolVersion.CURRENT);
            request.put("height", requestHeight);
            request.put("lastHash", knownHash == null ? "" : knownHash);
            requestSender.accept(GET_CHAIN_REQ_PREFIX + request.toString());
            log("Chain: GET_CHAIN_REQ sent to " + peer + ", height=" + requestHeight);
        } catch (Throwable t) {
            Log.w(TAG, "Chain: failed to build request for " + peer, t);
        }
    }

    private Consumer<String> senderFor(String peer, Consumer<String> explicit) {
        if (explicit != null) {
            return explicit;
        }
        if (sender == null || peer == null || peer.isEmpty()) {
            return null;
        }
        return payload -> sender.accept(peer, payload);
    }

    private static String describeTarget(String peer) {
        return peer == null || peer.trim().isEmpty() ? "" : " to " + peer.trim();
    }

    private static void log(String message) {
        Log.i(TAG, message);
        NetworkFileLogger.log(TAG, message);
    }
}
