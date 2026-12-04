package com.triger.poc;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.util.Base64;
import android.util.Log;

import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class ProfileManager {

    public static final String PROFILE_PREFIX = "__triger_profile__";
    public static final String PREFS_NAME = "triger_prefs";

    private static final String TAG = "ProfileManager";
    private static final String KEY_PROFILES = "peer_profiles";
    private static final String LEGACY_PREFS_NAME = "triger_iroh_discovery";
    private static final String LEGACY_KEY_USERNAMES = "peer_usernames";
    private static final String LEGACY_KEY_WALLETS = "peer_wallets";
    private static final int PROFILE_VERSION = 1;
    private static final int MAX_USERNAME_LENGTH = 32;
    private static final int MAX_PROFILE_AVATAR_BASE64 = 64 * 1024;
    private static final int MAX_PROFILE_AVATAR_BYTES = 48 * 1024;

    private static volatile Context appContext;
    private static volatile Map<String, PeerProfile> profiles;
    private static volatile String localEndpointId = "";
    private static volatile String localDeviceId = "";

    private ProfileManager() {
    }

    public static final class PeerProfile {
        public final String endpointId;
        public final String username;
        public final String walletAddress;
        public final String deviceId;
        public final boolean strongBox;
        public final String frame;
        public final String avatar;

        public PeerProfile(String endpointId, String username, String walletAddress,
                           String deviceId, boolean strongBox, String frame, String avatar) {
            this.endpointId = endpointId == null ? "" : endpointId.trim();
            this.username = username == null ? "" : username;
            this.walletAddress = walletAddress == null ? "" : walletAddress;
            this.deviceId = deviceId == null ? "" : deviceId.trim();
            this.strongBox = strongBox;
            this.frame = frame == null ? "" : frame;
            this.avatar = avatar == null ? "" : avatar;
        }
    }

    public static synchronized void init(Context context) {
        if (context != null) {
            appContext = context.getApplicationContext();
        }
        loadLocked();
    }

    public static synchronized void setLocalIdentity(String endpointId, String deviceId) {
        localEndpointId = endpointId == null ? "" : endpointId.trim();
        localDeviceId = deviceId == null ? "" : deviceId.trim();
    }

    public static void savePeerProfile(String peerId, String username,
                                       String walletAddress, String deviceId) {
        savePeerProfileInternal(peerId, username, walletAddress, deviceId,
                false, "", "", false);
    }

    public static void savePeerProfile(String peerId, String username,
                                       String walletAddress, String deviceId,
                                       boolean strongBox, String frame,
                                       String avatar) {
        savePeerProfileInternal(peerId, username, walletAddress, deviceId,
                strongBox, frame, avatar, true);
    }

    private static synchronized void savePeerProfileInternal(String peerId, String username,
                                                             String walletAddress, String deviceId,
                                                             boolean strongBox, String frame,
                                                             String avatar, boolean fullProfile) {
        String peer = peerId == null ? "" : peerId.trim();
        if (peer.isEmpty()) {
            return;
        }
        Map<String, PeerProfile> current = profilesLocked();
        PeerProfile previous = current.get(peer);
        String nextUsername = normalizeUsername(username);
        String nextWallet = normalizeWalletAddress(walletAddress);
        String nextDeviceId = deviceId == null ? "" : deviceId.trim();
        String nextFrame = normalizeFrameId(frame);
        String nextAvatar = normalizeAvatarBase64(avatar);
        boolean nextStrongBox = strongBox || previous != null && previous.strongBox;
        if (nextUsername.isEmpty() && previous != null) {
            nextUsername = previous.username;
        }
        if (nextWallet.isEmpty() && previous != null) {
            nextWallet = previous.walletAddress;
        }
        if (nextDeviceId.isEmpty() && previous != null) {
            nextDeviceId = previous.deviceId;
        }
        if (!fullProfile && previous != null) {
            if (nextFrame.isEmpty()) {
                nextFrame = previous.frame;
            }
            if (nextAvatar.isEmpty()) {
                nextAvatar = previous.avatar;
            }
        }
        if (previous != null
                && previous.username.equals(nextUsername)
                && previous.walletAddress.equals(nextWallet)
                && previous.deviceId.equals(nextDeviceId)
                && previous.strongBox == nextStrongBox
                && previous.frame.equals(nextFrame)
                && previous.avatar.equals(nextAvatar)) {
            return;
        }
        current.put(peer, new PeerProfile(peer, nextUsername, nextWallet,
                nextDeviceId, nextStrongBox, nextFrame, nextAvatar));
        persistLocked(current);
    }

    public static synchronized String getPeerUsername(String peerId) {
        String peer = peerId == null ? "" : peerId.trim();
        if (peer.isEmpty()) {
            return "";
        }
        PeerProfile profile = profilesLocked().get(peer);
        if (profile != null && !profile.username.isEmpty()) {
            return profile.username;
        }
        String fromAddressBook = AddressBook.getUsername(appContext, peer);
        if (!fromAddressBook.isEmpty()) {
            savePeerProfile(peer, fromAddressBook, "", "");
        }
        return fromAddressBook;
    }

    public static synchronized String getPeerWalletAddress(String peerId) {
        String peer = peerId == null ? "" : peerId.trim();
        if (peer.isEmpty()) {
            return "";
        }
        PeerProfile profile = profilesLocked().get(peer);
        return profile == null ? "" : profile.walletAddress;
    }

    public static synchronized String findEndpointByWalletAddress(String walletAddress) {
        String target = normalizeWalletAddress(walletAddress);
        if (target.isEmpty()) {
            return "";
        }
        for (Map.Entry<String, PeerProfile> entry : profilesLocked().entrySet()) {
            PeerProfile profile = entry.getValue();
            if (profile != null && target.equals(profile.walletAddress)) {
                return entry.getKey();
            }
        }
        return "";
    }

    public static String buildLocalProfilePayload(Context context) {
        return buildLocalProfilePayload(context, localEndpointId, localDeviceId);
    }

    public static String buildLocalProfilePayload(Context context,
                                                  String endpointId, String deviceId) {
        try {
            Context ctx = context != null ? context.getApplicationContext() : null;
            JSONObject obj = new JSONObject();
            obj.put("type", "HELLO");
            obj.put("v", PROFILE_VERSION);
            String endpoint = endpointId == null ? "" : endpointId.trim();
            if (!endpoint.isEmpty()) {
                obj.put("endpointId", endpoint);
            }
            String device = deviceId == null ? "" : deviceId.trim();
            if (!device.isEmpty()) {
                obj.put("deviceId", device);
            }
            boolean strongBox = false;
            try {
                strongBox = DeviceIdentity.isStrongBoxBacked(ctx);
            } catch (Throwable ignored) {
                android.util.Log.e("ProfileManager", "Ignored exception in ProfileManager", ignored);
            }
            obj.put("strongBox", strongBox);
            String username = localUsername(ctx);
            if (!username.isEmpty()) {
                obj.put("username", username);
            }
            try {
                String wallet = KeyManager.getOrCreateAddress(ctx);
                if (wallet != null && !wallet.isEmpty()) {
                    obj.put("walletAddress", wallet);
                }
            } catch (Throwable ignored) {
                android.util.Log.e("ProfileManager", "Ignored exception in ProfileManager", ignored);
            }
            try {
                String frame = CosmeticManager.getEquippedFrame(ctx);
                if (frame != null && !frame.isEmpty()) {
                    obj.put("frame", frame);
                }
            } catch (Throwable ignored) {
                android.util.Log.e("ProfileManager", "Ignored exception in ProfileManager", ignored);
            }
            try {
                obj.put("avatar", AvatarStore.encodeForProfile(ctx));
            } catch (Throwable t) {
                Log.w(TAG, "failed to encode profile avatar: " + t);
            }
            return PROFILE_PREFIX + obj;
        } catch (Throwable t) {
            Log.w(TAG, "failed to build profile payload: " + t);
            return null;
        }
    }

    public static PeerProfile parseIncomingProfile(String payload) {
        if (payload == null) {
            return null;
        }
        String raw = payload.trim();
        if (raw.startsWith(PROFILE_PREFIX)) {
            raw = raw.substring(PROFILE_PREFIX.length());
        }
        if (raw.isEmpty()) {
            return null;
        }
        try {
            JSONObject obj = new JSONObject(raw);
            String endpointId = obj.optString("endpointId", "").trim();
            String username = normalizeUsername(obj.optString("username", ""));
            String walletAddress = normalizeWalletAddress(obj.optString("walletAddress", ""));
            String deviceId = obj.optString("deviceId", "").trim();
            boolean strongBox = obj.optBoolean("strongBox", false);
            String frame = normalizeFrameId(obj.optString("frame", ""));
            String avatar = normalizeAvatarBase64(obj.optString("avatar", ""));
            return new PeerProfile(endpointId, username, walletAddress,
                    deviceId, strongBox, frame, avatar);
        } catch (Throwable t) {
            Log.w(TAG, "invalid profile payload: " + t);
            return null;
        }
    }

    private static String localUsername(Context context) {
        if (context == null) {
            return "";
        }
        try {
            String stored = context.getSharedPreferences(
                    SettingsActivity.PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(SettingsActivity.KEY_USERNAME, "");
            return normalizeUsername(stored);
        } catch (Throwable t) {
            Log.w(TAG, "failed to read local username: " + t);
            return "";
        }
    }

    private static Map<String, PeerProfile> profilesLocked() {
        if (profiles == null) {
            loadLocked();
        }
        return profiles;
    }

    private static void loadLocked() {
        Map<String, PeerProfile> loaded = new LinkedHashMap<>();
        if (appContext != null) {
            try {
                SharedPreferences prefs =
                        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                String raw = prefs.getString(KEY_PROFILES, "");
                if (raw != null && !raw.isEmpty()) {
                    JSONObject root = new JSONObject(raw);
                    Iterator<String> keys = root.keys();
                    while (keys.hasNext()) {
                        String peer = keys.next();
                        JSONObject item = root.optJSONObject(peer);
                        if (peer == null || peer.trim().isEmpty() || item == null) {
                            continue;
                        }
                        String id = peer.trim();
                        loaded.put(id, new PeerProfile(id,
                                normalizeUsername(item.optString("username", "")),
                                normalizeWalletAddress(item.optString("walletAddress", "")),
                                item.optString("deviceId", "").trim(),
                                item.optBoolean("strongBox", false),
                                normalizeFrameId(item.optString("frame", "")),
                                normalizeAvatarBase64(item.optString("avatar", ""))));
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "failed to load peer profiles: " + t);
            }
            mergeLegacy(loaded, LEGACY_KEY_USERNAMES, false);
            mergeLegacy(loaded, LEGACY_KEY_WALLETS, true);
        }
        profiles = loaded;
    }

    private static void mergeLegacy(Map<String, PeerProfile> loaded, String key, boolean wallet) {
        try {
            SharedPreferences legacy =
                    appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE);
            String raw = legacy.getString(key, "");
            if (raw == null || raw.isEmpty()) {
                return;
            }
            JSONObject values = new JSONObject(raw);
            Iterator<String> keys = values.keys();
            while (keys.hasNext()) {
                String peer = keys.next();
                if (peer == null || peer.trim().isEmpty()) {
                    continue;
                }
                String id = peer.trim();
                String value = wallet
                        ? normalizeWalletAddress(values.optString(peer, ""))
                        : normalizeUsername(values.optString(peer, ""));
                if (value.isEmpty()) {
                    continue;
                }
                PeerProfile previous = loaded.get(id);
                if (previous == null) {
                    loaded.put(id, new PeerProfile(id,
                            wallet ? "" : value,
                            wallet ? value : "",
                            "", false, "", ""));
                } else if (wallet && previous.walletAddress.isEmpty()) {
                    loaded.put(id, new PeerProfile(id, previous.username, value,
                            previous.deviceId, previous.strongBox,
                            previous.frame, previous.avatar));
                } else if (!wallet && previous.username.isEmpty()) {
                    loaded.put(id, new PeerProfile(id, value, previous.walletAddress,
                            previous.deviceId, previous.strongBox,
                            previous.frame, previous.avatar));
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "failed to migrate legacy peer profiles: " + t);
        }
    }

    private static void persistLocked(Map<String, PeerProfile> data) {
        if (appContext == null) {
            return;
        }
        try {
            JSONObject root = new JSONObject();
            for (Map.Entry<String, PeerProfile> entry : data.entrySet()) {
                PeerProfile profile = entry.getValue();
                if (profile == null) {
                    continue;
                }
                JSONObject item = new JSONObject();
                item.put("endpointId", profile.endpointId);
                item.put("username", profile.username);
                item.put("walletAddress", profile.walletAddress);
                item.put("deviceId", profile.deviceId);
                item.put("strongBox", profile.strongBox);
                item.put("frame", profile.frame);
                item.put("avatar", profile.avatar);
                root.put(entry.getKey(), item);
            }
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_PROFILES, root.toString())
                    .apply();
        } catch (Throwable t) {
            Log.w(TAG, "failed to persist peer profiles: " + t);
        }
    }

    private static String normalizeUsername(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim().replace('\n', ' ').replace('\r', ' ');
        if (value.length() > MAX_USERNAME_LENGTH) {
            value = value.substring(0, MAX_USERNAME_LENGTH).trim();
        }
        return value;
    }

    private static String normalizeWalletAddress(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        return value.matches("(?i)0x[0-9a-f]{40}")
                ? value.toLowerCase(Locale.US) : "";
    }

    private static String normalizeFrameId(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim().toLowerCase(Locale.US);
        return value.matches("[a-z0-9_]{1,32}") ? value : "";
    }

    private static String normalizeAvatarBase64(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        if (value.isEmpty() || value.length() > MAX_PROFILE_AVATAR_BASE64) {
            return "";
        }
        try {
            byte[] bytes = Base64.decode(value, Base64.NO_WRAP);
            if (bytes.length == 0 || bytes.length > MAX_PROFILE_AVATAR_BYTES) {
                return "";
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0
                    || bounds.outWidth > 512 || bounds.outHeight > 512) {
                return "";
            }
            return Base64.encodeToString(bytes, Base64.NO_WRAP);
        } catch (Throwable t) {
            return "";
        }
    }
}
