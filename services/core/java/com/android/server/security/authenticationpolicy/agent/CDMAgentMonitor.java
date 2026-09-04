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

package com.android.server.security.authenticationpolicy.agent;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.companion.ActionRequest;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.DeviceId;
import android.companion.DevicePresenceEvent;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Slog;

import android.os.RemoteException;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import com.android.internal.os.BackgroundThread;
import com.android.internal.util.ArrayUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * This class is a helper utility for subscribing to CDM events for connected devices.
 *
 * It will search for connected devices that are able & authorized by CDM to perform
 * automated actions on behalf of the user and notify callers when their connection status changes.
 */
@Hide
@SuppressLint("MissingPermission")
public class CDMAgentMonitor {

    private static final String TAG = "CDMAgentMonitor";
    private final String mServiceName;

    private final Handler mHandler;
    private final CompanionDeviceManager mDeviceManager;
    private final int mUserId;
    private Listener mListener;

    private final Set<Integer> mAttachedTransports = new HashSet<>();
    private final Map<Integer, PresenceInfo> mPresentAssociations = new HashMap<>();
    private final Map<Integer, List<byte[]>> mPendingMessages = new ConcurrentHashMap<>();

    /** Callbacks for lifecycle events for connected agents. */
    interface Listener {
        /** Called once when an authorized agent first connects to this device. */
        void onAgentConnectionStarted(int associationId);

        /**
         * Called once when an authorized agent disconnects after
         * {@link #onAgentConnectionStarted(int)}.
         */
        void onAgentConnectionStopped(int associationId);

        /** Called once when a cross-device payload is received from a remote device. */
        void onMessageReceived(int associationId, byte[] message);
    }

    private final CompanionDeviceManager.OnAssociationsChangedListener mAssociationListener =
            this::updateAssociations;

    /**
     * Creates a new connect list by subscribing to CDM events. Call {@link #start()} to being
     * receiving events and {@link #stop()} to stop subscribing.
     *
     * @param handler                Handler for all listener callbacks & CDM events
     * @param userId                 user id
     * @param companionDeviceManager companion device manager for subscribing to connected agents
     * @param listener               callbacks for agent lifecycle and message events
     */
    CDMAgentMonitor(@NonNull Handler handler,
            @UserIdInt int userId,
            @NonNull CompanionDeviceManager companionDeviceManager,
            @NonNull Listener listener) {
        mHandler = Objects.requireNonNull(handler, "Handler cannot be null");
        mUserId = userId;
        mServiceName = TAG + "_" + mUserId;
        mDeviceManager = Objects.requireNonNull(companionDeviceManager,
                "CompanionDeviceManager cannot be null");
        mListener = Objects.requireNonNull(listener, "Listener cannot be null");
    }

    /**
     * Start monitoring for connections.
     *
     * Do not call this method more than once. Create a new instance of the class instead.
     */
    public void start() {
        mHandler.post(() -> {
            if (mListener != null) {
                Slog.d(TAG, "Start monitoring");

                mDeviceManager.addOnAssociationsChangedListener(mHandler::post,
                        mAssociationListener, mUserId);
                mAssociationListener.onAssociationsChanged(
                        mDeviceManager.getAllAssociations(mUserId));

                mDeviceManager.addOnMessageReceivedListener(
                        mHandler::post,
                        CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION,
                        this::onMessageReceivedCallback);

                mDeviceManager.addOnTransportsChangedListener(
                        mHandler::post, this::updateTransports);
            }
        });
    }

    /**
     * Stop monitoring for connections and release all CDM resources.
     *
     * Do not call this method more than once. Create a new instance of the class instead.
     */
    public void stop() {
        mHandler.post(() -> {
            if (mListener != null) {
                Slog.d(TAG, "Stop monitoring");

                mDeviceManager.removeOnAssociationsChangedListener(mAssociationListener);
                mDeviceManager.removeOnMessageReceivedListener(
                        CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION,
                        this::onMessageReceivedCallback);
                mDeviceManager.removeOnTransportsChangedListener(this::updateTransports);

                mPendingMessages.clear();
                mAttachedTransports.clear();
                mPresentAssociations.clear();

                updateAssociations(List.of());
                mListener = null;
            }
        });
    }

    /**
     * Retrieves the AssociationInfo associated with the given associationToken, or throws
     * CrossDeviceAuthenticationException if a valid & trusted association is not found.
     */
    @NonNull
    public AssociationInfo getAssociationByAssociationTokenOrThrow(@NonNull UUID associationToken)
            throws CrossDeviceAuthenticationException {
        final AssociationInfo associationInfo =
                mDeviceManager.getAssociationByAssociationToken(mUserId, associationToken);

        enforceCrossDeviceAgent(associationInfo);

        return associationInfo;
    }

