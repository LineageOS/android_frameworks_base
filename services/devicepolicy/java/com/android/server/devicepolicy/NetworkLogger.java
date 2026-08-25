/*
 * Copyright (C) 2016 The Android Open Source Project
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

package com.android.server.devicepolicy;

import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.admin.ConnectEvent;
import android.app.admin.DevicePolicyManagerInternal.AdvancedSecurityTelemetrySource;
import android.app.admin.DnsEvent;
import android.app.admin.INetworkLogEventsCallback;
import android.app.admin.NetworkEvent;
import android.app.admin.flags.Flags;
import android.content.pm.PackageManagerInternal;
import android.net.IIpConnectivityMetrics;
import android.net.INetdEventCallback;
import android.os.Bundle;
import android.os.Message;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Log;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.ServiceThread;
import com.android.server.net.BaseNetdEventCallback;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A class for managing network logging. This class is not thread-safe, callers should synchronize
 * access.
 */
final class NetworkLogger {

    private static final String TAG = NetworkLogger.class.getSimpleName();

    private final DevicePolicyManagerService mDpm;
    private final PackageManagerInternal mPm;
    // TODO: b/515300275 - mIsLoggingEnabled is redundant. It should be sufficient to make
    // mHandlerThread volatile and use (mHandlerThread != null) instead.
    private final AtomicBoolean mIsLoggingEnabled = new AtomicBoolean(false);

    private boolean isLoggingEnabled() {
        return Flags.multiUserManagementReporting()
                ? mHandlerThread != null
                : mIsLoggingEnabled.get();
    }

    // TODO: b/515300275 - Remove this field after multi-user management reporting launch.
    // The target userId to collect network events on. The target userId will be
    // {@link android.os.UserHandle#USER_ALL} if network events should be collected for all users.
    private final int mTargetUserId;

    private IIpConnectivityMetrics mIpConnectivityMetrics;
    private volatile ServiceThread mHandlerThread;
    // TODO: b/515300275 - Remove this field after multi-user management reporting launch.
    private NetworkLoggingHandler mNetworkLoggingHandler;

    /**
     * Map of {@code userId} -> {@link NetworkLoggingHandler}.
     *
     * <p>{@link UserHandle#USER_ALL} indicates device-wide logging (DO), collecting events for all
     * users.
     *
     * <p><b>Invariants</b>: Logging is active iff this map is non-empty. All structural updates are
     * synchronized on {@code this}.
     */
    @GuardedBy("this")
    private final SparseArray<NetworkLoggingHandler> mNetworkLoggingHandlers = new SparseArray<>();

