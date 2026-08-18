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

import static android.companion.CompanionDeviceManager.MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.companion.ActionRequest;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.DeviceId;
import android.companion.DevicePresenceEvent;
import android.os.Handler;
import android.os.SystemClock;
import android.util.ArraySet;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.internal.util.ArrayUtils;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Monitors CompanionDeviceManager events and handles sending and receiving computer control
 * payloads.
 */
@SuppressLint("AndroidFrameworkRequiresPermission")
class ComputerControlCdmMonitor {
    private static final String TAG = "ComputerControlCdmMonitor";
    private static final String SERVICE_NAME = TAG;
    @VisibleForTesting
    static final int MAX_PENDING_MESSAGES = 20;
    @VisibleForTesting
    static final long MESSAGE_TTL_MS = 10000L;

    private final LongSupplier mClock;
    private final Handler mHandler;
    private final CompanionDeviceManager mCompanionDeviceManager;
    private final int mUserId;
    private final ArraySet<Listener> mListeners = new ArraySet<>();
    private final ArraySet<Integer> mAttachedTransports = new ArraySet<>();
    // Mapping of associationId -> list of pending payloads
    private final SparseArray<BoundedShortLivedQueue<byte[]>> mPendingMessages =
            new SparseArray<>();

    interface Listener {
        void onMessageReceived(int associationId, byte[] message);

        void onAgentConnectionStopped(int associationId);
    }

    ComputerControlCdmMonitor(
            @NonNull CompanionDeviceManager companionDeviceManager, int userId) {
        this(BackgroundThread.getHandler(), SystemClock::uptimeMillis, companionDeviceManager,
                userId);
    }

    @VisibleForTesting
    ComputerControlCdmMonitor(@NonNull Handler handler, @NonNull LongSupplier clock,
            @NonNull CompanionDeviceManager companionDeviceManager,
            int userId) {
        mHandler = Objects.requireNonNull(handler);
        mClock = clock;
        mCompanionDeviceManager = Objects.requireNonNull(companionDeviceManager);
        mUserId = userId;
    }

    /**
     * Adds a listener for CDM events.
     */
    void addListener(@NonNull Listener listener) {
        mHandler.post(() -> mListeners.add(listener));
    }

    /**
     * Starts listening to CDM for incoming actions and transport changes.
     */
    void start() {
        mHandler.post(() -> {
            mCompanionDeviceManager.addOnAssociationsChangedListener(mHandler::post,
                    this::updateAssociations, mUserId);
            updateAssociations(mCompanionDeviceManager.getAllAssociations(mUserId));

            mCompanionDeviceManager.addOnMessageReceivedListener(
                    mHandler::post,
                    MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD,
                    this::onMessageReceivedCallback);

            mCompanionDeviceManager.addOnTransportsChangedListener(
                    mHandler::post, this::updateTransports);
        });
    }

    /**
     * Sends an arbitrary byte payload over the CDM channel to the remote device matching deviceId.
     */
    void sendPayload(@Nullable DeviceId deviceId, @NonNull byte[] payload) {
        if (deviceId == null) {
            return;
        }
        AssociationInfo targetAssociation = mCompanionDeviceManager.getAssociationByDeviceId(
                mUserId, deviceId);

        if (targetAssociation == null) {
            Slog.w(TAG, "No companion association found for remote device: " + deviceId);
            return;
        }

        sendPayload(targetAssociation.getId(), payload);
    }

    /**
     * Sends an arbitrary byte payload over the CDM channel to the given association.
     */
    private void sendPayload(int associationId, @NonNull byte[] payload) {
        postIfNeeded(() -> {
            final boolean transportReady = mAttachedTransports.contains(associationId)
                    || mCompanionDeviceManager.isSystemDataTransportAttached(associationId);

            if (transportReady) {
                Slog.v(TAG, "Sending payload for associationId " + associationId);
                mCompanionDeviceManager.sendMessage(
                        MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD,
                        payload, new int[]{associationId});
            } else {
                Slog.d(TAG,
                        "Queuing payload - no system transport for associationId " + associationId);
                BoundedShortLivedQueue<byte[]> queue = mPendingMessages.get(associationId);
                if (queue == null) {
                    queue = new BoundedShortLivedQueue<>(mHandler, mClock,
                            MAX_PENDING_MESSAGES, MESSAGE_TTL_MS);
                    mPendingMessages.put(associationId, queue);
                }
                queue.add(payload);
                requestTransportActivation(associationId);
            }
        });
    }

