package com.triger.poc;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import org.json.JSONObject;
import org.web3j.crypto.ECKeyPair;

import com.triger.poc.shared.ProtocolJson;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

public class SignerService extends Service {

    private static final String TAG = "TrigerService";
    private static final String MINING_TAG = "Mining";
    private static final String CHANNEL_ID = "triger_channel";
    private static final int NOTIFICATION_ID = 1;
    public static final String ACTION_BLOCK_SIGNED = "TRIGER_BLOCK_SIGNED";
    public static final String KEY_MINING_ACTIVE = "mining_active";
    public static final String KEY_MINING_START_TIME = "mining_start_time";
    public static final String KEY_LAST_BLOCK_TIME = "last_block_time_ms";
    public static final String KEY_NEXT_BLOCK_AT = "next_block_at_ms";
    private static final int MINING_INTERVAL_SECONDS = 300;
    private static final int MAX_RANDOM_DELAY_SECONDS = 30;
    private static final long BLOCK_RECENT_WINDOW_MS = 30_000L;
    private static final int RETRY_DELAY_MIN_SECONDS = 15;
    private static final int RETRY_DELAY_MAX_SECONDS = 30;
    private static final long NETWORK_SCAN_INTERVAL_SEC = 120L;
    private static final long WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1000L;

    /** Запоминает время последнего блока, полученного от любого узла сети. */
    public static void recordBlockReceived(Context context) {
        if (context == null) {
            return;
        }
        context.getApplicationContext()
                .getSharedPreferences(SettingsActivity.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_BLOCK_TIME, System.currentTimeMillis())
                .apply();
    }

    /** Время последнего блока (локального или полученного от пира), мс. */
    public static long getLastBlockTime(Context context) {
        if (context == null) {
            return 0L;
        }
        return context.getApplicationContext()
                .getSharedPreferences(SettingsActivity.PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(KEY_LAST_BLOCK_TIME, 0L);
    }

    public static void stopMining(Context context) {
        if (context == null) {
            return;
        }
        context.getSharedPreferences(SettingsActivity.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_MINING_ACTIVE, false)
                .putLong(KEY_MINING_START_TIME, 0L)
                .remove(KEY_NEXT_BLOCK_AT)
                .apply();
        try {
            context.stopService(new Intent(context, SignerService.class));
        } catch (Throwable t) {
            Log.w(TAG, "Failed to stop mining service: " + t);
        }
    }

    private ScheduledExecutorService scheduler;
    private ScheduledExecutorService networkScheduler;
    private ConnectivityManager.NetworkCallback networkCallback;
    private final P2PNode p2pNode = P2PNode.getInstance();
    private final IrohNode irohNode = IrohNode.getInstance();
    private final IrohNode.OnBlockListener irohBlockListener = (from, blockJson) -> {
        Log.d(TAG, "Iroh: block received from " + from);
        try {
            org.json.JSONObject obj = new org.json.JSONObject(blockJson);
            int idx = obj.optInt("index", -1);
            Log.d(TAG, "Stability: block received, index = " + idx + ", from = " + from);
        } catch (Exception ignored) {
            android.util.Log.e("SignerService", "Ignored exception in SignerService", ignored);
            NetworkFileLogger.log("SignerService", "Ignored exception: " + ignored.getMessage());
        }
        handleIncomingIrohBlock(blockJson);
    };
    private WifiManager.WifiLock wifiLock;
    private PowerManager.WakeLock wakeLock;
    private boolean observerMode;

    @Override
    public void onCreate() {
        super.onCreate();
        CryptoUtils.setupBouncyCastle();
        createNotificationChannel();
        acquireLocks();
        registerNetworkCallback();
        Log.d(TAG, "Locks acquired");
        Log.d(TAG, "Сервис создан");
    }

    private void registerNetworkCallback() {
        try {
            ConnectivityManager cm =
                    (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return;
            }
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    handleNetworkAvailable();
                }

                @Override
                public void onLost(Network network) {
                    irohNode.notifyNetworkChange();
                }

                @Override
                public void onCapabilitiesChanged(Network network,
                                                  NetworkCapabilities capabilities) {
                    if (capabilities != null
                            && capabilities.hasCapability(
                            NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                        irohNode.notifyNetworkChange();
                    }
                }
            };
            cm.registerDefaultNetworkCallback(networkCallback);
        } catch (Throwable t) {
            Log.w(TAG, "Network callback registration failed: " + t);
        }
    }