    private final INetdEventCallback mNetdEventCallback =
            new BaseNetdEventCallback() {
                @Override
                public void onDnsEvent(
                        int netId,
                        int eventType,
                        int returnCode,
                        String hostname,
                        String[] ipAddresses,
                        int ipAddressesCount,
                        long timestamp,
                        int uid) {
                    if (!isLoggingEnabled()) {
                        return;
                    }
                    int userId = UserHandle.getUserId(uid);
                    // If the network logging was enabled by the profile owner, then do not
                    // include events in the personal profile.
                    if (!shouldLogNetworkEvent(userId)) {
                        return;
                    }
                    DnsEvent dnsEvent =
                            new DnsEvent(
                                    hostname,
                                    ipAddresses,
                                    ipAddressesCount,
                                    mPm.getNameForUid(uid),
                                    timestamp);
                    sendNetworkEvent(dnsEvent, userId);
                }

                @Override
                public void onConnectEvent(String ipAddr, int port, long timestamp, int uid) {
                    if (!isLoggingEnabled()) {
                        return;
                    }
                    int userId = UserHandle.getUserId(uid);
                    // If the network logging was enabled by the profile owner, then do not
                    // include events in the personal profile.
                    if (!shouldLogNetworkEvent(userId)) {
                        return;
                    }
                    ConnectEvent connectEvent =
                            new ConnectEvent(ipAddr, port, mPm.getNameForUid(uid), timestamp);
                    sendNetworkEvent(connectEvent, userId);
                }

                private void sendNetworkEvent(NetworkEvent event, int userId) {
                    if (Flags.multiUserManagementReporting()) {
                        NetworkLoggingHandler handler = getLoggingHandler(userId);
                        if (handler != null) {
                            Message msg =
                                    handler.obtainMessage(
                                            NetworkLoggingHandler.LOG_NETWORK_EVENT_MSG);
                            Bundle bundle = new Bundle();
                            bundle.putParcelable(NetworkLoggingHandler.NETWORK_EVENT_KEY, event);
                            msg.setData(bundle);
                            handler.sendMessage(msg);
                        }
                    } else {
                        Message msg =
                                mNetworkLoggingHandler.obtainMessage(
                                        NetworkLoggingHandler.LOG_NETWORK_EVENT_MSG);
                        Bundle bundle = new Bundle();
                        bundle.putParcelable(NetworkLoggingHandler.NETWORK_EVENT_KEY, event);
                        msg.setData(bundle);
                        mNetworkLoggingHandler.sendMessage(msg);
                    }
                }

                private boolean shouldLogNetworkEvent(int userId) {
                    if (Flags.multiUserManagementReporting()) {
                        return getLoggingHandler(userId) != null;
                    } else {
                        return mTargetUserId == UserHandle.USER_ALL || mTargetUserId == userId;
                    }
                }

                /**
                 * Returns the {@link NetworkLoggingHandler} for the given userId. First checks for
                 * a handler specific to the user, then checks for a device-wide handler (USER_ALL).
                 * Returns null if no handler is found.
                 */
                private NetworkLoggingHandler getLoggingHandler(int userId) {
                    synchronized (NetworkLogger.this) {
                        if (mNetworkLoggingHandlers.contains(userId)) {
                            return mNetworkLoggingHandlers.get(userId);
                        }
                        if (mNetworkLoggingHandlers.contains(UserHandle.USER_ALL)) {
                            return mNetworkLoggingHandlers.get(UserHandle.USER_ALL);
                        }
                        return null;
                    }
                }
            };

    NetworkLogger(DevicePolicyManagerService dpm, PackageManagerInternal pm) {
        this(dpm, pm, UserHandle.USER_NULL);
    }

    // TODO: b/515300275 - Remove after multi-user management reporting launch.
    NetworkLogger(DevicePolicyManagerService dpm, PackageManagerInternal pm, int targetUserId) {
        mDpm = dpm;
        mPm = pm;
        mTargetUserId = targetUserId;
    }

    /**
     * Enables or disables network logging for the given userId.
     *
     * <p>If enabled, a {@link NetworkLoggingHandler} is initialized for the user, starting network
     * logging globally if it was not already active.
     *
     * <p>If disabled, the handler for the user is removed and its collected logs are discarded.
     */
    boolean setLoggingEnabled(@UserIdInt int userId, boolean enable) {
        if (enable) {
            return startLogging(userId);
        } else {
            return stopLogging(userId);
        }
    }

    @VisibleForTesting
    synchronized NetworkLoggingHandler getHandler(int userId) {
        if (Flags.multiUserManagementReporting()) {
            return mNetworkLoggingHandlers.get(userId);
        } else {
            return mNetworkLoggingHandler;
        }
    }

    private boolean checkIpConnectivityMetricsService() {
        if (mIpConnectivityMetrics != null) {
            return true;
        }
        final IIpConnectivityMetrics service = mDpm.mInjector.getIIpConnectivityMetrics();
        if (service == null) {
            return false;
        }
        mIpConnectivityMetrics = service;
        return true;
    }