    private void updateTransports(List<AssociationInfo> associations) {
        final ArraySet<Integer> newAttachedTransports = new ArraySet<>();
        if (associations != null) {
            Slog.i(TAG, "updateTransports called for " + associations.size() + " associations");
            for (int i = 0; i < associations.size(); i++) {
                final AssociationInfo info = associations.get(i);
                if (isCrossDeviceAgent(info)) {
                    newAttachedTransports.add(info.getId());
                }
            }
        }

        final List<Integer> newlyAttached = new ArrayList<>();
        for (int i = 0; i < newAttachedTransports.size(); i++) {
            final int id = newAttachedTransports.valueAt(i);
            if (!mAttachedTransports.contains(id)) {
                newlyAttached.add(id);
            }
        }

        mAttachedTransports.clear();
        mAttachedTransports.addAll(newAttachedTransports);

        // Flush pending messages
        for (int i = 0; i < newlyAttached.size(); i++) {
            final int associationId = newlyAttached.get(i);
            final BoundedShortLivedQueue<byte[]> queue =
                    mPendingMessages.removeReturnOld(associationId);
            if (queue != null) {
                List<byte[]> validMessages = queue.flushAllValid();
                Slog.i(TAG, "Flushing " + validMessages.size()
                        + " pending messages for newly connected associationId: " + associationId);
                for (int j = 0; j < validMessages.size(); j++) {
                    mCompanionDeviceManager.sendMessage(
                            MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD,
                            validMessages.get(j), new int[]{associationId});
                }
            }
        }
    }

    private void onMessageReceivedCallback(int associationId, byte[] message) {
        Slog.v(TAG, "onMessageReceivedCallback for associationId " + associationId);

        boolean isAgent = false;
        final List<AssociationInfo> associations =
                mCompanionDeviceManager.getAllAssociations(mUserId);
        if (associations != null) {
            for (int i = 0; i < associations.size(); i++) {
                final AssociationInfo info = associations.get(i);
                if (info.getId() == associationId) {
                    isAgent = isCrossDeviceAgent(info);
                    break;
                }
            }
        }

        if (!isAgent) {
            Slog.w(TAG, "Received message from non-agent association: " + associationId);
            return;
        }

        for (int i = 0; i < mListeners.size(); i++) {
            mListeners.valueAt(i).onMessageReceived(associationId, message);
        }
    }

    private void updateAssociations(List<AssociationInfo> associationList) {
        final List<AssociationInfo> toSubscribe = new ArrayList<>();
        if (associationList != null) {
            for (int i = 0; i < associationList.size(); i++) {
                final AssociationInfo info = associationList.get(i);
                if (isCrossDeviceAgent(info)) {
                    toSubscribe.add(info);
                }
            }
        }

        Slog.v(TAG, "updateAssociations: Agent associations count is " + toSubscribe.size());

        if (!toSubscribe.isEmpty()) {
            int[] associationIds = new int[toSubscribe.size()];
            for (int i = 0; i < toSubscribe.size(); i++) {
                associationIds[i] = toSubscribe.get(i).getId();
            }
            mCompanionDeviceManager.setOnDevicePresenceEventListener(associationIds,
                    SERVICE_NAME, mHandler::post, this::handlePresenceEvent);

            for (int i = 0; i < toSubscribe.size(); i++) {
                final int associationId = associationIds[i];
                final boolean present = mCompanionDeviceManager.isDevicePresent(associationId);
                Slog.v(TAG, "Initial state of association: " + associationId + " device present: "
                        + present);
                if (present) {
                    handlePresenceEvent(new DevicePresenceEvent.Builder()
                            .setAssociationId(associationId)
                            .setEvent(DevicePresenceEvent.EVENT_BT_CONNECTED)
                            .build());
                }
            }
        } else {
            mCompanionDeviceManager.removeOnDevicePresenceEventListener(SERVICE_NAME);
        }
    }

    private void handlePresenceEvent(DevicePresenceEvent event) {
        Slog.v(TAG, "handlePresenceEvent: " + event);

        switch (event.getEvent()) {
            case DevicePresenceEvent.EVENT_BT_CONNECTED ->
                    onConnected(event.getAssociationId());
            case DevicePresenceEvent.EVENT_BT_DISCONNECTED,
                 DevicePresenceEvent.EVENT_ASSOCIATION_REMOVED ->
                    onDisconnected(event.getAssociationId());
        }
    }