    /**
     * Sends a cross-device payload to the remote device associated with the given associationInfo,
     * queuing if transport is detached.
     */
    public void sendInitiateAuthMessage(
            @NonNull AssociationInfo associationInfo, @NonNull byte[] payload)
            throws CrossDeviceAuthenticationException {
        Slog.v(TAG, "sendInitiateAuthMessage");

        enforceCrossDeviceAgent(associationInfo);
        sendPayloadOrQueueTransport(associationInfo.getId(), payload);
    }

    /**
     * Sends a cross-device payload to the remote device associated with deviceId, queuing if
     * transport is detached.
     */
    public void sendInitiateAuthMessage(@NonNull DeviceId deviceId, @NonNull byte[] payload)
            throws CrossDeviceAuthenticationException {
        Slog.v(TAG, "sendInitiateAuthMessage");

        final AssociationInfo association =
                mDeviceManager.getAssociationByDeviceId(mUserId, deviceId);
        enforceCrossDeviceAgent(association);
        sendPayloadOrQueueTransport(association.getId(), payload);
    }

    /**
     * Sends a cross-device payload to the remote device associated with the given associationId,
     * queuing if transport is detached.
     */
    public void sendInitiateAuthMessage(int associationId, @NonNull byte[] payload)
            throws CrossDeviceAuthenticationException {
        Slog.v(TAG, "sendInitiateAuthMessage: assocId=" + associationId);

        final AssociationInfo association = getAssociationById(associationId);
        enforceCrossDeviceAgent(association);
        sendPayloadOrQueueTransport(associationId, payload);
    }

    /**
     * Returns the DeviceId for the given associationId.
     *
     * If the association is not found, a fallback DeviceId is created using the associationId.
     */
    public DeviceId getDeviceIdForAssociation(int associationId) {
        final List<AssociationInfo> associations =
                mDeviceManager.getAllAssociations(mUserId);
        for (AssociationInfo association : associations) {
            if (association.getId() == associationId) {
                final DeviceId deviceId = association.getDeviceId();
                if (deviceId != null) {
                    return deviceId;
                }
                Slog.w(TAG, "Association found but DeviceId is null for id: " + associationId);
                break;
            }
        }

        Slog.w(TAG, "Failed to lookup device ID for association " + associationId);
        return new DeviceId.Builder()
                .setCustomId(String.valueOf(associationId))
                .build();
    }

    private void sendPayloadOrQueueTransport(int associationId, @NonNull byte[] payload) {
        postIfNeeded(() -> {
            final boolean transportReady = mAttachedTransports.contains(associationId)
                    || mDeviceManager.isSystemDataTransportAttached(associationId);

            if (transportReady) {
                mDeviceManager.sendMessage(
                        CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION,
                        payload, new int[] { associationId });
            } else {
                Slog.d(TAG, "Queuing - no system transport for associationId: " + associationId);
                mPendingMessages.computeIfAbsent(
                        associationId, k -> new ArrayList<>()).add(payload);
                requestTransportActivation(associationId);
            }
        });
    }

    private void requestTransportActivation(int associationId) {
        Slog.i(TAG, "Requesting transport activation for associationId: " + associationId);
        final ActionRequest request = new ActionRequest.Builder(
                ActionRequest.REQUEST_TRANSPORT, ActionRequest.OP_ACTIVATE).build();
        mDeviceManager.requestAction(request, mServiceName, new int[] { associationId });
    }

    private void requestTransportDeactivation(int associationId) {
        Slog.i(TAG, "Requesting transport deactivation for associationId: " + associationId);
        final ActionRequest request = new ActionRequest.Builder(
                ActionRequest.REQUEST_TRANSPORT, ActionRequest.OP_DEACTIVATE).build();
        mDeviceManager.requestAction(request, mServiceName, new int[] { associationId });
    }