    // TODO: b/515300275 - Remove after multi-user management reporting launch.
    boolean startNetworkLogging() {
        Log.d(TAG, "Starting network logging.");
        if (isLoggingEnabled()) {
            Log.e(TAG, "Network logging already enabled.");
            return true;
        }
        if (!checkIpConnectivityMetricsService()) {
            // the IIpConnectivityMetrics service should have been present at this point
            Slog.wtf(TAG, "Failed to register callback with IIpConnectivityMetrics.");
            return false;
        }
        try {
            if (mIpConnectivityMetrics.addNetdEventCallback(
                    INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY, mNetdEventCallback)) {
                mHandlerThread =
                        new ServiceThread(
                                TAG, Process.THREAD_PRIORITY_BACKGROUND, /* allowIo */ false);
                mHandlerThread.start();
                mNetworkLoggingHandler =
                        new NetworkLoggingHandler(mHandlerThread.getLooper(), mDpm, mTargetUserId);
                mNetworkLoggingHandler.scheduleBatchFinalization();
                mIsLoggingEnabled.set(true);
                return true;
            } else {
                return false;
            }
        } catch (RemoteException re) {
            Slog.wtf(TAG, "Failed to make remote calls to register the callback", re);
            return false;
        }
    }

    private boolean startLogging(int userId) {
        if (!Flags.multiUserManagementReporting()) {
            Slog.wtf(
                    TAG,
                    "Method shouldn't be called when multiUserManagementReporting flag is "
                            + "disabled.");
            return false;
        }
        Log.d(TAG, "Starting network logging for user " + userId);
        if (!checkIpConnectivityMetricsService()) {
            Slog.wtf(TAG, "Failed to register callback with IIpConnectivityMetrics.");
            return false;
        }
        synchronized (this) {
            if (hasLoggingConflict(userId, "start")) {
                return false;
            }

            if (!isLoggingEnabled()) {
                try {
                    if (!mIpConnectivityMetrics.addNetdEventCallback(
                            INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY, mNetdEventCallback)) {
                        return false;
                    }
                } catch (RemoteException re) {
                    Slog.wtf(TAG, "Failed to make remote calls to register the callback", re);
                    return false;
                }

                mHandlerThread =
                        new ServiceThread(
                                TAG, Process.THREAD_PRIORITY_BACKGROUND, /* allowIo */ false);
                mHandlerThread.start();
                if (!Flags.multiUserManagementReporting()) {
                    mIsLoggingEnabled.set(true);
                }
            }

            if (!mNetworkLoggingHandlers.contains(userId)) {
                NetworkLoggingHandler handler =
                        new NetworkLoggingHandler(mHandlerThread.getLooper(), mDpm, userId);
                handler.scheduleBatchFinalization();
                mNetworkLoggingHandlers.put(userId, handler);
            }
            return true;
        }
    }

    // TODO: b/515300275 - Remove after multi-user management reporting launch.
    boolean stopNetworkLogging() {
        Log.d(TAG, "Stopping network logging");
        // stop the logging regardless of whether we fail to unregister listener
        mIsLoggingEnabled.set(false);
        discardLogs();
        if (mNetworkLoggingHandler != null) {
            mNetworkLoggingHandler.stop();
        }

        try {
            if (!checkIpConnectivityMetricsService()) {
                // the IIpConnectivityMetrics service should have been present at this point
                Slog.wtf(TAG, "Failed to unregister callback with IIpConnectivityMetrics.");
                // logging is forcefully disabled even if unregistering fails
                return true;
            }
            return mIpConnectivityMetrics.removeNetdEventCallback(
                    INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY);
        } catch (RemoteException re) {
            Slog.wtf(TAG, "Failed to make remote calls to unregister the callback", re);
            return true;
        } finally {
            if (mHandlerThread != null) {
                mHandlerThread.quitSafely();
            }
        }
    }

