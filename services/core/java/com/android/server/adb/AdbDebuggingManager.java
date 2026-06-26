/*
 * Copyright (C) 2012 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.adb;

import static android.os.InputConstants.DEFAULT_DISPATCHING_TIMEOUT_MILLIS;

import static com.android.internal.util.dump.DumpUtils.writeStringIfNotNull;
import static com.android.server.adb.AdbMetricsLogger.logAdbConnectionChanged;
import static com.android.server.adb.AdbMetricsLogger.logAdbWifiPairingResult;
import static com.android.server.adb.AdbPairingThread.AdbWifiPairingMethod;
import static com.android.server.adb.AdbPairingThread.AdbWifiPairingPort;
import static com.android.server.adb.AdbPairingThread.AdbWifiPairingResult;
import static com.android.server.adb.Adbd.ADBD;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.debug.AdbManager;
import android.debug.AdbNotifications;
import android.debug.AdbProtoEnums;
import android.debug.AdbTransportType;
import android.debug.PairDevice;
import android.net.Uri;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.FileUtils;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemService;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.service.adb.AdbDebuggingManagerProto;
import android.service.adb.AdbWifiProto;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Slog;

import com.android.adbdauth.flags.Flags;
import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.messages.nano.SystemMessageProto.SystemMessage;
import com.android.internal.util.dump.DualDumpOutputStream;
import com.android.server.FgThread;
import com.android.server.adb.Adbd.AdbDebuggingThread;

import java.io.File;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.TimeoutException;

/**
 * Manages communication with the Android Debug Bridge (ADB) daemon to allow, deny, or clear public
 * keys that are authorized to connect to the ADB service itself. The storage of authorized public
 * keys is done through {@link AdbKeyStore}.
 */
public class AdbDebuggingManager {
    private static final String TAG = AdbDebuggingManager.class.getSimpleName();

    private static final String ADB_DIRECTORY = "misc/adb";
    // This file contains keys that will always be allowed to connect to the device via adb.
    private static final String ADB_KEYS_FILE = "adb_keys";
    // This file contains keys that will be allowed to connect without user interaction as long
    // as a subsequent connection occurs within the allowed duration.
    private static final String ADB_TEMP_KEYS_FILE = "adb_temp_keys.xml";
    private static final Ticker SYSTEM_TICKER = () -> System.currentTimeMillis();

    private final Context mContext;
    private final ContentResolver mContentResolver;
    @VisibleForTesting final AdbDebuggingHandler mHandler;
    private boolean mAdbUsbEnabled = false;
    // TODO(b/463227765) Consider removing field after flag cleanup.
    // The field tracks the toggle of the wireless debugging setting.
    private boolean mAdbWifiEnabled = false;
    private String mFingerprints;
    // A key can be used more than once (e.g. USB, wifi), so need to keep a refcount
    private final Map<String, Integer> mConnectedKeys = new HashMap<>();
    private final String mConfirmComponent;
    @Nullable private final File mUserKeyFile;
    @Nullable private final File mTempKeysFile;

    static final String WIFI_PERSISTENT_GUID = "persist.adb.wifi.guid";
    private static final int PAIRING_CODE_LENGTH = 6;

    /** The maximum time to wait for the adbd service to change state when toggling. */
    private static final long ADBD_STATE_CHANGE_TIMEOUT = DEFAULT_DISPATCHING_TIMEOUT_MILLIS;

    /**
     * Parameters for QR code pairing.
     *
     * @param serviceName The service name of the mdns client.
     * @param password The password given by the mdns client.
     */
    record QRPairingParams(String serviceName, String password) {}

    private AdbPairingThread mAdbPairingThread = null;

    /**
     * The set of public keys for devices currently connected over Wi-Fi ADB.
     *
     * <p>This collection is thread-safe for reads from any thread but MUST only be modified on the
     * {@link AdbDebuggingHandler} thread to avoid dead locks.
     *
     * <p>{@link CopyOnWriteArraySet} is used because reads (for updating the UI) are expected to be
     * much more frequent than writes (device connections and disconnections), making lock-free
     * reads highly efficient.
     */
    private final Set<String> mWifiConnectedKeys = new CopyOnWriteArraySet<>();

    // The current info of the adbwifi connection.
    private final AdbConnectionInfo mAdbConnectionInfo = new AdbConnectionInfo();

    // Polls for a tls port property when adb wifi is enabled
    private AdbConnectionPortPoller mConnectionPortPoller;

    /**
     * Contains the network information for the ADB over Wi-Fi connection.
     *
     * @param port The port used for the ADB over Wi-Fi TLS connection.
     * @param hostname The hostname used for the ADB over Wi-Fi TLS connection.
     */
    private record AdbWirelessInfo(int port, @NonNull Optional<String> hostname) {}

    /**
     * The network information for the ADB over Wi-Fi connection.
     *
     * <p>This field is marked as volatile to ensure that writes from the {@link
     * AdbDebuggingHandler} thread are immediately visible to other threads that may call {@link
     * #getAdbWirelessPort()} or {@link #getAdbWirelessHostName()}.
     */
    private volatile AdbWirelessInfo mAdbWirelessInfo = new AdbWirelessInfo(0, Optional.empty());

    private final Ticker mTicker;

    public AdbDebuggingManager(Context context) {
        this(
                context,
                /* confirmComponent= */ null,
                getAdbFile(ADB_KEYS_FILE),
                getAdbFile(ADB_TEMP_KEYS_FILE),
                /* adbDebuggingThread= */ null,
                SYSTEM_TICKER);
    }

    /**
     * Constructor that accepts the component to be invoked to confirm if the user wants to allow an
     * adb connection from the key.
     */
    @VisibleForTesting
    AdbDebuggingManager(
            Context context,
            String confirmComponent,
            File testUserKeyFile,
            File tempKeysFile,
            AdbDebuggingThread adbDebuggingThread,
            Ticker ticker) {
        mContext = context;
        mContentResolver = mContext.getContentResolver();
        mConfirmComponent = confirmComponent;
        mUserKeyFile = testUserKeyFile;
        mTempKeysFile = tempKeysFile;
        mTicker = ticker;
        mHandler = new AdbDebuggingHandler(FgThread.get().getLooper(), adbDebuggingThread);
    }

    void onDeviceNameChanged() {
        Message msg = mHandler.obtainMessage(AdbDebuggingHandler.MSG_DEVICE_NAME_CHANGED);
        mHandler.sendMessage(msg);
    }

    static void sendBroadcastWithDebugPermission(
            @NonNull Context context, @NonNull Intent intent, @NonNull UserHandle userHandle) {
        context.sendBroadcastAsUser(
                intent, userHandle, android.Manifest.permission.MANAGE_DEBUGGING);
    }

    private void startTLSPortPoller() {
        if (wifiLifeCycleOverAdbdauthSupported()) {
            Slog.d(TAG, "Expecting tls port from adbdauth");
            return;
        }

        Slog.d(TAG, "Expecting tls port from ADB Wifi connection poller");
        mConnectionPortPoller =
                new AdbConnectionPortPoller(
                        port -> {
                            Slog.d(TAG, "Received tls port from poller =" + port);
                            Message msg =
                                    mHandler.obtainMessage(
                                            port > 0
                                                    ? AdbDebuggingHandler.MSG_SERVER_CONNECTED
                                                    : AdbDebuggingHandler.MSG_SERVER_DISCONNECTED);
                            msg.obj = port;
                            mHandler.sendMessage(msg);
                        });
        mConnectionPortPoller.start();
    }

    private void stopTLSPortPoller() {
        if (mConnectionPortPoller == null) {
            return;
        }

        mConnectionPortPoller.cancelAndWait();
        mConnectionPortPoller = null;
    }