    private void updateTransports(List<AssociationInfo> associations) {
        final Set<Integer> newAttachedTransports = new HashSet<>();
        for (AssociationInfo info : associations) {
            newAttachedTransports.add(info.getId());
        }

        final List<Integer> newlyAttached = new ArrayList<>();
        for (int id : newAttachedTransports) {
            if (!mAttachedTransports.contains(id)) {
                newlyAttached.add(id);
            }
        }
        mAttachedTransports.clear();
        mAttachedTransports.addAll(newAttachedTransports);

        // flush pending messages
        for (int associationId : newlyAttached) {
            final List<byte[]> pending = mPendingMessages.remove(associationId);
            if (pending != null) {
                Slog.i(TAG, "Flushing " + pending.size()
                        + " pending messages for newly connected associationId: " + associationId);
                for (byte[] payload : pending) {
                    final int msgType = CompanionDeviceManager
                            .MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION;
                    mDeviceManager.sendMessage(msgType, payload, new int[] { associationId });
                }
            }
        }
    }

    private void onMessageReceivedCallback(int associationId, byte[] message) {
        Slog.v(TAG, "onMessageReceivedCallback: " + associationId);

        final AssociationInfo association = getAssociationById(associationId);
        if (!isCrossDeviceAgent(association)) {
            Slog.w(TAG, "Ignoring received message for non-trusted association: " + associationId);
            return;
        }

        if (mListener != null) {
            mListener.onMessageReceived(associationId, message);
        }
    }

    private void updateAssociations(List<AssociationInfo> associationList) {
        final var toSubscribe = associationList.stream()
                .filter(this::isCrossDeviceAgent)
                .toList();

        Slog.d(TAG, "Associations for user: " + mUserId + " count: " + toSubscribe.size());

        final int[] subscribedIds = toSubscribe.stream()
                .mapToInt(AssociationInfo::getId)
                .toArray();

        // remove any associations that are no longer subscribed
        for (int id : new HashSet<>(mPresentAssociations.keySet())) {
            if (!ArrayUtils.contains(subscribedIds, id)) {
                updatePresenceInfo(id, PresenceInfo.EMPTY);
            }
        }

        // subscribe to all associations
        if (subscribedIds.length > 0) {
            for (AssociationInfo x : toSubscribe) {
                final PresenceInfo startingInfo =
                        PresenceInfo.fromAssociation(x, mDeviceManager);
                Slog.d(TAG, "Initial state of association: " + x.getId()
                        + " presence: " + startingInfo);
                updatePresenceInfo(x.getId(), startingInfo);
            }
            mDeviceManager.setOnDevicePresenceEventListener(
                    subscribedIds, mServiceName, mHandler::post, this::handlePresenceEvent);
        } else {
            mDeviceManager.removeOnDevicePresenceEventListener(mServiceName);
        }
    }

    private void handlePresenceEvent(DevicePresenceEvent event) {
        Slog.d(TAG, "handlePresenceEvent: " + event);

        final int associationId = event.getAssociationId();
        final PresenceInfo currentInfo =
                mPresentAssociations.getOrDefault(associationId, PresenceInfo.EMPTY);

        switch (event.getEvent()) {
            case DevicePresenceEvent.EVENT_BT_CONNECTED ->
                updatePresenceInfo(associationId, currentInfo.withBtConnected(true));
            case DevicePresenceEvent.EVENT_BT_DISCONNECTED ->
                updatePresenceInfo(associationId, currentInfo.withBtConnected(false));
            case DevicePresenceEvent.EVENT_BLE_APPEARED ->
                updatePresenceInfo(associationId, currentInfo.withBleNearby(true));
            case DevicePresenceEvent.EVENT_BLE_DISAPPEARED ->
                updatePresenceInfo(associationId, currentInfo.withBleNearby(false));
            case DevicePresenceEvent.EVENT_SELF_MANAGED_APPEARED ->
                updatePresenceInfo(associationId, currentInfo.withSelfManaged(true));
            case DevicePresenceEvent.EVENT_SELF_MANAGED_DISAPPEARED ->
                updatePresenceInfo(associationId, currentInfo.withSelfManaged(false));
            case DevicePresenceEvent.EVENT_ASSOCIATION_REMOVED ->
                updatePresenceInfo(associationId, PresenceInfo.EMPTY);
            default -> Slog.v(TAG, "Unhandled presence event: " + event.getEvent());
        }
    }

    private void updatePresenceInfo(int associationId, @NonNull PresenceInfo newInfo) {
        final PresenceInfo oldInfo =
                mPresentAssociations.getOrDefault(associationId, PresenceInfo.EMPTY);

        if (newInfo.isPresent()) {
            mPresentAssociations.put(associationId, newInfo);
        } else {
            mPresentAssociations.remove(associationId);
        }

        final boolean wasPresent = oldInfo.isPresent();
        final boolean isPresent = newInfo.isPresent();

        if (!wasPresent && isPresent) {
            onConnected(associationId);
        } else if (wasPresent && !isPresent) {
            onDisconnected(associationId);
        }
    }