    private boolean stopLogging(int userId) {
        if (!Flags.multiUserManagementReporting()) {
            Slog.wtf(
                    TAG,
                    "Method shouldn't be called when multiUserManagementReporting flag is "
                            + "disabled.");
            return false;
        }
        Log.d(TAG, "Stopping network logging for user " + userId);
        synchronized (this) {
            if (hasLoggingConflict(userId, "stop")) {
                return false;
            }

            NetworkLoggingHandler handler = mNetworkLoggingHandlers.get(userId);
            if (handler == null) {
                return true;
            }
            handler.discardLogs();
            mNetworkLoggingHandlers.delete(userId);

            if (mNetworkLoggingHandlers.size() == 0) {
                if (!Flags.multiUserManagementReporting()) {
                    mIsLoggingEnabled.set(false);
                }
                try {
                    if (!checkIpConnectivityMetricsService()) {
                        Slog.wtf(TAG, "Failed to unregister callback with IIpConnectivityMetrics.");
                        return true;
                    }
                    mIpConnectivityMetrics.removeNetdEventCallback(
                            INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY);
                } catch (RemoteException re) {
                    Slog.wtf(TAG, "Failed to make remote calls to unregister the callback", re);
                } finally {
                    if (mHandlerThread != null) {
                        mHandlerThread.quitSafely();
                        mHandlerThread = null;
                    }
                }
            }
            return true;
        }
    }

    @GuardedBy("this")
    private boolean hasLoggingConflict(int userId, String action) {
        boolean isLoggingForAll = mNetworkLoggingHandlers.contains(UserHandle.USER_ALL);
        boolean isLoggingForSpecificUsers = mNetworkLoggingHandlers.size() > 0 && !isLoggingForAll;

        if (userId == UserHandle.USER_ALL && isLoggingForSpecificUsers) {
            Slog.w(TAG, "Logging is enabled for specific users. Cannot " + action + " for all.");
            return true;
        }
        if (userId != UserHandle.USER_ALL && isLoggingForAll) {
            Slog.w(
                    TAG,
                    "Logging is enabled for all users. Cannot " + action + " for user " + userId);
            return true;
        }
        return false;
    }

    /**
     * If logs are being collected, keep collecting them but stop notifying the admin that new logs
     * are available (since they cannot be retrieved).
     *
     * <p>When the {@code multiUserManagementReporting} flag is enabled, this pauses notifications
     * for the device-wide handler running as {@link UserHandle#USER_ALL}, if it exists. Note that
     * this will only be called in the case of a Device Owner.
     */
    void pause() {
        if (Flags.multiUserManagementReporting()) {
            NetworkLoggingHandler handlerToPause = null;
            synchronized (this) {
                handlerToPause = mNetworkLoggingHandlers.get(UserHandle.USER_ALL);
            }
            if (handlerToPause != null) {
                handlerToPause.pause();
            }
        } else {
            if (mNetworkLoggingHandler != null) {
                mNetworkLoggingHandler.pause();
            }
        }
    }

    /**
     * If logs are being collected, start notifying the admin when logs are ready to be collected
     * again (if it was paused).
     *
     * <p>If logging is enabled and there are logs ready to be retrieved, this method will attempt
     * to notify the admin. Therefore calling identity should be cleared before calling it (in case
     * the method is called from a user other than the admin's user).
     *
     * <p>When the {@code multiUserManagementReporting} flag is enabled, this resumes notifications
     * for the device-wide handler running as {@link UserHandle#USER_ALL}, if it exists. Note that
     * this will only be called in the case of a Device Owner.
     */
    void resume() {
        if (Flags.multiUserManagementReporting()) {
            NetworkLoggingHandler handlerToResume = null;
            synchronized (this) {
                handlerToResume = mNetworkLoggingHandlers.get(UserHandle.USER_ALL);
            }
            if (handlerToResume != null) {
                handlerToResume.resume();
            }
        } else {
            if (mNetworkLoggingHandler != null) {
                mNetworkLoggingHandler.resume();
            }
        }
    }

    // TODO: b/515300275 - Remove after multi-user management reporting launch.
    /** Discard all collected logs. */
    void discardLogs() {
        if (mNetworkLoggingHandler != null) {
            mNetworkLoggingHandler.discardLogs();
        }
    }