    // We need to know if ADBd will have access to the version of adbdauth which allows
    // to send ADB Wifi TSL port and ADBWifi lifecycle management over methods.
    static boolean wifiLifeCycleOverAdbdauthSupported() {
        return Flags.useTlsLifecycle()
                && (Build.VERSION.SDK_INT >= 37
                        || (Build.VERSION.SDK_INT == 36 && isAtLeastPreReleaseCodename("Baklava")));
    }

    // This should only be used with NDK APIs because the NDK lacks flagging support.
    private static boolean isAtLeastPreReleaseCodename(@NonNull String codename) {
        // Special case "REL", which means the build is not a pre-release build.
        if ("REL".equals(Build.VERSION.CODENAME)) {
            return false;
        }

        // Otherwise lexically compare them. Return true if the build codename is equal to or
        // greater than the requested codename.
        return Build.VERSION.CODENAME.compareTo(codename) >= 0;
    }

    class AdbDebuggingHandler extends Handler {
        private NotificationManager mNotificationManager;
        private boolean mAdbNotificationShown;

        private final AdbNetworkMonitor mAdbNetworkMonitor;

        private static final String ADB_NOTIFICATION_CHANNEL_ID_TV = "usbdevicemanager.adb.tv";

        private final AdbdIServicesManager mAdbdServicesManager;

        private boolean isTv() {
            return mContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK);
        }

        private void setupNotifications() {
            if (mNotificationManager != null) {
                return;
            }
            mNotificationManager =
                    (NotificationManager) mContext.getSystemService(Context.NOTIFICATION_SERVICE);
            if (mNotificationManager == null) {
                Slog.e(TAG, "Unable to setup notifications for wireless debugging");
                return;
            }

            // Ensure that the notification channels are set up
            if (isTv()) {
                // TV-specific notification channel
                mNotificationManager.createNotificationChannel(
                        new NotificationChannel(
                                ADB_NOTIFICATION_CHANNEL_ID_TV,
                                mContext.getString(
                                        com.android.internal.R.string
                                                .adb_debugging_notification_channel_tv),
                                NotificationManager.IMPORTANCE_HIGH));
            }
        }

        // The default time to schedule the job to keep the keystore updated with a currently
        // connected key as well as to removed expired keys.
        static final long UPDATE_KEYSTORE_JOB_INTERVAL = 86400000;
        // The minimum interval at which the job should run to update the keystore. This is intended
        // to prevent the job from running too often if the allowed connection time for adb grants
        // is set to an extremely small value.
        static final long UPDATE_KEYSTORE_MIN_JOB_INTERVAL = 60000;

        static final int MESSAGE_ADB_ENABLED = 1;
        static final int MESSAGE_ADB_DISABLED = 2;
        static final int MESSAGE_ADB_ALLOW = 3;
        static final int MESSAGE_ADB_DENY = 4;
        static final int MESSAGE_ADB_CONFIRM = 5;
        static final int MESSAGE_ADB_CLEAR = 6;
        static final int MESSAGE_ADB_DISCONNECT = 7;
        static final int MESSAGE_ADB_PERSIST_KEYSTORE = 8;
        static final int MESSAGE_ADB_UPDATE_KEYSTORE = 9;
        static final int MESSAGE_ADB_CONNECTED_KEY = 10;

        // === Messages from the UI ==============
        // UI asks adbd to enable adbdwifi
        static final int MSG_ADBDWIFI_ENABLE = 11;
        // UI asks adbd to disable adbdwifi
        static final int MSG_ADBDWIFI_DISABLE = 12;
        // Cancel pairing
        static final int MSG_PAIRING_CANCEL = 14;
        // Enable pairing by pairing code
        static final int MSG_PAIR_PAIRING_CODE = 15;
        // Enable pairing by QR code
        static final int MSG_PAIR_QR_CODE = 16;
        // UI asks to unpair (forget) a device.
        static final int MSG_REQ_UNPAIR = 17;
        // User allows debugging on the current network
        static final int MSG_ADBWIFI_ALLOW = 18;
        // User denies debugging on the current network
        static final int MSG_ADBWIFI_DENY = 19;

        // === Messages from the PairingThread ===========
        // Result of the pairing
        static final int MSG_RESPONSE_PAIRING_RESULT = 20;
        // The port opened for pairing
        static final int MSG_RESPONSE_PAIRING_PORT = 21;

        // === Messages from adbd ================
        // Notifies us a wifi device connected.
        static final int MSG_WIFI_DEVICE_CONNECTED = 22;
        // Notifies us a wifi device disconnected.
        static final int MSG_WIFI_DEVICE_DISCONNECTED = 23;
        // Notifies us the TLS server is connected and listening
        static final int MSG_SERVER_CONNECTED = 24;
        // Notifies us the TLS server is disconnected
        static final int MSG_SERVER_DISCONNECTED = 25;
        // Notification when adbd socket successfully connects.
        static final int MSG_ADBD_SOCKET_CONNECTED = 26;
        // Notification when adbd socket is disconnected.
        static final int MSG_ADBD_SOCKET_DISCONNECTED = 27;

        private static final int MESSAGE_KEY_FILES_UPDATED = 28;

        static final int MSG_REGISTER_SERVICE = 29;
        static final int MSG_UNREGISTER_SERVICE = 30;

        // Event sent when the framework device name was been changed by the user.
        static final int MSG_DEVICE_NAME_CHANGED = 31;

        // Event sent when AdbWifiNetworkMonitor attempts to start adb wifi.
        static final int MSG_START_TLS_SERVICE = 32;

        // Event sent when AdbWifiNetworkMonitor attempts to stop adb wifi.
        static final int MSG_STOP_TLS_SERVICE = 33;

        // Event sent when the mDNS hostname is known.
        static final int MSG_ON_LOCALHOSTNAME_KNOWN = 34;

        // === Messages we can send to adbd ===========
        static final String MSG_DISCONNECT_DEVICE = "DD";
        static final String MSG_START_ADB_WIFI = "W1";
        static final String MSG_STOP_ADB_WIFI = "W0";

        @NonNull @VisibleForTesting
        final AdbKeyStore mAdbKeyStore =
                new AdbKeyStore(mContext, mTempKeysFile, mUserKeyFile, mTicker);

        private final AdbDebuggingThread mThread;

        private ContentObserver mAuthTimeObserver =
                new ContentObserver(this) {
                    @Override
                    public void onChange(boolean selfChange, Uri uri) {
                        Slog.d(
                                TAG,
                                "Received notification that uri "
                                        + uri
                                        + " was modified; rescheduling keystore job");
                        scheduleJobToUpdateAdbKeyStore();
                    }
                };