    private void onConnected(int associationId) {
        Slog.v(TAG, "onConnected: " + associationId);

        final AssociationInfo association = getAssociationById(associationId);
        if (association != null) {
            requestTransportActivation(associationId);
        } else {
            Slog.w(TAG, "onConnected: No association found for ID: " + associationId);
        }

        if (mListener != null) {
            mListener.onAgentConnectionStarted(associationId);
        }
    }

    private void onDisconnected(int associationId) {
        Slog.v(TAG, "onDisconnected: " + associationId);

        requestTransportDeactivation(associationId);

        if (mListener != null) {
            mListener.onAgentConnectionStopped(associationId);
        }
    }

    private AssociationInfo getAssociationById(int associationId) {
        for (AssociationInfo info : mDeviceManager.getAllAssociations(mUserId)) {
            if (info.getId() == associationId) {
                return info;
            }
        }
        return null;
    }

    private void enforceCrossDeviceAgent(AssociationInfo associationInfo)
            throws CrossDeviceAuthenticationException {
        if (associationInfo == null || !isCrossDeviceAgent(associationInfo)) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED,
                    "Association is missing or not trusted for cross-device agent use");
        }
    }

    private boolean isCrossDeviceAgent(AssociationInfo association) {
        return (association != null)
                && association.isTrusted()
                && ArrayUtils.contains(association.getTrustTypes(),
                        CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION);
    }

    private void postIfNeeded(@NonNull Runnable runnable) {
        if (Looper.myLooper() == mHandler.getLooper()) {
            runnable.run();
        } else {
            mHandler.post(runnable);
        }
    }

    /** Represents the aggregated presence state of an association. */
    private static class PresenceInfo {
        private final boolean mIsBleNearby;
        private final boolean mIsBtConnected;
        private final boolean mIsSelfManaged;

        /** An empty {@link PresenceInfo} with all presence states set to {@code false}. */
        public static final PresenceInfo EMPTY = new PresenceInfo(false, false, false);

        /** Creates a {@link PresenceInfo} with the current presence state of the association. */
        public static PresenceInfo fromAssociation(
                @NonNull AssociationInfo association,
                @NonNull CompanionDeviceManager companionDeviceManager) {
            final int id = association.getId();
            return new PresenceInfo(
                    companionDeviceManager.isDevicePresent(
                            id, CompanionDeviceManager.PROTOCOL_BLE),
                    companionDeviceManager.isDevicePresent(
                            id, CompanionDeviceManager.PROTOCOL_BT),
                    companionDeviceManager.isDevicePresent(
                            id, CompanionDeviceManager.PROTOCOL_SELF_MANAGED_APPEARED));
        }

        private PresenceInfo(boolean isBleNearby, boolean isBtConnected, boolean isSelfManaged) {
            mIsBleNearby = isBleNearby;
            mIsBtConnected = isBtConnected;
            mIsSelfManaged = isSelfManaged;
        }

        /** Returns whether the association is present based on any of the presence protocols. */
        public boolean isPresent() {
            return mIsBleNearby || mIsBtConnected || mIsSelfManaged;
        }

        /** Returns a {@link PresenceInfo} with the BLE presence state updated. */
        public PresenceInfo withBleNearby(boolean isBleNearby) {
            return new PresenceInfo(isBleNearby, mIsBtConnected, mIsSelfManaged);
        }

        /** Returns a {@link PresenceInfo} with the BT presence state updated. */
        public PresenceInfo withBtConnected(boolean isBtConnected) {
            return new PresenceInfo(mIsBleNearby, isBtConnected, mIsSelfManaged);
        }

        /** Returns a {@link PresenceInfo} with the self-managed presence state updated. */
        public PresenceInfo withSelfManaged(boolean isSelfManaged) {
            return new PresenceInfo(mIsBleNearby, mIsBtConnected, isSelfManaged);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PresenceInfo that)) return false;
            return mIsBleNearby == that.mIsBleNearby
                    && mIsBtConnected == that.mIsBtConnected
                    && mIsSelfManaged == that.mIsSelfManaged;
        }

        @Override
        public int hashCode() {
            return Objects.hash(mIsBleNearby, mIsBtConnected, mIsSelfManaged);
        }

        @Override
        public String toString() {
            return "PresenceInfo{"
                    + "mIsBleNearby=" + mIsBleNearby
                    + ", mIsBtConnected=" + mIsBtConnected
                    + ", mIsSelfManaged=" + mIsSelfManaged
                    + "}";
        }
    }
}