    /** Discard collected logs for the given userId. */
    void discardLogs(int userId) {
        if (!Flags.multiUserManagementReporting()) {
            Slog.wtf(
                    TAG,
                    "Method shouldn't be called when multiUserManagementReporting flag is "
                            + "disabled.");
            return;
        }
        NetworkLoggingHandler handlerToDiscard = null;
        synchronized (this) {
            handlerToDiscard = mNetworkLoggingHandlers.get(userId);
        }
        if (handlerToDiscard != null) {
            handlerToDiscard.discardLogs();
        }
    }

    // TODO: b/515300275 - Remove after multi-user management reporting launch.
    List<NetworkEvent> retrieveLogs(long batchToken) {
        return mNetworkLoggingHandler.retrieveFullLogBatch(batchToken);
    }

    List<NetworkEvent> retrieveLogs(int userId, long batchToken) {
        if (!Flags.multiUserManagementReporting()) {
            Slog.wtf(
                    TAG,
                    "Method shouldn't be called when multiUserManagementReporting flag is "
                            + "disabled.");
            return null;
        }
        NetworkLoggingHandler handlerToRetrieve = null;
        synchronized (this) {
            handlerToRetrieve = mNetworkLoggingHandlers.get(userId);
        }
        if (handlerToRetrieve != null) {
            return handlerToRetrieve.retrieveFullLogBatch(batchToken);
        }
        return null;
    }

    long forceBatchFinalization() {
        if (Flags.multiUserManagementReporting()) {
            long maxWaitMillis = 0;
            List<NetworkLoggingHandler> handlersToForce = new ArrayList<>();
            synchronized (this) {
                for (int i = 0; i < mNetworkLoggingHandlers.size(); i++) {
                    NetworkLoggingHandler handler = mNetworkLoggingHandlers.valueAt(i);
                    if (handler != null) {
                        handlersToForce.add(handler);
                    }
                }
            }
            for (NetworkLoggingHandler handler : handlersToForce) {
                long waitMillis = handler.forceBatchFinalization();
                if (waitMillis > maxWaitMillis) {
                    maxWaitMillis = waitMillis;
                }
            }
            return maxWaitMillis;
        } else {
            if (mNetworkLoggingHandler != null) {
                return mNetworkLoggingHandler.forceBatchFinalization();
            }
            return 0;
        }
    }

    void setAdvancedSecurityTelemetrySource(@Nullable AdvancedSecurityTelemetrySource source) {
        // TODO(b/532837736): Implement XDR telemetry source registration for network logs
    }

    /**
     * Sets or clears the streaming callback for the specified UID.
     *
     * @param targetUserId The target user ID (e.g. USER_ALL or specific user ID).
     * @param uid The UID of the caller.
     * @param callback The callback to receive network events, or {@code null} to remove the
     *     callback for the specified UID.
     */
    void setNetworkLogEventsCallback(
            int targetUserId, int uid, @Nullable INetworkLogEventsCallback callback) {
        if (Flags.multiUserManagementReporting()) {
            NetworkLoggingHandler handler;
            synchronized (this) {
                handler = mNetworkLoggingHandlers.get(targetUserId);
            }
            if (handler != null) {
                handler.setNetworkLogEventsCallback(uid, callback);
            }
        } else {
            setNetworkLogEventsCallback(uid, callback);
        }
    }

    /**
     * Sets or clears the streaming callback for the specified UID.
     *
     * @param uid The UID of the caller.
     * @param callback The callback to receive network events, or {@code null} to remove the
     *     callback for the specified UID.
     */
    void setNetworkLogEventsCallback(int uid, @Nullable INetworkLogEventsCallback callback) {
        if (mNetworkLoggingHandler != null) {
            mNetworkLoggingHandler.setNetworkLogEventsCallback(uid, callback);
        }
    }
}
