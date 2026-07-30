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
import android.os.Process;
import android.util.ArraySet;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.ServiceThread;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Monitors CompanionDeviceManager events and handles sending and receiving computer control
 * payloads.
 */
@SuppressLint("AndroidFrameworkRequiresPermission")
class ComputerControlCdmMonitor {
    private static final String TAG = "ComputerControlCdmMonitor";
    private static final String SERVICE_NAME = TAG;

    private final Handler mHandler;
    @Nullable
    private final ServiceThread mHandlerThread;
    private final CompanionDeviceManager mCompanionDeviceManager;
    private final int mUserId;
    private final ArraySet<Listener> mListeners = new ArraySet<>();
    private final ArraySet<Integer> mAttachedTransports = new ArraySet<>();
    // Mapping of associationId -> pending payloads.
    // TODO(b/522271783): Add a TTL and a maximum limit of messages.
    private final SparseArray<List<byte[]>> mPendingMessages = new SparseArray<>();

    interface Listener {
        void onMessageReceived(int associationId, byte[] message);

        void onAgentConnectionStopped(int associationId);
    }

    ComputerControlCdmMonitor(
            @NonNull CompanionDeviceManager companionDeviceManager, int userId) {
        mCompanionDeviceManager = Objects.requireNonNull(companionDeviceManager);
        mUserId = userId;

        mHandlerThread = new ServiceThread(TAG, Process.THREAD_PRIORITY_FOREGROUND,
                /* allowIo= */ false);
        mHandlerThread.start();
        mHandler = new Handler(mHandlerThread.getLooper());
    }

    @VisibleForTesting
    ComputerControlCdmMonitor(@NonNull Handler handler,
            @NonNull CompanionDeviceManager companionDeviceManager,
            int userId) {
        mHandlerThread = null;
        mHandler = Objects.requireNonNull(handler);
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
    void sendPayload(int associationId, @NonNull byte[] payload) {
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
                List<byte[]> pending = mPendingMessages.get(associationId);
                if (pending == null) {
                    pending = new ArrayList<>();
                    mPendingMessages.put(associationId, pending);
                }
                pending.add(payload);
                requestTransportActivation(associationId);
            }
        });
    }

    private void updateTransports(List<AssociationInfo> associations) {
        final ArraySet<Integer> newAttachedTransports = new ArraySet<>();
        if (associations != null) {
            Slog.i(TAG, "updateTransports called for " + associations.size() + " associations");
            for (int i = 0; i < associations.size(); i++) {
                newAttachedTransports.add(associations.get(i).getId());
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
            final List<byte[]> pending = mPendingMessages.removeReturnOld(associationId);
            if (pending != null) {
                Slog.i(TAG, "Flushing " + pending.size()
                        + " pending messages for newly connected associationId: " + associationId);
                for (int j = 0; j < pending.size(); j++) {
                    mCompanionDeviceManager.sendMessage(
                            MESSAGE_ONEWAY_COMPUTER_CONTROL_CROSS_DEVICE_PAYLOAD,
                            pending.get(j), new int[]{associationId});
                }
            }
        }
    }

    private void onMessageReceivedCallback(int associationId, byte[] message) {
        Slog.v(TAG, "onMessageReceivedCallback for associationId " + associationId);
        for (int i = 0; i < mListeners.size(); i++) {
            mListeners.valueAt(i).onMessageReceived(associationId, message);
        }
    }

    private void updateAssociations(List<AssociationInfo> associationList) {
        final List<AssociationInfo> toSubscribe = new ArrayList<>();
        if (associationList != null) {
            for (int i = 0; i < associationList.size(); i++) {
                final AssociationInfo info = associationList.get(i);
                if (info != null && info.isRemoteAiAgentSupported()) {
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
                Slog.v(TAG, "Initial state of association: " + associationId + " present: "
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

    private void postIfNeeded(Runnable runnable) {
        if (Thread.currentThread() == mHandler.getLooper().getThread()) {
            runnable.run();
        } else {
            mHandler.post(runnable);
        }
    }
}