    private void onConnected(int associationId) {
        Slog.v(TAG, "onConnected: " + associationId);
        requestTransportActivation(associationId);
    }

    private void onDisconnected(int associationId) {
        final BoundedShortLivedQueue<byte[]> queue =
                mPendingMessages.removeReturnOld(associationId);
        if (queue != null) {
            queue.destroy();
        }
        Slog.v(TAG, "onDisconnected: " + associationId);
        requestTransportDeactivation(associationId);

        for (int i = 0; i < mListeners.size(); i++) {
            mListeners.valueAt(i).onAgentConnectionStopped(associationId);
        }
    }

    private void requestTransportActivation(int associationId) {
        Slog.i(TAG, "Requesting transport activation for associationId " + associationId);
        final ActionRequest request = new ActionRequest.Builder(
                ActionRequest.REQUEST_TRANSPORT, ActionRequest.OP_ACTIVATE).build();
        mCompanionDeviceManager.requestAction(request, SERVICE_NAME, new int[]{associationId});
    }

    private void requestTransportDeactivation(int associationId) {
        Slog.v(TAG, "Requesting transport deactivation for associationId " + associationId);
        final ActionRequest request = new ActionRequest.Builder(
                ActionRequest.REQUEST_TRANSPORT, ActionRequest.OP_DEACTIVATE).build();
        mCompanionDeviceManager.requestAction(request, SERVICE_NAME, new int[]{associationId});
    }

    private void postIfNeeded(@NonNull Runnable runnable) {
        if (Thread.currentThread() == mHandler.getLooper().getThread()) {
            runnable.run();
        } else {
            mHandler.post(runnable);
        }
    }

    private boolean isCrossDeviceAgent(@NonNull AssociationInfo association) {
        return association != null
                && association.isTrusted()
                && ArrayUtils.contains(
                        association.getTrustTypes(),
                        CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION);
    }

    /**
     * A bounded queue that holds entries for a fixed duration. Entries are automatically
     * pruned after their time-to-live (TTL) expires. This queue is NOT thread-safe and calls must
     * be made from the {@link Handler} passed in the constructor.
     */
    private static final class BoundedShortLivedQueue<T> {
        private final ArrayDeque<Entry<T>> mQueue = new ArrayDeque<>();
        private final Runnable mPruneRunnable = this::pruneExpired;
        private final Handler mHandler;
        private final LongSupplier mClock;
        private final int mMaxSize;
        private final long mEntryTtlMs;
        private boolean mEvictionScheduled = false;

        BoundedShortLivedQueue(@NonNull Handler handler, @NonNull LongSupplier clock,
                int maxSize, long entryTtlMs) {
            mHandler = handler;
            mClock = clock;
            mMaxSize = maxSize;
            mEntryTtlMs = entryTtlMs;
        }

        void add(@NonNull T value) {
            long expirationTimeMs = mClock.getAsLong() + mEntryTtlMs;
            mQueue.addLast(new Entry<>(value, expirationTimeMs));

            // 1. Enforce maximum size (Least recently added / oldest is at the front)
            while (mQueue.size() > mMaxSize) {
                mQueue.removeFirst();
            }

            // 2. Active Eviction: Post a task to prune it when it expires
            if (!mEvictionScheduled) {
                mEvictionScheduled = true;
                mHandler.postDelayed(mPruneRunnable, mEntryTtlMs);
            }
        }

        private void pruneExpired() {
            mEvictionScheduled = false;
            long now = mClock.getAsLong();
            while (!mQueue.isEmpty() && mQueue.peekFirst().expirationTimeMs <= now) {
                mQueue.removeFirst();
            }
            if (!mQueue.isEmpty()) {
                mEvictionScheduled = true;
                mHandler.postAtTime(mPruneRunnable, mQueue.peekFirst().expirationTimeMs);
            }
        }

        @NonNull
        List<T> flushAllValid() {
            pruneExpired();
            List<T> valid = new ArrayList<>();
            while (!mQueue.isEmpty()) {
                valid.add(mQueue.removeFirst().value);
            }
            cancelEviction();
            return valid;
        }

        void destroy() {
            cancelEviction();
            mQueue.clear();
        }

        private void cancelEviction() {
            if (mEvictionScheduled) {
                mHandler.removeCallbacks(mPruneRunnable);
                mEvictionScheduled = false;
            }
        }

        private record Entry<T>(T value, long expirationTimeMs) {
        }
    }
}