        /** Constructor that accepts the AdbDebuggingThread to which responses should be sent. */
        @VisibleForTesting
        AdbDebuggingHandler(Looper looper, AdbDebuggingThread thread) {
            super(looper);
            if (thread == null) {
                thread = new AdbDebuggingThread();
                thread.setHandler(this);
            }
            mThread = thread;
            if (com.android.server.adb.Flags.allowAdbWifiReconnect()) {
                mAdbNetworkMonitor = new AdbWifiNetworkMonitor(mContext, this);
            } else {
                mAdbNetworkMonitor = new AdbBroadcastReceiver(mContext, mAdbConnectionInfo);
            }

            // On system without wifi, we can't register anything or take the multicast wakelock
            // TODO(b/373819573): Consider how to handle Ethernet for wireless debugging,
            // as AdbdServicesManager currently depends on Wi-Fi features.
            if (mContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI)) {
                mAdbdServicesManager = new AdbdServicesManager(mContext, "comm", this);
            } else {
                mAdbdServicesManager = new AdbdServicesManagerNoop();
            }
        }

        // Show when at least one device is connected.
        public void showAdbConnectedNotification(boolean show) {
            final int id = SystemMessage.NOTE_ADB_WIFI_ACTIVE;
            if (show == mAdbNotificationShown) {
                return;
            }
            setupNotifications();
            if (!mAdbNotificationShown) {
                Notification notification =
                        AdbNotifications.createNotification(mContext, AdbTransportType.WIFI);
                mAdbNotificationShown = true;
                mNotificationManager.notifyAsUser(null, id, notification, UserHandle.ALL);
            } else {
                mAdbNotificationShown = false;
                mNotificationManager.cancelAsUser(null, id, UserHandle.ALL);
            }
        }

        private void startAdbdWifi() {
            if (wifiLifeCycleOverAdbdauthSupported()) {
                mThread.sendResponse(MSG_START_ADB_WIFI);
            } else {
                AdbService.enableADBdWifi();
            }
        }

        private void stopAdbdWifi() {
            if (wifiLifeCycleOverAdbdauthSupported()) {
                mThread.sendResponse(MSG_STOP_ADB_WIFI);
            } else {
                AdbService.disableADBdWifi();
            }
        }

        // Cancels the pairing in progress, if any, and starts a new pairing session.
        private void startPairingThread(
                String pairingCode, String serviceName, AdbWifiPairingMethod adbWifiPairingMethod) {
            if (mAdbPairingThread != null) {
                mAdbPairingThread.cancelPairing();
            }
            mAdbPairingThread =
                    new AdbPairingThread(
                            pairingCode, serviceName, mContext, adbWifiPairingMethod, this);
            mAdbPairingThread.start();
        }

        // AdbService/AdbDebuggingManager are always created but we only start the connection
        // with adbd thread when it is actually needed.
        private void ensureAdbDebuggingThreadAlive() {
            if (!mThread.isAlive()) {
                mThread.start();

                registerForAuthTimeChanges();
                mAdbKeyStore.updateKeyStore();
                scheduleJobToUpdateAdbKeyStore();
            }
        }

        public void handleMessage(Message msg) {

            switch (msg.what) {
                case MESSAGE_ADB_ENABLED -> {
                    if (mAdbUsbEnabled) {
                        break;
                    }
                    ensureAdbDebuggingThreadAlive();
                    mAdbUsbEnabled = true;
                }
                case MESSAGE_ADB_DISABLED -> {
                    if (!mAdbUsbEnabled) {
                        break;
                    }
                    mAdbUsbEnabled = false;
                }
                case MESSAGE_ADB_ALLOW -> {
                    String key = (String) msg.obj;
                    String fingerprints = getFingerprints(key);
                    if (!fingerprints.equals(mFingerprints)) {
                        Slog.e(
                                TAG,
                                "Fingerprints do not match. Got "
                                        + fingerprints
                                        + ", expected "
                                        + mFingerprints);
                        break;
                    }

                    boolean alwaysAllow = msg.arg1 == 1;
                    mThread.sendResponse("OK");
                    if (alwaysAllow) {
                        if (!mConnectedKeys.containsKey(key)) {
                            mConnectedKeys.put(key, 1);
                        }
                        mAdbKeyStore.setLastConnectionTime(key, mTicker.currentTimeMillis());
                        sendPersistKeyStoreMessage();
                        scheduleJobToUpdateAdbKeyStore();
                    }
                    logAdbConnectionChanged(
                            alwaysAllow
                                    ? AdbProtoEnums.USER_ALWAYS_ALLOWED
                                    : AdbProtoEnums.USER_ALLOWED);
                }
                case MESSAGE_ADB_DENY -> {
                    Slog.w(TAG, "Denying adb confirmation");
                    mThread.sendResponse("NO");
                    logAdbConnectionChanged(AdbProtoEnums.USER_DENIED);
                }
                case MESSAGE_ADB_CONFIRM -> {
                    String key = (String) msg.obj;
                    String fingerprints = getFingerprints(key);
                    if ("".equals(fingerprints)) {
                        mThread.sendResponse("NO");
                        logAdbConnectionChanged(AdbProtoEnums.DENIED_INVALID_KEY);
                        break;
                    }
                    logAdbConnectionChanged(AdbProtoEnums.AWAITING_USER_APPROVAL);
                    mFingerprints = fingerprints;
                    startConfirmationForKey(key, mFingerprints);
                }
                case MESSAGE_ADB_CLEAR -> {
                    Slog.d(TAG, "Received a request to clear the adb authorizations");
                    mConnectedKeys.clear();
                    mWifiConnectedKeys.clear();
                    mAdbKeyStore.deleteKeyStore();
                    cancelJobToUpdateAdbKeyStore();
                    // Disconnect all active sessions unless the user opted out through Settings.
                    if (Settings.Global.getInt(
                                    mContentResolver,
                                    Settings.Global.ADB_DISCONNECT_SESSIONS_ON_REVOKE,
                                    1)
                            == 1) {
                        // If adb is currently enabled, then toggle it off and back on to disconnect
                        // any existing sessions.
                        if (mAdbUsbEnabled || mAdbWifiEnabled) {
                            try {
                                SystemService.stop(ADBD);
                                SystemService.waitForState(
                                        ADBD,
                                        SystemService.State.STOPPED,
                                        ADBD_STATE_CHANGE_TIMEOUT);
                                SystemService.start(ADBD);
                                SystemService.waitForState(
                                        ADBD,
                                        SystemService.State.RUNNING,
                                        ADBD_STATE_CHANGE_TIMEOUT);
                            } catch (TimeoutException e) {
                                Slog.e(TAG, "Timeout occurred waiting for adbd to cycle: ", e);
                                // TODO(b/281758086): Display a dialog to the user to warn them
                                // of this state and direct them to manually toggle adb.
                                // If adbd fails to toggle within the timeout window, set adb to
                                // disabled to alert the user that further action is required if
                                // they want to continue using adb after revoking the grants.
                                Settings.Global.putInt(
                                        mContentResolver, Settings.Global.ADB_ENABLED, 0);
                                Settings.Global.putInt(
                                        mContentResolver, Settings.Global.ADB_WIFI_ENABLED, 0);
                            }
                        }
                    }
                }
                case MESSAGE_ADB_DISCONNECT -> {
                    String key = (String) msg.obj;
                    if (key != null && key.length() > 0) {
                        if (mConnectedKeys.containsKey(key)) {
                            int refcount = mConnectedKeys.get(key) - 1;
                            if (refcount == 0) {
                                mAdbKeyStore.setLastConnectionTime(
                                        key, mTicker.currentTimeMillis());
                                sendPersistKeyStoreMessage();
                                scheduleJobToUpdateAdbKeyStore();
                                mConnectedKeys.remove(key);
                            } else {
                                mConnectedKeys.put(key, refcount);
                            }
                        }
                    } else {
                        Slog.w(TAG, "Received a disconnected key message with an empty key");
                    }
                    logAdbConnectionChanged(AdbProtoEnums.DISCONNECTED);
                }
                case MESSAGE_ADB_PERSIST_KEYSTORE -> {
                    if (mAdbKeyStore != null) {
                        mAdbKeyStore.persistKeyStore();
                    }
                }
                case MESSAGE_ADB_UPDATE_KEYSTORE -> {
                    if (!mConnectedKeys.isEmpty()) {
                        for (Map.Entry<String, Integer> entry : mConnectedKeys.entrySet()) {
                            mAdbKeyStore.setLastConnectionTime(
                                    entry.getKey(), mTicker.currentTimeMillis());
                        }
                        sendPersistKeyStoreMessage();
                        scheduleJobToUpdateAdbKeyStore();
                    } else if (!mAdbKeyStore.isEmpty()) {
                        mAdbKeyStore.updateKeyStore();
                        scheduleJobToUpdateAdbKeyStore();
                    }
                }
                case MESSAGE_ADB_CONNECTED_KEY -> {
                    String key = (String) msg.obj;
                    if (key == null || key.length() == 0) {
                        Slog.w(TAG, "Received a connected key message with an empty key");
                    } else {
                        if (!mConnectedKeys.containsKey(key)) {
                            mConnectedKeys.put(key, 1);
                        } else {
                            mConnectedKeys.put(key, mConnectedKeys.get(key) + 1);
                        }
                        mAdbKeyStore.setLastConnectionTime(key, mTicker.currentTimeMillis());
                        sendPersistKeyStoreMessage();
                        scheduleJobToUpdateAdbKeyStore();
                        logAdbConnectionChanged(AdbProtoEnums.AUTOMATICALLY_ALLOWED);
                    }
                }
                case MSG_ADBDWIFI_ENABLE -> {
                    if (mAdbWifiEnabled) {
                        break;
                    }

                    boolean allowReconnect = com.android.server.adb.Flags.allowAdbWifiReconnect();
                    // If reconnect flag is enabled, we enable the setting and register the
                    // AdbNetworkMonitor immediately.
                    // This allows the AdbNetworkMonitor to handle network changes even if
                    // we aren't currently connected to a trusted network.
                    if (allowReconnect) {
                        mAdbWifiEnabled = true;
                        mAdbNetworkMonitor.register();
                    }

                    AdbConnectionInfo currentInfo = getCurrentWifiApInfo();
                    if (currentInfo == null) {
                        if (!allowReconnect) {
                            Settings.Global.putInt(
                                    mContentResolver, Settings.Global.ADB_WIFI_ENABLED, 0);
                        }
                        break;
                    }

                    if (!verifyWifiNetwork(currentInfo.getBSSID(), currentInfo.getSSID())) {
                        // This means that the network is not in the list of trusted networks.
                        // We'll give user a prompt on whether to allow wireless debugging on
                        // the current wifi network.
                        if (!allowReconnect) {
                            Settings.Global.putInt(
                                    mContentResolver, Settings.Global.ADB_WIFI_ENABLED, 0);
                        }
                        break;
                    }

                    mAdbConnectionInfo.copy(currentInfo);
                    mAdbNetworkMonitor.register();
                    ensureAdbDebuggingThreadAlive();
                    startTLSPortPoller();
                    startAdbdWifi();
                    mAdbWifiEnabled = true;
                    logAdbConnectionChanged(AdbProtoEnums.ADB_WIFI_ENABLED);
                    Slog.i(TAG, "adb start wireless adb");
                }
                case MSG_ADBDWIFI_DISABLE -> {
                    if (!mAdbWifiEnabled) {
                        break;
                    }
                    mAdbWifiEnabled = false;
                    mAdbWirelessInfo = new AdbWirelessInfo(0, Optional.empty());
                    mAdbConnectionInfo.clear();
                    mAdbNetworkMonitor.unregister();
                    stopAdbdWifi();
                    onAdbdWifiServerDisconnected(-1);
                    logAdbConnectionChanged(AdbProtoEnums.ADB_WIFI_DISABLED);
                }
                case MSG_START_TLS_SERVICE -> {
                    if (!mAdbWifiEnabled) {
                        break;
                    }

                    AdbConnectionInfo currentInfo = getCurrentWifiApInfo();
                    if (currentInfo == null) {
                        break;
                    }

                    if (!verifyWifiNetwork(currentInfo.getBSSID(), currentInfo.getSSID())) {
                        break;
                    }

                    mAdbConnectionInfo.copy(currentInfo);
                    ensureAdbDebuggingThreadAlive();
                    startTLSPortPoller();
                    startAdbdWifi();
                    logAdbConnectionChanged(AdbProtoEnums.ADB_WIFI_AUTO_ENABLED);
                }
                case MSG_STOP_TLS_SERVICE -> {
                    if (!mAdbWifiEnabled) {
                        break;
                    }

                    mAdbWirelessInfo = new AdbWirelessInfo(0, Optional.empty());
                    mAdbConnectionInfo.clear();
                    stopAdbdWifi();
                    onAdbdWifiServerDisconnected(-1);
                    logAdbConnectionChanged(AdbProtoEnums.ADB_WIFI_AUTO_DISABLED);
                }
                case MSG_ADBWIFI_ALLOW -> {
                    if (!com.android.server.adb.Flags.allowAdbWifiReconnect()) {
                        if (mAdbWifiEnabled) {
                            break;
                        }
                    }
                    Bundle bundle = (Bundle) msg.obj;
                    String bssid = bundle.getString("bssid");
                    String ssid = bundle.getString("ssid");
                    boolean alwaysAllow = msg.arg1 == 1;
                    if (alwaysAllow) {
                        mAdbKeyStore.addTrustedNetwork(bssid, ssid);
                    }
                    logAdbConnectionChanged(
                            alwaysAllow
                                    ? AdbProtoEnums.ADB_WIFI_ALWAYS_ALLOW_NETWORK
                                    : AdbProtoEnums.ADB_WIFI_ALLOW_NETWORK);

                    // Let's check again to make sure we didn't switch networks while verifying
                    // the wifi network trust status.
                    AdbConnectionInfo newInfo = getCurrentWifiApInfo();
                    if (newInfo == null || !ssid.equals(newInfo.getSSID())) {
                        break;
                    }

                    mAdbConnectionInfo.copy(newInfo);
                    if (!com.android.server.adb.Flags.allowAdbWifiReconnect()) {
                        Settings.Global.putInt(
                                mContentResolver, Settings.Global.ADB_WIFI_ENABLED, 1);
                    }
                    mAdbNetworkMonitor.register();
                    ensureAdbDebuggingThreadAlive();
                    startTLSPortPoller();
                    startAdbdWifi();
                    mAdbWifiEnabled = true;
                    logAdbConnectionChanged(AdbProtoEnums.ADB_WIFI_ENABLED);
                    Slog.i(TAG, "adb start wireless adb");
                }
                case MSG_ADBWIFI_DENY -> {
                    if (!com.android.server.adb.Flags.allowAdbWifiReconnect()) {
                        Settings.Global.putInt(
                                mContentResolver, Settings.Global.ADB_WIFI_ENABLED, 0);
                    }
                    sendServerConnectionState(false, -1);
                    logAdbConnectionChanged(AdbProtoEnums.ADB_WIFI_DENY_NETWORK);
                }
                case MSG_REQ_UNPAIR -> {
                    String fingerprint = (String) msg.obj;
                    // Tell adbd to disconnect the device if connected.
                    String publicKey = mAdbKeyStore.findKeyFromFingerprint(fingerprint);
                    if (publicKey == null || publicKey.isEmpty()) {
                        Slog.e(TAG, "Not a known fingerprint [" + fingerprint + "]");
                        break;
                    }
                    String cmdStr = MSG_DISCONNECT_DEVICE + publicKey;
                    mThread.sendResponse(cmdStr);
                    mAdbKeyStore.removeKey(publicKey);
                    // Send the updated paired devices list to the UI.
                    sendPairedDevicesToUI(getPairedDevicesForKeys(mAdbKeyStore.getKeys()));
                    logAdbConnectionChanged(AdbProtoEnums.ADB_WIFI_UNPAIR_DEVICE);
                }
                case MSG_RESPONSE_PAIRING_RESULT -> {
                    AdbWifiPairingResult adbWifiPairingResult = (AdbWifiPairingResult) msg.obj;
                    if (AdbPairingThread.isCurrentSession(adbWifiPairingResult)) {
                        onPairingResult(adbWifiPairingResult);
                        // Send the updated paired devices list to the UI.
                        sendPairedDevicesToUI(getPairedDevicesForKeys(mAdbKeyStore.getKeys()));
                        // AdbPairingThread is finished after receiving MSG_RESPONSE_PAIRING_RESULT.
                        mAdbPairingThread = null;
                    }
                }
                case MSG_RESPONSE_PAIRING_PORT -> {
                    AdbWifiPairingPort adbWifiPairingPort = (AdbWifiPairingPort) msg.obj;
                    if (AdbPairingThread.isCurrentSession(adbWifiPairingPort)) {
                        sendPairingPortToUI(adbWifiPairingPort);
                    }
                }
                case MSG_PAIR_PAIRING_CODE -> {
                    String pairingCode = createPairingCode(PAIRING_CODE_LENGTH);
                    updateUIPairCode(pairingCode);
                    startPairingThread(pairingCode, null, AdbWifiPairingMethod.PAIRING_CODE);
                    logAdbConnectionChanged(AdbProtoEnums.ADB_WIFI_PAIRING_CODE_STARTED);
                }
                case MSG_PAIR_QR_CODE -> {
                    QRPairingParams params = (QRPairingParams) msg.obj;
                    startPairingThread(
                            params.password(), params.serviceName(), AdbWifiPairingMethod.QR_CODE);
                    logAdbConnectionChanged(AdbProtoEnums.ADB_WIFI_QR_PAIRING_STARTED);
                }
                case MSG_PAIRING_CANCEL -> {
                    if (mAdbPairingThread != null) {
                        mAdbPairingThread.cancelPairing();
                        mAdbPairingThread = null;
                        logAdbConnectionChanged(AdbProtoEnums.ADB_WIFI_PAIRING_CANCELLED);
                    }
                }
                case MSG_WIFI_DEVICE_CONNECTED -> {
                    String key = (String) msg.obj;
                    if (mWifiConnectedKeys.add(key)) {
                        sendPairedDevicesToUI(getPairedDevicesForKeys(mAdbKeyStore.getKeys()));
                        showAdbConnectedNotification(true);
                    }
                    logAdbConnectionChanged(AdbProtoEnums.ADB_WIFI_DEVICE_CONNECTED);
                }
                case MSG_WIFI_DEVICE_DISCONNECTED -> {
                    String key = (String) msg.obj;
                    if (mWifiConnectedKeys.remove(key)) {
                        sendPairedDevicesToUI(getPairedDevicesForKeys(mAdbKeyStore.getKeys()));
                        if (mWifiConnectedKeys.isEmpty()) {
                            showAdbConnectedNotification(false);
                        }
                    }
                    logAdbConnectionChanged(AdbProtoEnums.ADB_WIFI_DEVICE_DISCONNECTED);
                }
                case MSG_SERVER_CONNECTED -> {
                    int port = (int) msg.obj;
                    onAdbdWifiServerConnected(port);
                    mAdbWirelessInfo = new AdbWirelessInfo(port, mAdbWirelessInfo.hostname());
                }
                case MSG_SERVER_DISCONNECTED -> {
                    if (!mAdbWifiEnabled) {
                        break;
                    }
                    int port = (int) msg.obj;
                    onAdbdWifiServerDisconnected(port);
                    stopTLSPortPoller();
                }
                case MSG_ADBD_SOCKET_CONNECTED -> {
                    Slog.d(TAG, "adbd socket connected");
                    if (mAdbWifiEnabled) {
                        if (com.android.server.adb.Flags.allowAdbWifiReconnect()) {
                            Slog.d(TAG, "Starting TLS service after adbd socket connected");
                            mHandler.sendEmptyMessage(AdbDebuggingHandler.MSG_START_TLS_SERVICE);
                        } else {
                            startTLSPortPoller();
                            if (wifiLifeCycleOverAdbdauthSupported()) {
                                mThread.sendResponse(MSG_START_ADB_WIFI);
                            }
                        }
                    }
                }
                case MSG_ADBD_SOCKET_DISCONNECTED -> {
                    Slog.d(TAG, "adbd socket disconnected");
                    stopTLSPortPoller();
                    if (com.android.server.adb.Flags.allowAdbWifiReconnect()) {
                        mAdbdServicesManager.unregisterAll();
                        if (mAdbWifiEnabled) {
                            Slog.d(TAG, "Stopping TLS service after adbd socket disconnected");
                            mHandler.sendEmptyMessage(AdbDebuggingHandler.MSG_STOP_TLS_SERVICE);
                        }
                    } else if (mAdbWifiEnabled) {
                        onAdbdWifiServerDisconnected(-1);
                        mAdbdServicesManager.unregisterAll();
                    }
                }
                case MESSAGE_KEY_FILES_UPDATED -> {
                    mAdbKeyStore.reloadKeyMap();
                }
                case MSG_REGISTER_SERVICE -> {
                    Bundle bundle = (Bundle) msg.obj;
                    String instanceName = bundle.getString("instanceName");
                    String serviceType = bundle.getString("serviceType");
                    int port = bundle.getInt("port");
                    mAdbdServicesManager.registerService(instanceName, serviceType, port);
                }
                case MSG_UNREGISTER_SERVICE -> {
                    Bundle bundle = (Bundle) msg.obj;
                    String instanceName = bundle.getString("instanceName");
                    String serviceType = bundle.getString("serviceType");
                    mAdbdServicesManager.unregisterService(instanceName, serviceType);
                }
                case MSG_DEVICE_NAME_CHANGED -> {
                    if (!mAdbWifiEnabled) {
                        return;
                    }
                    mAdbdServicesManager.onAttributeChanged();
                }
                case MSG_ON_LOCALHOSTNAME_KNOWN -> {
                    String hostname = (String) msg.obj;
                    mAdbWirelessInfo =
                            new AdbWirelessInfo(mAdbWirelessInfo.port(), Optional.of(hostname));
                    Intent intent = new Intent(AdbManager.WIRELESS_DEBUG_STATE_CHANGED_ACTION);
                    intent.putExtra(
                            AdbManager.WIRELESS_STATUS_EXTRA, AdbManager.WIRELESS_STATUS_CONNECTED);
                    AdbDebuggingManager.sendBroadcastWithDebugPermission(
                            mContext, intent, UserHandle.ALL);
                }
            }
        }

        void registerForAuthTimeChanges() {
            Uri uri = Settings.Global.getUriFor(Settings.Global.ADB_ALLOWED_CONNECTION_TIME);
            mContext.getContentResolver().registerContentObserver(uri, false, mAuthTimeObserver);
        }

        /**
         * Schedules a job to update the connection time of the currently connected key and filter
         * out any keys that are beyond their expiration time.
         *
         * @return the time in ms when the next job will run or -1 if the job should not be
         *     scheduled to run.
         */
        @VisibleForTesting
        long scheduleJobToUpdateAdbKeyStore() {
            cancelJobToUpdateAdbKeyStore();
            long keyExpiration = mAdbKeyStore.getNextExpirationTime();
            // if the keyExpiration time is -1 then either the keys are set to never expire or
            // there are no keys in the keystore, just return for now as a new job will be
            // scheduled on the next connection or when the auth time changes.
            if (keyExpiration == -1) {
                return -1;
            }
            long delay;
            // if the keyExpiration is 0 this indicates a key has already expired; schedule the job
            // to run now to ensure the key is removed immediately from adb_keys.
            if (keyExpiration == 0) {
                delay = 0;
            } else {
                // else the next job should be run either daily or when the next key is set to
                // expire with a min job interval to ensure this job does not run too often if a
                // small value is set for the key expiration.
                delay =
                        Math.max(
                                Math.min(UPDATE_KEYSTORE_JOB_INTERVAL, keyExpiration),
                                UPDATE_KEYSTORE_MIN_JOB_INTERVAL);
            }
            Message message = obtainMessage(MESSAGE_ADB_UPDATE_KEYSTORE);
            sendMessageDelayed(message, delay);
            return delay;
        }

        /**
         * Cancels the scheduled job to update the connection time of the currently connected key
         * and to remove any expired keys.
         */
        private void cancelJobToUpdateAdbKeyStore() {
            removeMessages(AdbDebuggingHandler.MESSAGE_ADB_UPDATE_KEYSTORE);
        }

        // Generates a random string of digits with size |size|.
        private String createPairingCode(int size) {
            String res = "";
            SecureRandom rand = new SecureRandom();
            for (int i = 0; i < size; ++i) {
                res += rand.nextInt(10);
            }

            return res;
        }

        private void sendServerConnectionState(boolean connected, int port) {
            Intent intent = new Intent(AdbManager.WIRELESS_DEBUG_STATE_CHANGED_ACTION);
            intent.putExtra(
                    AdbManager.WIRELESS_STATUS_EXTRA,
                    connected
                            ? AdbManager.WIRELESS_STATUS_CONNECTED
                            : AdbManager.WIRELESS_STATUS_DISCONNECTED);
            intent.putExtra(AdbManager.WIRELESS_DEBUG_PORT_EXTRA, port);
            AdbDebuggingManager.sendBroadcastWithDebugPermission(mContext, intent, UserHandle.ALL);
        }

        private void onAdbdWifiServerConnected(int port) {
            // Send the paired devices list to the UI
            sendPairedDevicesToUI(getPairedDevicesForKeys(mAdbKeyStore.getKeys()));
            sendServerConnectionState(true, port);
        }

        private void onAdbdWifiServerDisconnected(int port) {
            // The TLS server disconnected while we had wireless debugging enabled.
            // Let's disable it.
            mWifiConnectedKeys.clear();
            showAdbConnectedNotification(false);
            sendServerConnectionState(false, port);
        }

        /** Returns the [bssid, ssid] of the current access point. */
        private AdbConnectionInfo getCurrentWifiApInfo() {
            WifiManager wifiManager = (WifiManager) mContext.getSystemService(Context.WIFI_SERVICE);
            WifiInfo wifiInfo = wifiManager.getConnectionInfo();
            if (wifiInfo == null || wifiInfo.getNetworkId() == -1) {
                Slog.i(TAG, "Not connected to any wireless network. Not enabling adbwifi.");
                return null;
            }

            String ssid = null;
            if (wifiInfo.isPasspointAp() || wifiInfo.isOsuAp()) {
                ssid = wifiInfo.getPasspointProviderFriendlyName();
            } else {
                ssid = wifiInfo.getSSID();
                if (ssid == null || WifiManager.UNKNOWN_SSID.equals(ssid)) {
                    // OK, it's not in the connectionInfo; we have to go hunting for it
                    List<WifiConfiguration> networks = wifiManager.getConfiguredNetworks();
                    int length = networks.size();
                    for (int i = 0; i < length; i++) {
                        if (networks.get(i).networkId == wifiInfo.getNetworkId()) {
                            ssid = networks.get(i).SSID;
                        }
                    }
                    if (ssid == null) {
                        Slog.e(TAG, "Unable to get ssid of the wifi AP.");
                        return null;
                    }
                }
            }

            String bssid = wifiInfo.getBSSID();
            if (TextUtils.isEmpty(bssid)) {
                Slog.e(TAG, "Unable to get the wifi ap's BSSID.");
                return null;
            }
            return new AdbConnectionInfo(bssid, ssid);
        }

        private boolean verifyWifiNetwork(String bssid, String ssid) {
            // Check against a list of user-trusted networks.
            if (mAdbKeyStore.isTrustedNetwork(bssid, ssid)) {
                Slog.d(
                        TAG,
                        TextUtils.formatSimple(
                                "Network {bssid=%s, ssid=%s} is a trusted network", bssid, ssid));
                return true;
            }
            Slog.d(
                    TAG,
                    TextUtils.formatSimple(
                            "Network {bssid=%s, ssid=%s} isn't a trusted network, Displaying auth "
                                    + "prompt",
                            bssid, ssid));

            // Ask user to confirm using wireless debugging on this network.
            startConfirmationForNetwork(ssid, bssid);
            return false;
        }

        private void onPairingResult(AdbWifiPairingResult adbWifiPairingResult) {
            if (adbWifiPairingResult.publicKey().isEmpty()) {
                Intent intent = new Intent(AdbManager.WIRELESS_DEBUG_PAIRING_RESULT_ACTION);
                intent.putExtra(AdbManager.WIRELESS_STATUS_EXTRA, AdbManager.WIRELESS_STATUS_FAIL);
                AdbDebuggingManager.sendBroadcastWithDebugPermission(
                        mContext, intent, UserHandle.ALL);
            } else {
                String publicKey = adbWifiPairingResult.publicKey().get();
                Intent intent = new Intent(AdbManager.WIRELESS_DEBUG_PAIRING_RESULT_ACTION);
                intent.putExtra(
                        AdbManager.WIRELESS_STATUS_EXTRA, AdbManager.WIRELESS_STATUS_SUCCESS);
                String fingerprints = getFingerprints(publicKey);
                String hostname = "nouser@nohostname";
                String[] args = publicKey.split("\\s+");
                if (args.length > 1) {
                    hostname = args[1];
                }
                PairDevice device = new PairDevice();
                device.name = fingerprints;
                device.guid = hostname;
                device.connected = false;
                intent.putExtra(AdbManager.WIRELESS_PAIR_DEVICE_EXTRA, device);
                AdbDebuggingManager.sendBroadcastWithDebugPermission(
                        mContext, intent, UserHandle.ALL);
                // Add the key into the keystore
                mAdbKeyStore.setLastConnectionTime(publicKey, mTicker.currentTimeMillis());
                sendPersistKeyStoreMessage();
                scheduleJobToUpdateAdbKeyStore();
            }
            logAdbWifiPairingResult(adbWifiPairingResult);
        }

        private void sendPairingPortToUI(AdbWifiPairingPort adbWifiPairingPort) {
            Intent intent = new Intent(AdbManager.WIRELESS_DEBUG_PAIRING_RESULT_ACTION);
            intent.putExtra(AdbManager.WIRELESS_STATUS_EXTRA, AdbManager.WIRELESS_STATUS_CONNECTED);
            intent.putExtra(AdbManager.WIRELESS_DEBUG_PORT_EXTRA, adbWifiPairingPort.port());
            AdbDebuggingManager.sendBroadcastWithDebugPermission(mContext, intent, UserHandle.ALL);
        }

        private void sendPairedDevicesToUI(Map<String, PairDevice> devices) {
            Intent intent = new Intent(AdbManager.WIRELESS_DEBUG_PAIRED_DEVICES_ACTION);
            // Map is not serializable, so need to downcast
            intent.putExtra(AdbManager.WIRELESS_DEVICES_EXTRA, (HashMap) devices);
            AdbDebuggingManager.sendBroadcastWithDebugPermission(mContext, intent, UserHandle.ALL);
        }

        private void updateUIPairCode(String code) {
            Slog.i(TAG, "updateUIPairCode: " + code);

            Intent intent = new Intent(AdbManager.WIRELESS_DEBUG_PAIRING_RESULT_ACTION);
            intent.putExtra(AdbManager.WIRELESS_PAIRING_CODE_EXTRA, code);
            intent.putExtra(
                    AdbManager.WIRELESS_STATUS_EXTRA, AdbManager.WIRELESS_STATUS_PAIRING_CODE);
            AdbDebuggingManager.sendBroadcastWithDebugPermission(mContext, intent, UserHandle.ALL);
        }
    }

    /**
     * Calculates and returns the MD5 fingerprint of a given key string. The key string is expected
     * to be a Base64 encoded string, optionally followed by whitespace and other content. Only the
     * first part (before any whitespace) is used for the fingerprint calculation.
     *
     * <p>The MD5 fingerprint is returned as a colon-separated hexadecimal string. For example:
     * "A1:B2:C3:D4:E5:F6:A7:B8:C9:D0:E1:F2:A3:B4:C5:D6"
     *
     * @param key The key string from which to generate the fingerprint. Expected to contain a
     *     Base64 encoded string as its first part.
     * @return The MD5 fingerprint of the decoded Base64 key, or an empty string if the input key is
     *     null, if the MD5 algorithm is not available, or if there's an error during Base64
     *     decoding.
     */
    // TODO(b/420613813) move to AdbKey object.
    static String getFingerprints(String key) {
        String hex = "0123456789ABCDEF";
        StringBuilder sb = new StringBuilder();
        MessageDigest digester;

        if (key == null) {
            return "";
        }

        try {
            digester = MessageDigest.getInstance("MD5");
        } catch (Exception ex) {
            Slog.e(TAG, "Error getting digester", ex);
            return "";
        }

        byte[] base64_data = key.split("\\s+")[0].getBytes();
        byte[] digest;
        try {
            digest = digester.digest(Base64.decode(base64_data, Base64.DEFAULT));
        } catch (IllegalArgumentException e) {
            Slog.e(TAG, "error doing base64 decoding", e);
            return "";
        }
        for (int i = 0; i < digest.length; i++) {
            sb.append(hex.charAt((digest[i] >> 4) & 0xf));
            sb.append(hex.charAt(digest[i] & 0xf));
            if (i < digest.length - 1) {
                sb.append(":");
            }
        }
        return sb.toString();
    }

    private void startConfirmationForNetwork(String ssid, String bssid) {
        List<Map.Entry<String, String>> extras = new ArrayList<Map.Entry<String, String>>();
        extras.add(new AbstractMap.SimpleEntry<String, String>("ssid", ssid));
        extras.add(new AbstractMap.SimpleEntry<String, String>("bssid", bssid));
        int currentUserId = ActivityManager.getCurrentUser();
        String componentString =
                Resources.getSystem()
                        .getString(R.string.config_customAdbWifiNetworkConfirmationComponent);
        ComponentName componentName = ComponentName.unflattenFromString(componentString);
        UserInfo userInfo = UserManager.get(mContext).getUserInfo(currentUserId);
        if (startConfirmationActivity(componentName, userInfo.getUserHandle(), extras)
                || startConfirmationService(componentName, userInfo.getUserHandle(), extras)) {
            return;
        }
        Slog.e(
                TAG,
                "Unable to start customAdbWifiNetworkConfirmation[SecondaryUser]Component "
                        + componentString
                        + " as an Activity or a Service");
    }

    private void startConfirmationForKey(String key, String fingerprints) {
        List<Map.Entry<String, String>> extras = new ArrayList<Map.Entry<String, String>>();
        extras.add(new AbstractMap.SimpleEntry<String, String>("key", key));
        extras.add(new AbstractMap.SimpleEntry<String, String>("fingerprints", fingerprints));
        int currentUserId = ActivityManager.getCurrentUser();
        UserInfo userInfo = UserManager.get(mContext).getUserInfo(currentUserId);
        String componentString;
        if (userInfo.isAdmin()) {
            componentString =
                    mConfirmComponent != null
                            ? mConfirmComponent
                            : Resources.getSystem()
                                    .getString(
                                            com.android.internal.R.string
                                                    .config_customAdbPublicKeyConfirmationComponent);
        } else {
            // If the current foreground user is not the admin user we send a different
            // notification specific to secondary users.
            componentString =
                    Resources.getSystem()
                            .getString(
                                    R.string
                                            .config_customAdbPublicKeyConfirmationSecondaryUserComponent);
        }
        ComponentName componentName = ComponentName.unflattenFromString(componentString);
        if (startConfirmationActivity(componentName, userInfo.getUserHandle(), extras)
                || startConfirmationService(componentName, userInfo.getUserHandle(), extras)) {
            return;
        }
        Slog.e(
                TAG,
                "unable to start customAdbPublicKeyConfirmation[SecondaryUser]Component "
                        + componentString
                        + " as an Activity or a Service");
    }

    /**
     * @return true if the componentName led to an Activity that was started.
     */
    private boolean startConfirmationActivity(
            ComponentName componentName,
            UserHandle userHandle,
            List<Map.Entry<String, String>> extras) {
        PackageManager packageManager = mContext.getPackageManager();
        Intent intent = createConfirmationIntent(componentName, extras);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null) {
            try {
                mContext.startActivityAsUser(intent, userHandle);
                return true;
            } catch (ActivityNotFoundException e) {
                Slog.e(TAG, "unable to start adb whitelist activity: " + componentName, e);
            }
        }
        return false;
    }

    /**
     * @return true if the componentName led to a Service that was started.
     */
    private boolean startConfirmationService(
            ComponentName componentName,
            UserHandle userHandle,
            List<Map.Entry<String, String>> extras) {
        Intent intent = createConfirmationIntent(componentName, extras);
        try {
            if (mContext.startServiceAsUser(intent, userHandle) != null) {
                return true;
            }
        } catch (SecurityException e) {
            Slog.e(TAG, "unable to start adb whitelist service: " + componentName, e);
        }
        return false;
    }

    private Intent createConfirmationIntent(
            ComponentName componentName, List<Map.Entry<String, String>> extras) {
        Intent intent = new Intent();
        intent.setClassName(componentName.getPackageName(), componentName.getClassName());
        for (Map.Entry<String, String> entry : extras) {
            intent.putExtra(entry.getKey(), entry.getValue());
        }
        return intent;
    }

    /** Returns a new File with the specified name in the adb directory. */
    private static File getAdbFile(String fileName) {
        File dataDir = Environment.getDataDirectory();
        File adbDir = new File(dataDir, ADB_DIRECTORY);

        if (!adbDir.exists()) {
            Slog.e(TAG, "ADB data directory does not exist");
            return null;
        }

        return new File(adbDir, fileName);
    }

    File getAdbTempKeysFile() {
        return mTempKeysFile;
    }

    File getUserKeyFile() {
        return mUserKeyFile;
    }

    /**
     * When {@code enabled} is {@code true}, this allows ADB debugging and starts the ADB handler
     * thread. When {@code enabled} is {@code false}, this disallows ADB debugging for the
     * given @{code transportType}. See {@link IAdbTransport} for all available transport types. If
     * all transport types are disabled, the ADB handler thread will shut down.
     */
    public void setAdbEnabled(boolean enabled, byte transportType) {
        switch (transportType) {
            case AdbTransportType.USB ->
                    mHandler.sendEmptyMessage(
                            enabled
                                    ? AdbDebuggingHandler.MESSAGE_ADB_ENABLED
                                    : AdbDebuggingHandler.MESSAGE_ADB_DISABLED);
            case AdbTransportType.WIFI ->
                    mHandler.sendEmptyMessage(
                            enabled
                                    ? AdbDebuggingHandler.MSG_ADBDWIFI_ENABLE
                                    : AdbDebuggingHandler.MSG_ADBDWIFI_DISABLE);
            case AdbTransportType.VSOCK ->
                    throw new IllegalArgumentException(
                            "AdbTransportType.VSOCK is not yet supported here");
            default ->
                    throw new IllegalArgumentException(
                            "setAdbEnabled called with unimplemented transport type="
                                    + transportType);
        }
    }

    /**
     * Allows the debugging from the endpoint identified by {@code publicKey} either once or always
     * if {@code alwaysAllow} is {@code true}.
     */
    public void allowDebugging(boolean alwaysAllow, String publicKey) {
        Message msg = mHandler.obtainMessage(AdbDebuggingHandler.MESSAGE_ADB_ALLOW);
        msg.arg1 = alwaysAllow ? 1 : 0;
        msg.obj = publicKey;
        mHandler.sendMessage(msg);
    }

    /** Denies debugging connection from the device that last requested to connect. */
    public void denyDebugging() {
        mHandler.sendEmptyMessage(AdbDebuggingHandler.MESSAGE_ADB_DENY);
    }

    /**
     * Clears all previously accepted ADB debugging public keys. Any subsequent request will need to
     * pass through {@link #allowUsbDebugging(boolean, String)} again.
     */
    public void clearDebuggingKeys() {
        mHandler.sendEmptyMessage(AdbDebuggingHandler.MESSAGE_ADB_CLEAR);
    }

    /**
     * Allows wireless debugging on the network identified by {@code bssid} either once or always if
     * {@code alwaysAllow} is {@code true}.
     */
    public void allowWirelessDebugging(boolean alwaysAllow, String bssid, String ssid) {
        Message msg = mHandler.obtainMessage(AdbDebuggingHandler.MSG_ADBWIFI_ALLOW);
        msg.arg1 = alwaysAllow ? 1 : 0;
        Bundle bundle = new Bundle();
        bundle.putString("bssid", bssid);
        bundle.putString("ssid", ssid);
        msg.obj = bundle;
        mHandler.sendMessage(msg);
    }

    /** Denies wireless debugging connection on the last requested network. */
    public void denyWirelessDebugging() {
        mHandler.sendEmptyMessage(AdbDebuggingHandler.MSG_ADBWIFI_DENY);
    }

    /** Returns the port adbwifi is currently opened on. */
    public int getAdbWirelessPort() {
        return mAdbWirelessInfo.port();
    }

    /** Returns the hostname adbwifi is currently opened on. */
    public Optional<String> getAdbWirelessHostName() {
        return mAdbWirelessInfo.hostname();
    }


    /** Returns the list of paired devices. */
    public Map<String, PairDevice> getPairedDevices() {
        return getPairedDevicesForKeys(mHandler.mAdbKeyStore.getKeys());
    }

    private Map<String, PairDevice> getPairedDevicesForKeys(Set<String> keys) {
        Map<String, PairDevice> pairedDevices = new HashMap();
        for (String key : keys) {
            String fingerprints = getFingerprints(key);
            String hostname = "nouser@nohostname";
            String[] args = key.split("\\s+");
            if (args.length > 1) {
                hostname = args[1];
            }
            PairDevice pairDevice = new PairDevice();
            pairDevice.name = hostname;
            pairDevice.guid = fingerprints;
            pairDevice.connected = mWifiConnectedKeys.contains(key);
            pairedDevices.put(key, pairDevice);
        }
        return pairedDevices;
    }

    /** Unpair with device */
    public void unpairDevice(String fingerprint) {
        Message message = Message.obtain(mHandler, AdbDebuggingHandler.MSG_REQ_UNPAIR, fingerprint);
        mHandler.sendMessage(message);
    }

    /** Enable pairing by pairing code */
    public void enablePairingByPairingCode() {
        mHandler.sendEmptyMessage(AdbDebuggingHandler.MSG_PAIR_PAIRING_CODE);
    }

    /** Enable pairing by pairing code */
    public void enablePairingByQrCode(String serviceName, String password) {
        Message message = Message.obtain(mHandler, AdbDebuggingHandler.MSG_PAIR_QR_CODE,
                new QRPairingParams(serviceName, password));
        mHandler.sendMessage(message);
    }

    /** Disables pairing */
    public void disablePairing() {
        mHandler.sendEmptyMessage(AdbDebuggingHandler.MSG_PAIRING_CANCEL);
    }

    /** Status enabled/disabled check */
    public boolean isAdbWifiEnabled() {
        return mAdbWifiEnabled;
    }

    /** Notify that they key files were updated so the AdbKeyManager reloads the keys. */
    public void notifyKeyFilesUpdated() {
        mHandler.sendEmptyMessage(AdbDebuggingHandler.MESSAGE_KEY_FILES_UPDATED);
    }

    /** Sends a message to the handler to persist the keystore. */
    private void sendPersistKeyStoreMessage() {
        Message msg = mHandler.obtainMessage(AdbDebuggingHandler.MESSAGE_ADB_PERSIST_KEYSTORE);
        mHandler.sendMessage(msg);
    }

    /** Dump the USB debugging state. */
    public void dump(DualDumpOutputStream dump, String idName, long id) {
        long token = dump.start(idName, id);

        dump.write(
                "connected_to_adb",
                AdbDebuggingManagerProto.CONNECTED_TO_ADB,
                mHandler.mThread.isConnected());
        writeStringIfNotNull(
                dump,
                "last_key_received",
                AdbDebuggingManagerProto.LAST_KEY_RECEVIED,
                mFingerprints);

        try {
            if (mUserKeyFile != null && mUserKeyFile.exists()) {
                dump.write(
                        "user_keys",
                        AdbDebuggingManagerProto.USER_KEYS,
                        FileUtils.readTextFile(mUserKeyFile, 0, null));
            } else {
                Slog.i(TAG, "No user keys on this device");
            }
        } catch (IOException e) {
            Slog.i(TAG, "Cannot read user keys", e);
        }

        try {
            File systemKeys = new File("/adb_keys");
            if (systemKeys.exists()) {
                dump.write(
                        "system_keys",
                        AdbDebuggingManagerProto.SYSTEM_KEYS,
                        FileUtils.readTextFile(systemKeys, 0, null));
            } else {
                Slog.i(TAG, "No system keys on this device");
            }
        } catch (IOException e) {
            Slog.i(TAG, "Cannot read system keys", e);
        }

        try {
            if (mTempKeysFile != null && mTempKeysFile.exists()) {
                dump.write(
                        "keystore",
                        AdbDebuggingManagerProto.KEYSTORE,
                        FileUtils.readTextFile(mTempKeysFile, 0, null));
            } else {
                Slog.i(TAG, "No keystore on this device");
            }
        } catch (IOException e) {
            Slog.i(TAG, "Cannot read keystore: ", e);
        }

        long adbWifiToken = dump.start("adb_wifi", AdbDebuggingManagerProto.ADB_WIFI);
        dump.write("enabled", AdbWifiProto.ENABLED, mAdbWifiEnabled);
        dump.write("network_bssid", AdbWifiProto.NETWORK_BSSID, mAdbConnectionInfo.getBSSID());
        dump.write("network_ssid", AdbWifiProto.NETWORK_SSID, mAdbConnectionInfo.getSSID());
        dump.write(
                "is_trusted_network",
                AdbWifiProto.IS_TRUSTED_NETWORK,
                mHandler.mAdbKeyStore.isTrustedNetwork(
                        mAdbConnectionInfo.getBSSID(), mAdbConnectionInfo.getSSID()));
        dump.write("tls_port", AdbWifiProto.TLS_PORT, mAdbWirelessInfo.port());
        dump.end(adbWifiToken);

        dump.end(token);
    }

    /**
     * A Guava-like interface for getting the current system time.
     *
     * <p>This allows us to swap a fake ticker in for testing to reduce "Thread.sleep()" calls and
     * test for exact expected times instead of random ones.
     */
    @VisibleForTesting
    interface Ticker {
        long currentTimeMillis();
    }
}
