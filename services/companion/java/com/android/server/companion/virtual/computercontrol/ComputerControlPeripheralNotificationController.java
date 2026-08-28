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
import android.os.IBinder;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.Slog;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoParseException;
import android.widget.Toast;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils;
import com.android.server.notification.NotificationManagerInternal;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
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
    static final long ENTRY_TTL_MS = 3600000L;
    private final CompanionDeviceManager mCompanionDeviceManager;

    private final BoundedShortLivedMap<NotificationKey, NotificationEntry>
            mPendingAgentNotificationMap;
    @GuardedBy("itself")
    private final ArrayMap<NotificationKey, NotificationEntry>
            mActiveAgentNotificationMap = new ArrayMap<>();

    private final Context mContext;
    private final IntSupplier mCallingUserIdSupplier;
    @Nullable
    private final NotificationManagerInternal mNotificationManagerInternal;

    ComputerControlPeripheralNotificationController(
            @NonNull Context context,
            @NonNull CompanionDeviceManager companionDeviceManager) {
        this(context, companionDeviceManager, BackgroundThread.getHandler(),
                SystemClock::uptimeMillis,
                () -> Binder.getCallingUserHandle().getIdentifier());
    }

    @VisibleForTesting
    ComputerControlPeripheralNotificationController(
            @NonNull Context context,
            @NonNull CompanionDeviceManager companionDeviceManager,
            @NonNull Handler handler,
            @NonNull LongSupplier clock,
            @NonNull IntSupplier callingUserIdSupplier) {
        mContext = context;
        mCompanionDeviceManager = companionDeviceManager;
        mPendingAgentNotificationMap = new BoundedShortLivedMap<>(handler, clock,
                MAX_PENDING_NOTIFICATIONS, ENTRY_TTL_MS, NotificationEntry::unlinkToDeath);
        mCallingUserIdSupplier = callingUserIdSupplier;
        mNotificationManagerInternal = LocalServices.getService(NotificationManagerInternal.class);
    }

    @Override
    public void onMessageReceived(int associationId, byte[] message) {
        Slog.v(TAG, "onMessageReceived called for associationId " + associationId);
        try {
            final ProtoInputStream proto = new ProtoInputStream(new ByteArrayInputStream(message));
            String agentPackageName = null;
            int sessionState = ComputerControlCrossDevicePayloadProto.UNKNOWN;
            int userId = UserHandle.USER_SYSTEM;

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
                    case (int) ComputerControlCrossDevicePayloadProto
                            .USER_ID:
                        userId = proto.readInt(
                                ComputerControlCrossDevicePayloadProto
                                        .USER_ID);
                        break;
                    case (int) ComputerControlCrossDevicePayloadProto
                            .VERSION:
                        // No need to read version field for now.
                        break;
                    default:
                        Slog.w(TAG, "onMessageReceived: Encountered unknown proto field");
                }
            }

            handleNotificationState(associationId, sessionState, agentPackageName, userId);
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
            makeNotificationDismissible(activeKeys.get(i));
        }

        if (activeKeys.isEmpty()) {
            Slog.i(TAG, "onAgentConnectionStopped: No computercontrol session for associationId "
                    + associationId);
            return;
        }
        showToastForDisconnection(associationId);
    }

    void setComputerControlPeripheralNotification(@NonNull UUID token,
            @NonNull ComputerControlNotificationParams params,
            @NonNull AttributionSource attributionSource,
            @NonNull IBinder clientToken) {
        Objects.requireNonNull(clientToken);
        final int userId = mCallingUserIdSupplier.getAsInt();
        final String packageName = Objects.requireNonNull(attributionSource.getPackageName(),
                "setComputerControlPeripheralNotification called with null packageName");
        if (!ComputerControlUtils.callerHasNotificationChannel(
                packageName, attributionSource.getUid(), params, mNotificationManagerInternal)) {
            throw new IllegalStateException("Notification channel does not exist");
        }
        int associationId = getAssociationIdFromToken(token);
        if (associationId == INVALID_ASSOCIATION_ID) {
            throw new IllegalArgumentException(
                    "setComputerControlPeripheralNotification called with invalid CDM device "
                            + "token");
        }

        Slog.i(TAG, "setComputerControlPeripheralNotification called by " + packageName
                + " running on user " + userId + " for association " + associationId);

        final NotificationKey key = new NotificationKey(packageName, associationId, userId);
        final IBinder.DeathRecipient deathRecipient = () -> {
            Slog.i(TAG, "Client died, clearing peripheral notification");
            mPendingAgentNotificationMap.remove(key);
            boolean isActive;
            synchronized (mActiveAgentNotificationMap) {
                isActive = mActiveAgentNotificationMap.containsKey(key);
            }
            if (isActive) {
                makeNotificationDismissible(key);
            }
        };
        final NotificationEntry entry = new NotificationEntry(params, clientToken, deathRecipient);
        mPendingAgentNotificationMap.put(key, entry);

        try {
            clientToken.linkToDeath(deathRecipient, 0);
        } catch (RemoteException e) {
            Slog.w(TAG, "Exception while calling linkToDeath for package " + packageName
                    + " for user " + userId, e);
            // As linkToDeath failed, so no point in invoking the eviction running to unlink.
            mPendingAgentNotificationMap.removeWithoutEviction(key);
        }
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

    boolean hasComputerControlPeripheralNotificationChannel(@NonNull String packageName,
            int userId, @NonNull String channelId) {
        final List<NotificationKey> pendingKeys = mPendingAgentNotificationMap.keys();
        for (int i = 0; i < pendingKeys.size(); i++) {
            final NotificationKey key = pendingKeys.get(i);
            if (key.packageName().equals(packageName) && key.userId() == userId) {
                final NotificationEntry entry = mPendingAgentNotificationMap.get(key);
                if (entryHasChannelId(entry, channelId)) {
                    return true;
                }
            }
        }

        synchronized (mActiveAgentNotificationMap) {
            for (int i = 0; i < mActiveAgentNotificationMap.size(); i++) {
                final NotificationKey key = mActiveAgentNotificationMap.keyAt(i);
                if (key.packageName().equals(packageName) && key.userId() == userId) {
                    final NotificationEntry entry = mActiveAgentNotificationMap.valueAt(i);
                    if (entryHasChannelId(entry, channelId)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void showToastForDisconnection(int associationId) {
        final AssociationInfo info = Binder.withCleanCallingIdentity(() -> {
            final List<AssociationInfo> associations =
                    mCompanionDeviceManager.getAllAssociations();
            for (int j = 0; j < associations.size(); j++) {
                if (associations.get(j).getId() == associationId) {
                    return associations.get(j);
                }
            }
            return null;
        });
        if (info == null || info.getDisplayName() == null) {
            Slog.e(TAG,
                    "showToastForDisconnection: No valid association found for "
                            + "associationId " + associationId);
            return;
        }
        final String deviceName = info.getDisplayName().toString();
        final String text = mContext.getString(
                com.android.internal.R.string.computer_control_text_disconnected,
                deviceName);
        mContext.getMainExecutor().execute(() ->
                Toast.makeText(mContext, text, Toast.LENGTH_LONG).show());
    }

    @SuppressLint("AndroidFrameworkRequiresPermission")
    private int getAssociationIdFromToken(@NonNull UUID token) {
        final AssociationInfo info =
                Binder.withCleanCallingIdentity(
                        () -> mCompanionDeviceManager.getAssociationByAssociationToken(token));
        return info != null ? info.getId() : INVALID_ASSOCIATION_ID;
    }

    private void handleNotificationState(int associationId, int sessionState,
            @Nullable String agentPackageName, int userId) {
        if (agentPackageName == null) {
            Slog.w(TAG, "handleNotificationState: Agent package name is not present in payload");
            return;
        }

        final NotificationKey key = new NotificationKey(agentPackageName, associationId, userId);
        if (sessionState == ComputerControlCrossDevicePayloadProto.CLOSED) {
            makeNotificationDismissible(key);
        } else if (sessionState == ComputerControlCrossDevicePayloadProto.ACTIVE) {
            showNotification(key);
        }
    }

    private void showNotification(@NonNull NotificationKey key) {
        NotificationEntry notificationEntry;
        synchronized (mActiveAgentNotificationMap) {
            // Use removeWithoutEviction because we are promoting this notification from pending to
            // active, and we do not want to trigger the eviction callback which unlinks the death
            // recipient.
            notificationEntry = mPendingAgentNotificationMap.removeWithoutEviction(key);
            if (notificationEntry != null) {
                // Promote this to an active notification.
                final NotificationEntry oldActive =
                        mActiveAgentNotificationMap.put(key, notificationEntry);
                if (oldActive != null) {
                    oldActive.unlinkToDeath();
                }
            } else if (mActiveAgentNotificationMap.containsKey(key)) {
                Slog.v(TAG, "showNotification: Notification is already active for agent package "
                        + key.packageName() + ", associationId " + key.associationId()
                        + ", userId " + key.userId());
                return;
            }
        }
        if (notificationEntry == null) {
            Slog.e(TAG, "showNotification: Found no notification for agent package "
                    + key.packageName() + ", associationId " + key.associationId() + ", userId "
                    + key.userId());
            return;
        }

        final ComputerControlNotificationParams notificationParams = notificationEntry.params();
        Slog.v(TAG, "showNotification: Posting notification for agent package " + key.packageName()
                + ", associationId " + key.associationId() + ", userId " + key.userId());
        final Notification notification = notificationParams.getNotification();
        final int notificationId = notificationParams.getNotificationId();
        final String notificationTag = notificationParams.getNotificationTag();
        try {
            Binder.withCleanCallingIdentity(() -> {
                final Context agentContext = mContext.createContextAsUser(
                        UserHandle.of(key.userId()), /* flags= */ 0);
                final NotificationManager notificationManager = agentContext.getSystemService(
                        NotificationManager.class);
                notification.flags |= FLAG_COMPUTER_CONTROL;
                notificationManager.notifyAsPackage(
                        key.packageName(), notificationTag, notificationId, notification);
            });
        } catch (RuntimeException e) {
            Slog.e(TAG, "showNotification: Failed to post notification for agent package "
                    + key.packageName() + " for user " + key.userId(), e);
            synchronized (mActiveAgentNotificationMap) {
                final NotificationEntry removed = mActiveAgentNotificationMap.remove(key);
                if (removed != null) {
                    removed.unlinkToDeath();
                }
            }
        }
    }

    private void makeNotificationDismissible(@NonNull NotificationKey key) {
        final NotificationEntry notificationEntry;
        synchronized (mActiveAgentNotificationMap) {
            notificationEntry = mActiveAgentNotificationMap.remove(key);
        }
        if (notificationEntry == null) {
            Slog.e(TAG,
                    "makeNotificationDismissible: Found no notification for agent package "
                            + key.packageName() + ", associationId " + key.associationId()
                            + ", userId " + key.userId());
            return;
        }

        notificationEntry.unlinkToDeath();
        final ComputerControlNotificationParams notificationParams = notificationEntry.params();

        Slog.v(TAG,
                "makeNotificationDismissible: Making notification dismissible for agent package "
                        + key.packageName() + ", associationId " + key.associationId()
                        + ", userId " + key.userId());
        if (mNotificationManagerInternal != null) {
            Binder.withCleanCallingIdentity(
                    () -> mNotificationManagerInternal.removeComputerControlFlagFromNotification(
                            key.packageName(), notificationParams.getNotificationTag(),
                            notificationParams.getNotificationId(), key.userId()));
        }
    }

    void monitor() {
        mPendingAgentNotificationMap.monitor();
        synchronized (mActiveAgentNotificationMap) { /* no-op */ }
    }

    private static boolean entryHasChannelId(
            @Nullable NotificationEntry entry, @NonNull String channelId) {
        return entry != null && Objects.equals(
                entry.params().getNotification().getChannelId(), channelId);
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
        @Nullable
        private final Consumer<V> mOnEvict;

        BoundedShortLivedMap(@NonNull Handler pruneHandler, @NonNull LongSupplier clock,
                int maxSize, long entryTtlMs, @Nullable Consumer<V> onEvict) {
            mPruneHandler = pruneHandler;
            mClock = clock;
            mMaxSize = maxSize;
            mEntryTtlMs = entryTtlMs;
            mOnEvict = onEvict;
        }

        void put(@NonNull K key, @NonNull V value) {
            final List<V> valuesForEviction = new ArrayList<>();
            synchronized (mLock) {
                final long expirationTimeMs = mClock.getAsLong() + mEntryTtlMs;
                final Entry<V> oldEntry = mMap.put(key, new Entry<>(value, expirationTimeMs));
                if (oldEntry != null) {
                    valuesForEviction.add(oldEntry.value());
                }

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
                        final Entry<V> evicted = mMap.removeAt(oldestIndex);
                        valuesForEviction.add(evicted.value());
                    }
                }

                if (!mEvictionScheduled) {
                    mEvictionScheduled = true;
                    mPruneHandler.postDelayed(mPruneRunnable, mEntryTtlMs);
                }
            }

            // Eviction must happen without holding any locks.
            evictValues(valuesForEviction);
        }

        @Nullable
        V get(@NonNull K key) {
            synchronized (mLock) {
                final Entry<V> entry = mMap.get(key);
                return entry != null ? entry.value() : null;
            }
        }

        @Nullable
        V remove(@NonNull K key) {
            V value = removeWithoutEviction(key);
            // Eviction must happen without holding any locks.
            if (value != null && mOnEvict != null) {
                mOnEvict.accept(value);
            }
            return value;
        }

        @Nullable
        V removeWithoutEviction(@NonNull K key) {
            synchronized (mLock) {
                final Entry<V> entry = mMap.remove(key);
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
                final List<K> keys = new ArrayList<>(size);
                for (int i = 0; i < size; i++) {
                    keys.add(mMap.keyAt(i));
                }
                return keys;
            }
        }

        private void pruneExpired() {
            final List<V> valuesForEviction = new ArrayList<>();
            synchronized (mLock) {
                mEvictionScheduled = false;
                final long now = mClock.getAsLong();

                // Safe to remove while iterating backward in ArrayMap
                for (int i = mMap.size() - 1; i >= 0; i--) {
                    if (mMap.valueAt(i).expirationTimeMs() <= now) {
                        final Entry<V> evicted = mMap.removeAt(i);
                        valuesForEviction.add(evicted.value());
                    }
                }

                if (!mMap.isEmpty()) {
                    mEvictionScheduled = true;
                    long nextExpirationTimeMs = Long.MAX_VALUE;
                    for (int i = 0; i < mMap.size(); i++) {
                        final long time = mMap.valueAt(i).expirationTimeMs();
                        if (time < nextExpirationTimeMs) {
                            nextExpirationTimeMs = time;
                        }
                    }
                    mPruneHandler.postAtTime(mPruneRunnable, nextExpirationTimeMs);
                }
            }

            // Eviction must happen without holding any locks.
            evictValues(valuesForEviction);
        }

        /** Invoke eviction for the given values. Must be called without holding any locks. */
        private void evictValues(@NonNull List<V> values) {
            if (mOnEvict != null) {
                for (int i = 0; i < values.size(); i++) {
                    mOnEvict.accept(values.get(i));
                }
            }
        }

        void monitor() {
            synchronized (mLock) { /* no-op */ }
        }

        private record Entry<T>(T value, long expirationTimeMs) {
        }
    }

    private record NotificationKey(@NonNull String packageName, int associationId, int userId) {
    }

    private record NotificationEntry(
            @NonNull ComputerControlNotificationParams params,
            @NonNull IBinder token,
            @NonNull IBinder.DeathRecipient deathRecipient) {

        void unlinkToDeath() {
            try {
                token.unlinkToDeath(deathRecipient, 0);
            } catch (NoSuchElementException e) {
                Slog.w(TAG, "Exception while calling unlinkToDeath", e);
            }
        }
    }
}