    private void handleNetworkAvailable() {
        irohNode.notifyNetworkChange();
        // Old WebSocket subnet scan disabled; Iroh topic discovery handles peer finding.
        // if (NetworkType.WIFI.equals(NetworkType.current(this))
        //         && p2pNode.getConnectedPeers() == 0) {
        //     p2pNode.scanLocalNetwork();
        // }
    }

    private void unregisterNetworkCallback() {
        ConnectivityManager.NetworkCallback callback = networkCallback;
        networkCallback = null;
        if (callback == null) {
            return;
        }
        try {
            ConnectivityManager cm =
                    (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                cm.unregisterNetworkCallback(callback);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Network callback unregistration failed: " + t);
        }
    }

    private void acquireLocks() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Triger:WifiLock");
                wifiLock.setReferenceCounted(false);
                wifiLock.acquire();
                Log.d(TAG, "WifiLock acquired (HIGH_PERF)");
            }
        } catch (Exception e) {
            Log.w(TAG, "WifiLock failed: " + e.getMessage());
        }
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Triger:PartialWakeLock");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS);
                Log.d(TAG, "PartialWakeLock acquired");
            }
        } catch (Exception e) {
            Log.w(TAG, "WakeLock failed: " + e.getMessage());
        }
    }

    private void renewWakeLock() {
        try {
            if (wakeLock != null && !wakeLock.isHeld()) {
                wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS);
            }
        } catch (Exception e) {
            Log.w(TAG, "WakeLock renew failed: " + e.getMessage());
        }
    }

    private void releaseLocks() {
        try {
            if (wifiLock != null && wifiLock.isHeld()) {
                wifiLock.release();
                Log.d(TAG, "WifiLock released");
            }
        } catch (Exception ignored) {
            android.util.Log.e("SignerService", "Ignored exception in SignerService", ignored);
            NetworkFileLogger.log("SignerService", "Ignored exception: " + ignored.getMessage());
        }
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
                Log.d(TAG, "WakeLock released");
            }
        } catch (Exception ignored) {
            android.util.Log.e("SignerService", "Ignored exception in SignerService", ignored);
            NetworkFileLogger.log("SignerService", "Ignored exception: " + ignored.getMessage());
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        boolean phoneStateGranted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.READ_PHONE_STATE)
                == PackageManager.PERMISSION_GRANTED;
        boolean hasSim = phoneStateGranted && SimIdentity.hasRealSim(this);
        observerMode = !hasSim;
        Log.d("Signer", "onStartCommand: startId=" + startId
                + ", phoneStateGranted=" + phoneStateGranted
                + ", hasSim=" + hasSim
                + ", observerMode=" + observerMode);
        Log.i(TAG, observerMode
                ? "Observer mode enabled: no real SIM, mining disabled"
                : "Mining mode enabled");

        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(observerMode
                        ? R.string.observer_mode_notification
                        : R.string.notification_mining_title))
                .setContentText(getString(observerMode
                        ? R.string.observer_mode_desc
                        : R.string.notification_mining_signing))
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true)
                .build();

        startForeground(NOTIFICATION_ID, notification);
        if (observerMode) {
            getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_MINING_ACTIVE, false)
                    .putLong(KEY_MINING_START_TIME, 0L)
                    .remove(KEY_NEXT_BLOCK_AT)
                    .apply();
        } else {
            getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_MINING_ACTIVE, true)
                    .apply();
        }

        // Этот foreground-сервис уже держит сокет и процесс, в том числе в
        // режиме наблюдателя, поэтому отдельный ChatService не нужен.
        stopService(new Intent(this, ChatService.class));

        // P2PNode (локальный скан) стартует первым: прямой контакт через mDNS/P2P
        // должен устанавливаться раньше Relay.
        p2pNode.setSelfDeviceId(KeyManager.getOrCreateDeviceId(this));
        p2pNode.setSelfStrongBoxBacked(DeviceIdentity.isStrongBoxBacked(this));
        ReputationManager.applyHardwareStatus(this);
        NetworkFileLogger.init(getApplicationContext());
        p2pNode.setAppContext(this);
        p2pNode.startNode(8080);
        p2pNode.setBlockStorage(new BlockStorage(this));

        // Майнинг и обмен блоками идут через Iroh.
        irohNode.start(this);
        irohNode.startDiscovery();
        irohNode.startHeartbeat();
        irohNode.addOnBlockListener(irohBlockListener);
        irohNode.requestChainFromAllPeers();

        p2pNode.broadcastBlock("GET_LAST_BLOCK");
        Log.d(TAG, "Broadcast GET_LAST_BLOCK to peers");

        if (!observerMode && (scheduler == null || scheduler.isShutdown())) {
            Log.d(TAG, "Mining interval = " + MINING_INTERVAL_SECONDS
                    + "s + random 0-" + MAX_RANDOM_DELAY_SECONDS + "s");
            // Фиксируем начало сессии майнинга только для новой сессии. При
            // перезапуске сервиса/приложения сохраняем исходное время старта.
            android.content.SharedPreferences miningPrefs =
                    getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE);
            if (miningPrefs.getLong(KEY_MINING_START_TIME, 0L) <= 0L) {
                miningPrefs.edit()
                        .putLong(KEY_MINING_START_TIME, System.currentTimeMillis())
                        .apply();
            }
            initializeLastBlockTime(miningPrefs);
            scheduler = Executors.newSingleThreadScheduledExecutor();
            scheduleNextMining(nextBlockDelayMs());
            Log.d("Signer", "Mining timer started, next block in "
                    + (MINING_INTERVAL_SECONDS + MAX_RANDOM_DELAY_SECONDS / 2)
                    + "s (approx)");
        } else if (observerMode) {
            Log.d("Signer", "Mining timer not started: observer mode (no real SIM)");
        } else {
            Log.d("Signer", "Mining timer already running");
        }

        startNetworkScanLoop();
        return START_STICKY;
    }

    private void startNetworkScanLoop() {
        if (networkScheduler != null && !networkScheduler.isShutdown()) {
            return;
        }
        networkScheduler = Executors.newSingleThreadScheduledExecutor();
        networkScheduler.scheduleWithFixedDelay(() -> {
            try {
                // Old WebSocket subnet scan disabled; Iroh topic discovery handles peer finding.
                // if (NetworkType.WIFI.equals(NetworkType.current(this))
                //         && p2pNode.getConnectedPeers() == 0) {
                //     p2pNode.scanLocalNetwork();
                // }
            } catch (Throwable t) {
                Log.w(TAG, "Periodic P2P scan failed: " + t);
            }
        }, 10L, NETWORK_SCAN_INTERVAL_SEC, TimeUnit.SECONDS);
    }

    private void initializeLastBlockTime(android.content.SharedPreferences prefs) {
        if (prefs.getLong(KEY_LAST_BLOCK_TIME, 0L) > 0L) {
            return;
        }
        BlockStorage storage = new BlockStorage(this);
        int lastIndex = storage.getLastBlockIndex();
        if (lastIndex < 0) {
            return;
        }
        String last = storage.getBlock(lastIndex);
        if (last == null) {
            return;
        }
        try {
            long timestamp = new JSONObject(last).optLong("timestamp", 0L);
            if (timestamp > 0L) {
                prefs.edit().putLong(KEY_LAST_BLOCK_TIME, timestamp).apply();
            }
        } catch (Exception ignored) {
            android.util.Log.e("SignerService", "Ignored exception in SignerService", ignored);
            NetworkFileLogger.log("SignerService", "Ignored exception: " + ignored.getMessage());
        }
    }

    private long nextBlockDelayMs() {
        return randomDelayMs(0, MAX_RANDOM_DELAY_SECONDS)
                + MINING_INTERVAL_SECONDS * 1000L;
    }

    private long randomDelayMs(int minSeconds, int maxSeconds) {
        int min = Math.max(0, minSeconds);
        int max = Math.max(min, maxSeconds);
        int seconds = min + ThreadLocalRandom.current().nextInt(max - min + 1);
        return seconds * 1000L;
    }

    private void scheduleNextMining(long delayMs) {
        ScheduledExecutorService current = scheduler;
        if (current == null || current.isShutdown()) {
            return;
        }
        long nextAt = System.currentTimeMillis() + Math.max(0L, delayMs);
        getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putLong(KEY_NEXT_BLOCK_AT, nextAt)
                .apply();
        Log.d(MINING_TAG, "Next block scheduled in " + (Math.max(0L, delayMs) / 1000L)
                + "s (at=" + nextAt + ")");
        try {
            current.schedule(this::runMiningTick, Math.max(0L, delayMs),
                    TimeUnit.MILLISECONDS);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to schedule mining tick: " + t);
        }
    }

    private void runMiningTick() {
        renewWakeLock();
        if (observerMode) {
            Log.d(TAG, "Observer mode: block creation skipped");
            Log.d(MINING_TAG, "Mining tick skipped: observer mode (no real SIM)");
            return;
        }
        boolean keepMining = true;
        try {
            BlockStorage tickStorage = new BlockStorage(this);
            Log.d(MINING_TAG, "Mining tick: next height="
                    + (tickStorage.getLastBlockIndex() + 1)
                    + ", validatorCount=" + ValidatorManager.getValidatorCount(this)
                    + ", localValidatorIndex=" + ValidatorManager.getLocalValidatorIndex(this));
            long lastBlockTime = getLastBlockTime(this);
            long sinceLastBlockMs = System.currentTimeMillis() - lastBlockTime;
            if (lastBlockTime > 0L && sinceLastBlockMs >= 0L
                    && sinceLastBlockMs < BLOCK_RECENT_WINDOW_MS) {
                long retryMs = randomDelayMs(RETRY_DELAY_MIN_SECONDS,
                        RETRY_DELAY_MAX_SECONDS);
                Log.d(TAG, "Another block was created " + sinceLastBlockMs
                        + " ms ago, retry in " + (retryMs / 1000L) + "s");
                Log.d(MINING_TAG, "Block creation delayed: recent block "
                        + sinceLastBlockMs + " ms ago, retry in " + (retryMs / 1000L) + "s");
                scheduleNextMining(retryMs);
                return;
            }
            keepMining = attemptBlockCreation();
        } catch (Throwable t) {
            Log.e(TAG, "Mining tick failed", t);
            Log.e(MINING_TAG, "Mining tick failed: " + t, t);
        }
        if (keepMining) {
            scheduleNextMining(nextBlockDelayMs());
        }
    }

    private boolean attemptBlockCreation() {
        BlockStorage storage = new BlockStorage(this);
        int index = storage.getLastBlockIndex() + 1;
        List<String> chain = storage.getAllBlocks();
        double reward = Tokenomics.getBlockReward(index);
        boolean canMint = Tokenomics.canMintReward(chain, reward);
        int validatorCount = ValidatorManager.getValidatorCount(this);
        int localValidatorIndex = ValidatorManager.getLocalValidatorIndex(this);
        boolean localTurn = ValidatorManager.isLocalValidatorTurn(this, index);
        Log.d(MINING_TAG, "Creating block at height: " + index
                + " (validatorCount=" + validatorCount
                + ", localValidatorIndex=" + localValidatorIndex
                + ", isLocalValidatorTurn=" + localTurn
                + ", canMintReward=" + canMint + ")");
        Log.d("Signer", "Mining check: blockIndex=" + index + ", reward="
                + Tokenomics.formatAmount(reward) + ", canMintReward=" + canMint);
        if (!canMint) {
            Log.w(TAG, "Emission limit reached: block " + index + " reward "
                    + Tokenomics.formatAmount(reward) + " TRG would exceed "
                    + Tokenomics.formatAmount(Tokenomics.MAX_SUPPLY) + " TRG");
            Log.w(MINING_TAG, "Block not created at height " + index
                    + ": emission limit reached");
            stopMiningWithNotification(R.string.emission_limit_reached);
            return false;
        }

        String address;
        try {
            address = KeyManager.getOrCreateAddress(this);
        } catch (SecureStorageUnavailableException e) {
            Log.e(TAG, "Secure storage unavailable, mining stopped", e);
            Log.e(MINING_TAG, "Block not created at height " + index
                    + ": secure storage unavailable", e);
            stopMining(this);
            return false;
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to get validator address, will retry", e);
            Log.e(MINING_TAG, "Block not created at height " + index
                    + ": address/key unavailable, will retry", e);
            return true;
        }
        Mempool mempool = new Mempool(this);
        List<JSONObject> selected = TransferManager.selectValidTransactions(
                this, chain, mempool.getPendingTransactions(chain), 10);
        String data = TransferManager.packTransactions(selected);
        Log.d(TAG, "Independent mining: creating block index=" + index
                + ", transactions=" + selected.size());
        String blockJson = buildAndSaveBlock(address, data);
        if (blockJson != null) {
            recordBlockReceived(this);
            p2pNode.broadcastBlock(blockJson);
            irohNode.broadcastBlock(blockJson);
            Intent intent = new Intent(ACTION_BLOCK_SIGNED);
            LocalBroadcastManager.getInstance(this).sendBroadcast(intent);
        } else {
            Log.w(MINING_TAG, "Block was not created at height " + index
                    + " (reason logged above)");
        }
        return true;
    }

    /**
     * Блок, пришедший от соседа по Iroh. Запись выполняется один раз:
     * повторные блоки с тем же index игнорируются.
     */
    private void handleIncomingIrohBlock(String blockJson) {
        BlockStorage storage = new BlockStorage(this);
        boolean spv = storage.isSpvMode();
        try {
            JSONObject obj = new JSONObject(blockJson);
            int index = obj.optInt("index", -1);
            String prevHash = obj.optString("prevHash", "");
            if (index < 0 || storage.hasBlock(index)) {
                return;
            }
            if (index > 0 && !prevHash.equals(storage.getLastBlockHash())) {
                Log.w(TAG, "Iroh: block " + index + " has unknown prevHash, ignored");
                return;
            }
            String blockHash = obj.optString("hash", "");
            if (!BlockStorage.isBlockValid(this, obj)) {
                Log.w(TAG, "Iroh: invalid block ignored: " + index);
                return;
            }
            if (!ValidatorManager.isAuthorizedValidatorForBlock(this, index,
                    obj.optString(BlockStorage.FIELD_VALIDATOR_DEVICE_ID, ""))) {
                Log.w(TAG, "Iroh: wrong PoA validator turn for block " + index);
                return;
            }
            if (!spv && !TransferManager.validateBlockData(
                    this, storage.getAllBlocks(), obj.optString("data", ""),
                    obj.optString("validator", ""))) {
                Log.w(TAG, "Block rejected: invalid transaction in block " + index);
                return;
            }
            if (!storage.saveBlock(blockJson)) {
                Log.w(TAG, "Iroh: duplicate block ignored, index=" + index + ", hash=" + blockHash);
                return;
            }
            Log.d(MINING_TAG, "Block saved: " + blockHash + " at height " + index
                    + ", chain height=" + storage.getBlockCount());
            recordBlockReceived(this);
            TransferManager.onBlockConfirmed(this, blockJson);
            String localAddress;
            try {
                localAddress = KeyManager.getOrCreateAddress(this);
            } catch (SecureStorageUnavailableException e) {
                Log.e(TAG, "Secure storage unavailable, cannot update balance", e);
                return;
            }
            if (spv) {
                KeyManager.applyBlockToLocalBalance(this, blockJson, localAddress);
            } else {
                KeyManager.recalculateBalanceFromChain(this, storage, localAddress);
            }
            LocalBroadcastManager.getInstance(this)
                    .sendBroadcast(new Intent(ACTION_BLOCK_SIGNED));
            Log.d(TAG, "Iroh: saved block " + index + " from peer");
        } catch (Exception e) {
            Log.e(TAG, "Iroh: invalid block received", e);
            try {
                Log.e(TAG, "Stability: error = " + e.getMessage());
            } catch (Exception ignored) {
                android.util.Log.e("SignerService", "Ignored exception in SignerService", ignored);
                NetworkFileLogger.log("SignerService", "Ignored exception: " + ignored.getMessage());
            }
        }
    }

    private String buildAndSaveBlock(String validator, String data) {
        if (observerMode) {
            Log.d(TAG, "Observer mode: buildAndSaveBlock skipped");
            Log.d(MINING_TAG, "Block not created: observer mode");
            return null;
        }
        BlockStorage storage = new BlockStorage(this);
        int index = storage.getLastBlockIndex() + 1;
        Log.d(MINING_TAG, "Building block at height: " + index);
        if (!ValidatorManager.isLocalValidatorTurn(this, index)) {
            Log.w(TAG, "PoA: not local validator turn for block " + index);
            Log.w(MINING_TAG, "Block not created at height " + index
                    + ": not local PoA turn (validatorCount="
                    + ValidatorManager.getValidatorCount(this)
                    + ", localIndex=" + ValidatorManager.getLocalValidatorIndex(this) + ")");
            return null;
        }
        List<String> chain = storage.getAllBlocks();
        double reward = Tokenomics.getBlockReward(index);
        if (!Tokenomics.canMintReward(chain, reward)) {
            Log.w(TAG, "Emission limit reached: block " + index + " reward "
                    + Tokenomics.formatAmount(reward) + " TRG would exceed "
                    + Tokenomics.formatAmount(Tokenomics.MAX_SUPPLY) + " TRG");
            Log.w(MINING_TAG, "Block not created at height " + index
                    + ": emission limit reached");
            stopMiningWithNotification(R.string.emission_limit_reached);
            return null;
        }
        String prevHash = (index == 0) ? "0x0" : storage.getLastBlockHash();
        long timestamp = System.currentTimeMillis();
        String validatorDeviceId = DeviceIdentity.getOrCreateDeviceId(this);
        String validatorSimHash = "";
        try {
            validatorSimHash = SimIdentity.getOrCreateSimHash(this);
        } catch (Throwable ignored) {
            android.util.Log.e("SignerService", "Ignored exception in SignerService", ignored);
            NetworkFileLogger.log("SignerService", "Ignored exception: " + ignored.getMessage());
        }
        String hash = BlockStorage.computeBlockHash(index, prevHash, timestamp, validator,
                validatorDeviceId, validatorSimHash, data);
        ECKeyPair keyPair = KeyManager.getOrCreateKeyPair(this);
        if (keyPair == null) {
            Log.e(TAG, "Block not created: signing key unavailable");
            Log.e(MINING_TAG, "Block not created at height " + index
                    + ": signing key unavailable");
            return null;
        }
        String signature;
        try {
            signature = BlockStorage.signBlockHash(hash, keyPair);
        } catch (Exception e) {
            Log.e(TAG, "Block not created: failed to sign block hash", e);
            Log.e(MINING_TAG, "Block not created at height " + index
                    + ": failed to sign block hash", e);
            return null;
        }

        JSONObject obj = new JSONObject();
        try {
            obj.put(ProtocolJson.Block.INDEX, index);
            obj.put(ProtocolJson.Block.PREV_HASH, prevHash);
            obj.put(ProtocolJson.Block.TIMESTAMP, timestamp);
            obj.put(ProtocolJson.Block.VALIDATOR, validator);
            obj.put(ProtocolJson.Block.VALIDATOR_DEVICE_ID, validatorDeviceId);
            if (validatorSimHash != null && !validatorSimHash.trim().isEmpty()) {
                obj.put(ProtocolJson.Block.VALIDATOR_SIM_HASH, validatorSimHash.trim());
            }
            obj.put(ProtocolJson.Block.DATA, data);
            obj.put(ProtocolJson.Block.HASH, hash);
            obj.put(ProtocolJson.Block.SIGNATURE, signature);
        } catch (Exception ignored) {
            android.util.Log.e("SignerService", "Ignored exception in SignerService", ignored);
            NetworkFileLogger.log("SignerService", "Ignored exception: " + ignored.getMessage());
        }

        String json = obj.toString();
        if (!storage.saveBlock(json)) {
            Log.e(TAG, "Block not saved: duplicate index or hash");
            Log.e(MINING_TAG, "Block not saved at height " + index
                    + ": duplicate index or hash, hash=" + hash);
            return null;
        }
        Log.d(MINING_TAG, "Block saved: " + hash + " at height " + index
                + ", chain height=" + storage.getBlockCount());
        recordBlockReceived(this);
        if (validatorSimHash != null && !validatorSimHash.trim().isEmpty()) {
            ReputationManager.addReputation(this, validatorSimHash.trim(), 1);
        }
        double minted = reward;
        KeyManager.incrementTotalBlocksSigned(this);
        int minedBlocks = KeyManager.getTotalBlocksSigned(this);
        long miningStart = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
                .getLong(KEY_MINING_START_TIME, 0L);
        long miningTimeMs = miningStart > 0L
                ? Math.max(0L, System.currentTimeMillis() - miningStart) : 0L;
        for (CosmeticManager.Item item : CosmeticManager.checkUnlocks(
                this, minedBlocks, miningTimeMs)) {
            NotificationHelper.showCosmeticUnlockNotification(
                    this, getString(item.unlockNameRes));
        }
        if (minted > 0.0) {
            TransactionHistory.addTransaction(
                    this, TransactionHistory.TYPE_MINING_REWARD, minted, hash);
            NotificationHelper.showMiningRewardNotification(this, minted);
        }
        TransferManager.onBlockConfirmed(this, json);
        if (storage.isSpvMode()) {
            KeyManager.applyBlockToLocalBalance(this, json, validator);
        } else {
            KeyManager.recalculateBalanceFromChain(this, storage, validator);
        }
        payReferralBonuses(minted, hash);
        try {
            long uptimeSec = (SystemClock.elapsedRealtime() / 1000L);
            Log.d(TAG, "Stability: block created, index = " + index + ", reward = " + minted + " TRG, uptime = " + uptimeSec);
        } catch (Exception ignored) {
            android.util.Log.e("SignerService", "Ignored exception in SignerService", ignored);
            NetworkFileLogger.log("SignerService", "Ignored exception: " + ignored.getMessage());
        }
        Log.d(TAG, "Награда за блок: " + Tokenomics.formatAmount(minted)
                + " TRG (подписано блоков: " + KeyManager.getTotalBlocksSigned(this)
                + ", всего выпущено: "
                + Tokenomics.formatAmount(Tokenomics.getCachedTotalSupply(this))
                + " TRG)");
        return json;
    }

    private void payReferralBonuses(double reward, String blockHash) {
        if (reward <= 0.0) {
            return;
        }
        String inviteeId = irohNode.getEndpointId();
        if (inviteeId == null || inviteeId.trim().isEmpty()) {
            inviteeId = irohNode.getSelfEndpointId();
        }
        if (inviteeId == null || inviteeId.trim().isEmpty()) {
            return;
        }
        try {
            List<ReferralManager.ReferralPayout> payouts =
                    ReferralManager.payReferrersForBlockReward(
                            this, inviteeId.trim(), reward, blockHash);
            if (!payouts.isEmpty()) {
                Log.i(MINING_TAG, "Referral payouts queued: " + payouts.size()
                        + " for block " + blockHash);
            }
        } catch (Throwable t) {
            Log.w(MINING_TAG, "Referral payout failed", t);
        }
    }

    private void stopMiningWithNotification(int messageRes) {
        getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_MINING_ACTIVE, false)
                .putLong(KEY_MINING_START_TIME, 0L)
                .remove(KEY_NEXT_BLOCK_AT)
                .apply();
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.notification_mining_title))
                .setContentText(getString(messageRes))
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setAutoCancel(true)
                .setOngoing(false)
                .build();
        startForeground(NOTIFICATION_ID, notification);
        stopForeground(STOP_FOREGROUND_DETACH);
        stopSelf();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, getString(R.string.notification_mining_title),
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(getString(R.string.notification_mining_channel_desc));
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    @Override
    public void onDestroy() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        if (networkScheduler != null) {
            networkScheduler.shutdownNow();
            networkScheduler = null;
        }
        getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
                .edit()
                .remove(KEY_NEXT_BLOCK_AT)
                .apply();
        unregisterNetworkCallback();
        irohNode.stopHeartbeat();
        irohNode.removeOnBlockListener(irohBlockListener);
        releaseLocks();
        stopForeground(STOP_FOREGROUND_REMOVE);
        Log.d(TAG, "Сервис остановлен");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
