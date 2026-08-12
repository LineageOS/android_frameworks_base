/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.server.companion.virtual.computercontrol;

import static android.app.Notification.FLAG_COMPUTER_CONTROL;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationManager;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.virtual.computercontrol.ComputerControlNotificationParams;
import android.content.AttributionSource;
import android.content.Context;
import android.os.Binder;
import android.os.Handler;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.IntArray;
import android.util.Slog;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoParseException;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.notification.NotificationManagerInternal;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Manages the cross-device computer control notifications on the peripheral/remote device.
 */
final class ComputerControlPeripheralNotificationController implements
        ComputerControlCdmMonitor.Listener {
    private static final String TAG = "ComputerControlPeripheralNotificationController";
    private static final int INVALID_ASSOCIATION_ID = -1;
    @VisibleForTesting
    static final int MAX_PENDING_NOTIFICATIONS = 20;
    @VisibleForTesting
    static final long ENTRY_TTL_MS = 60000L;
    private final CompanionDeviceManager mCompanionDeviceManager;

    private final BoundedShortLivedMap<NotificationKey, ComputerControlNotificationParams>
            mPendingAgentNotificationMap;
    @GuardedBy("itself")
    private final ArrayMap<NotificationKey, ComputerControlNotificationParams>
            mActiveAgentNotificationMap = new ArrayMap<>();

    private final Context mContext;

    ComputerControlPeripheralNotificationController(
            @NonNull Context context,
            @NonNull CompanionDeviceManager companionDeviceManager) {
        this(context, companionDeviceManager, BackgroundThread.getHandler(),
                SystemClock::uptimeMillis);
    }

    @VisibleForTesting
    ComputerControlPeripheralNotificationController(
            @NonNull Context context,
            @NonNull CompanionDeviceManager companionDeviceManager,
            @NonNull Handler handler,
            @NonNull LongSupplier clock) {
        mContext = context;
        mCompanionDeviceManager = companionDeviceManager;
        mPendingAgentNotificationMap = new BoundedShortLivedMap<>(handler, clock,
                MAX_PENDING_NOTIFICATIONS, ENTRY_TTL_MS);
    }

    @Override
    public void onMessageReceived(int associationId, byte[] message) {
        Slog.v(TAG, "onMessageReceived called for associationId " + associationId);
        try {
            final ProtoInputStream proto = new ProtoInputStream(message);
            String agentPackageName = null;
            int sessionState = ComputerControlCrossDevicePayloadProto.UNKNOWN;

            while (proto.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
                switch (proto.getFieldNumber()) {
                    case (int) ComputerControlCrossDevicePayloadProto
                            .PERIPHERAL_AGENT_PACKAGE_NAME:
                        agentPackageName = proto.readString(
                                ComputerControlCrossDevicePayloadProto
                                        .PERIPHERAL_AGENT_PACKAGE_NAME);
                        break;
                    case (int) ComputerControlCrossDevicePayloadProto
                            .SESSION_STATE:
                        sessionState = proto.readInt(
                                ComputerControlCrossDevicePayloadProto
                                        .SESSION_STATE);
                        break;
                    default:
                        Slog.w(TAG, "onMessageReceived: Encountered unknown proto field");
                }
            }

            handleNotificationState(associationId, sessionState, agentPackageName);
        } catch (IOException | ProtoParseException e) {
            Slog.w(TAG, "Failed to parse incoming x-device proto", e);
        }
    }

    @Override
    public void onAgentConnectionStopped(int associationId) {
        Slog.v(TAG, "onAgentConnectionStopped called for associationId " + associationId);
        final List<NotificationKey> keys = mPendingAgentNotificationMap.keys();
        for (int i = 0; i < keys.size(); i++) {
            final NotificationKey key = keys.get(i);
            if (key.associationId() == associationId) {
                mPendingAgentNotificationMap.remove(key);
            }
        }
        final List<NotificationKey> activeKeys = new ArrayList<>();
        synchronized (mActiveAgentNotificationMap) {
            for (int i = 0; i < mActiveAgentNotificationMap.size(); i++) {
                final NotificationKey key = mActiveAgentNotificationMap.keyAt(i);
                if (key.associationId() == associationId) {
                    activeKeys.add(key);
                }
            }
        }
        for (int i = 0; i < activeKeys.size(); i++) {
            makeNotificationDismissibleForUser(activeKeys.get(i));
        }
    }

    void setComputerControlPeripheralNotification(@NonNull UUID token,
            @NonNull ComputerControlNotificationParams params,
            @NonNull AttributionSource attributionSource) {
        Slog.i(TAG, "setComputerControlPeripheralNotification called");
        final int userId = Binder.getCallingUserHandle().getIdentifier();
        final String packageName = attributionSource.getPackageName();
        if (packageName == null) {
            Slog.w(TAG, "setComputerControlPeripheralNotification called with null packageName");
            return;
        }
        int associationId = getAssociationIdFromToken(token);
        if (associationId == INVALID_ASSOCIATION_ID) {
            Slog.w(TAG,
                    "setComputerControlPeripheralNotification called with invalid CDM association"
                            + " id");
            return;
        }
        mPendingAgentNotificationMap.put(
                new NotificationKey(packageName, associationId, userId), params);
    }

    boolean hasComputerControlPeripheralNotification(@NonNull String packageName,
            int userId, int associationId) {
        NotificationKey key = new NotificationKey(packageName, associationId, userId);
        if (mPendingAgentNotificationMap.containsKey(key)) {
            return true;
        }
        synchronized (mActiveAgentNotificationMap) {
            return mActiveAgentNotificationMap.containsKey(key);
        }
    }

    @SuppressLint("AndroidFrameworkRequiresPermission")
    private int getAssociationIdFromToken(@NonNull UUID token) {
        final AssociationInfo info =
                Binder.withCleanCallingIdentity(
                        () -> mCompanionDeviceManager.getAssociationByAssociationToken(token));
        return info != null ? info.getId() : INVALID_ASSOCIATION_ID;
    }

    private void handleNotificationState(int associationId, int sessionState,
            @Nullable String agentPackageName) {
        Slog.v(TAG, "handleNotificationState called: associationId=" + associationId
                + ", sessionState=" + sessionState + ", agentPackageName=" + agentPackageName);
        if (agentPackageName == null) {
            Slog.e(TAG, "handleNotificationState: Agent packageName is null");
            return;
        }

        if (sessionState == ComputerControlCrossDevicePayloadProto.CLOSED) {
            makeNotificationDismissible(associationId, agentPackageName);
            return;
        }

        if (sessionState == ComputerControlCrossDevicePayloadProto.ACTIVE) {
            showNotification(associationId, agentPackageName);
        }
    }

    private void showNotification(int associationId, @NonNull String agentPackageName) {
        performForEveryMatchingUser(associationId, agentPackageName,
                this::showNotificationForUser);
    }

    private void makeNotificationDismissible(int associationId, @NonNull String agentPackageName) {
        performForEveryMatchingUser(associationId, agentPackageName,
                this::makeNotificationDismissibleForUser);
    }

    private void performForEveryMatchingUser(int associationId, @NonNull String agentPackageName,
            @NonNull Consumer<NotificationKey> consumer) {
        final IntArray userIds = new IntArray();
        final List<NotificationKey> keys = mPendingAgentNotificationMap.keys();
        for (int i = 0; i < keys.size(); i++) {
            final NotificationKey key = keys.get(i);
            if (key.associationId() == associationId
                    && key.packageName().equals(agentPackageName)) {
                userIds.add(key.userId());
            }
        }
        synchronized (mActiveAgentNotificationMap) {
            for (int i = 0; i < mActiveAgentNotificationMap.size(); i++) {
                final NotificationKey key = mActiveAgentNotificationMap.keyAt(i);
                if (key.associationId() == associationId
                        && key.packageName().equals(agentPackageName)
                        && userIds.indexOf(key.userId()) < 0) {
                    userIds.add(key.userId());
                }
            }
        }
        for (int i = 0; i < userIds.size(); i++) {
            final int userId = userIds.get(i);
            consumer.accept(new NotificationKey(agentPackageName, associationId, userId));
        }
    }

    private void showNotificationForUser(@NonNull NotificationKey key) {
        ComputerControlNotificationParams notificationParams =
                mPendingAgentNotificationMap.remove(key);
        if (notificationParams != null) {
            // Promote this to an active notification instead of a pending one.
            synchronized (mActiveAgentNotificationMap) {
                mActiveAgentNotificationMap.put(key, notificationParams);
            }
        } else {
            synchronized (mActiveAgentNotificationMap) {
                notificationParams = mActiveAgentNotificationMap.get(key);
            }
        }
        if (notificationParams == null) {
            Slog.e(TAG, "showNotificationForUser: Found no notification for agent package "
                    + key.packageName() + ", associationId " + key.associationId() + ", userId "
                    + key.userId());
            return;
        }

        Slog.v(TAG, "showNotificationForUser: Posting notification for agent package "
                + key.packageName() + ", associationId " + key.associationId() + ", userId "
                + key.userId());
        final Context agentContext = Binder.withCleanCallingIdentity(
                () -> mContext.createContextAsUser(UserHandle.of(key.userId()), /* flags= */ 0));
        if (agentContext == null) {
            Slog.e(TAG, "showNotificationForUser: Cannot create context for agent's userId "
                    + key.userId());
            return;
        }
        final NotificationManager notificationManager = agentContext.getSystemService(
                NotificationManager.class);
        if (notificationManager == null) {
            Slog.e(TAG, "showNotificationForUser: NotificationManager is null for userId "
                    + key.userId());
            return;
        }
        Notification notification = notificationParams.getNotification();
        notification.flags |= FLAG_COMPUTER_CONTROL;
        notificationManager.notifyAsPackage(key.packageName,
                notificationParams.getNotificationTag(),
                notificationParams.getNotificationId(),
                notification);
    }

    private void makeNotificationDismissibleForUser(@NonNull NotificationKey key) {
        final ComputerControlNotificationParams notificationParams;
        synchronized (mActiveAgentNotificationMap) {
            notificationParams = mActiveAgentNotificationMap.remove(key);
        }
        if (notificationParams == null) {
            Slog.e(TAG,
                    "makeNotificationDismissibleForUser: Found no notification for agent package "
                            + key.packageName() + ", associationId " + key.associationId()
                            + ", userId " + key.userId());
            return;
        }

        Slog.v(TAG,
                "makeNotificationDismissibleForUser: Making notification dismissible for agent "
                        + "package " + key.packageName() + ", associationId " + key.associationId()
                        + ", userId " + key.userId());
        LocalServices.getService(NotificationManagerInternal.class)
                .removeComputerControlFlagFromNotification(key.packageName(),
                        notificationParams.getNotificationId(), key.userId());
    }

    /**
     * A bounded map that holds entries for a fixed duration. Entries are automatically
     * pruned after their time-to-live (TTL) expires.
     */
    private static final class BoundedShortLivedMap<K, V> {
        private final ArrayMap<K, Entry<V>> mMap = new ArrayMap<>();
        private final Runnable mPruneRunnable = this::pruneExpired;
        private final Handler mPruneHandler;
        private final LongSupplier mClock;
        private final int mMaxSize;
        private final long mEntryTtlMs;
        private final Object mLock = new Object();
        private boolean mEvictionScheduled = false;

        BoundedShortLivedMap(@NonNull Handler pruneHandler, @NonNull LongSupplier clock,
                int maxSize, long entryTtlMs) {
            mPruneHandler = pruneHandler;
            mClock = clock;
            mMaxSize = maxSize;
            mEntryTtlMs = entryTtlMs;
        }

        void put(@NonNull K key, @NonNull V value) {
            synchronized (mLock) {
                long expirationTimeMs = mClock.getAsLong() + mEntryTtlMs;
                mMap.put(key, new Entry<>(value, expirationTimeMs));

                // Enforce max size constraint by dropping the oldest entry
                while (mMap.size() > mMaxSize) {
                    int oldestIndex = -1;
                    long oldestTime = Long.MAX_VALUE;
                    for (int i = 0; i < mMap.size(); i++) {
                        long time = mMap.valueAt(i).expirationTimeMs();
                        if (time < oldestTime) {
                            oldestTime = time;
                            oldestIndex = i;
                        }
                    }
                    if (oldestIndex != -1) {
                        mMap.removeAt(oldestIndex);
                    }
                }

                if (!mEvictionScheduled) {
                    mEvictionScheduled = true;
                    mPruneHandler.postDelayed(mPruneRunnable, mEntryTtlMs);
                }
            }
        }

        @Nullable
        V remove(@NonNull K key) {
            synchronized (mLock) {
                Entry<V> entry = mMap.remove(key);
                return entry != null ? entry.value() : null;
            }
        }

        boolean containsKey(@NonNull K key) {
            synchronized (mLock) {
                return mMap.containsKey(key);
            }
        }

        @NonNull
        List<K> keys() {
            synchronized (mLock) {
                final int size = mMap.size();
                List<K> keys = new ArrayList<>(size);
                for (int i = 0; i < size; i++) {
                    keys.add(mMap.keyAt(i));
                }
                return keys;
            }
        }

        private void pruneExpired() {
            synchronized (mLock) {
                mEvictionScheduled = false;
                long now = mClock.getAsLong();

                // Safe to remove while iterating backward in ArrayMap
                for (int i = mMap.size() - 1; i >= 0; i--) {
                    if (mMap.valueAt(i).expirationTimeMs() <= now) {
                        mMap.removeAt(i);
                    }
                }

                if (!mMap.isEmpty()) {
                    mEvictionScheduled = true;
                    long nextExpirationTimeMs = Long.MAX_VALUE;
                    for (int i = 0; i < mMap.size(); i++) {
                        long time = mMap.valueAt(i).expirationTimeMs();
                        if (time < nextExpirationTimeMs) {
                            nextExpirationTimeMs = time;
                        }
                    }
                    mPruneHandler.postAtTime(mPruneRunnable, nextExpirationTimeMs);
                }
            }
        }

        private record Entry<T>(T value, long expirationTimeMs) {
        }
    }

    private record NotificationKey(@NonNull String packageName, int associationId, int userId) {
    }
}
