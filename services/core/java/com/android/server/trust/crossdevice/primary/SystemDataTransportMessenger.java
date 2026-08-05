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

package com.android.server.trust.crossdevice.primary;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.content.Context;
import android.util.ArraySet;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Facilitates communication between devices, including sending and receiving messages between
 * devices. Internally, it uses the {@link CompanionDeviceManager} public APIs.
  * @param <T> The message type
 */
public abstract class SystemDataTransportMessenger<T> {

    private static final String TAG = "SystemDataTransport";

    private final int mUserId;
    private final @CompanionDeviceManager.DataSyncTypes int mFlags;
    private final CompanionDeviceManager mCompanionDeviceManager;
    private final Context mContext;
    private final Executor mExecutor;
    private final int mMessageTransportId;

    @GuardedBy("mListeners")
    private final ArraySet<Listener<T>> mListeners = new ArraySet<>(0);

    @GuardedBy("this")
    private boolean mIsRegistered = false;

    private final BiConsumer<Integer, byte[]> mIncomingMessageConsumer;
    private final Consumer<List<AssociationInfo>> mTransportsChangedListener;
    private final CompanionDeviceManager.OnAssociationsChangedListener mAssociationsChangedListener;

    public interface Listener<T> {
        /** Called when associations changed. */
        void onAssociationsChanged(@NonNull List<AssociationInfo> associationInfos);

        /** Called when transports changed. */
        void onTransportsChanged(@NonNull List<AssociationInfo> associationInfos);

        /** Called when a message is received. */
        void onMessageReceived(int associationId, @NonNull T message);
    }

    public SystemDataTransportMessenger(
            @NonNull Context context,
            int messageTransportId,
            @CompanionDeviceManager.DataSyncTypes int flags) {
        mContext = Objects.requireNonNull(context);
        mUserId = context.getUserId();
        mMessageTransportId = messageTransportId;
        mFlags = flags;
        mCompanionDeviceManager = context.getSystemService(CompanionDeviceManager.class);
        mExecutor = context.getMainExecutor();

        mIncomingMessageConsumer =
                (associationId, data) ->
                        mExecutor.execute(() -> onMessageReceivedInternal(associationId, data));

        mTransportsChangedListener =
                associations ->
                        mExecutor.execute(
                                () -> {
                                    List<AssociationInfo> current =
                                            filterAssociations(associations);
                                    synchronized (mListeners) {
                                        for (Listener<T> listener : mListeners) {
                                            listener.onTransportsChanged(current);
                                        }
                                    }
                                });

        mAssociationsChangedListener =
                associations ->
                        mExecutor.execute(
                                () -> {
                                    List<AssociationInfo> current =
                                            filterAssociations(associations);
                                    synchronized (mListeners) {
                                        for (Listener<T> listener : mListeners) {
                                            listener.onAssociationsChanged(current);
                                        }
                                    }
                                });
    }

    /** Adds a listener. */
    public void addListener(@NonNull Listener<T> listener) {
        synchronized (this) {
            if (!mIsRegistered && mCompanionDeviceManager != null) {
                mCompanionDeviceManager.addOnMessageReceivedListener(
                        mExecutor, mMessageTransportId, mIncomingMessageConsumer);
                mCompanionDeviceManager.addOnTransportsChangedListener(
                        mExecutor, mTransportsChangedListener);
                mCompanionDeviceManager.addOnAssociationsChangedListener(
                        mExecutor, mAssociationsChangedListener);
                mIsRegistered = true;
            }
        }

        synchronized (mListeners) {
            mListeners.add(Objects.requireNonNull(listener));
            if (mCompanionDeviceManager != null) {
                List<AssociationInfo> allAssociations =
                        filterAssociations(mCompanionDeviceManager.getAllAssociations());
                listener.onAssociationsChanged(allAssociations);

                List<AssociationInfo> connectedTransports = getConnectedAssociations();
                listener.onTransportsChanged(connectedTransports);
            }
        }
    }

    /** Removes a listener. */
    public void removeListener(@NonNull Listener<T> listener) {
        synchronized (mListeners) {
            mListeners.remove(Objects.requireNonNull(listener));
            if (mListeners.isEmpty()) {
                synchronized (this) {
                    if (mIsRegistered && mCompanionDeviceManager != null) {
                        mCompanionDeviceManager.removeOnMessageReceivedListener(
                                mMessageTransportId, mIncomingMessageConsumer);
                        mCompanionDeviceManager.removeOnTransportsChangedListener(
                                mTransportsChangedListener);
                        mCompanionDeviceManager.removeOnAssociationsChangedListener(
                                mAssociationsChangedListener);
                        mIsRegistered = false;
                    }
                }
            }
        }
    }

    private List<AssociationInfo> filterAssociations(List<AssociationInfo> associations) {
        List<AssociationInfo> filtered = new ArrayList<>();
        if (associations == null) return filtered;
        for (AssociationInfo associationInfo : associations) {
            boolean isFeatureEnabled =
                    mFlags == 0 || (associationInfo.getSystemDataSyncFlags() & mFlags) != 0;
            boolean isAssociationAvailableToUser = associationInfo.getUserId() == mUserId;

            if (isFeatureEnabled && isAssociationAvailableToUser) {
                filtered.add(associationInfo);
            }
        }
        return filtered;
    }

    /** Gets connected associations. */
    @NonNull
    public List<AssociationInfo> getConnectedAssociations() {
        if (mCompanionDeviceManager == null) return new ArrayList<>();
        return filterAssociations(mCompanionDeviceManager.getAllAssociationsWithTransports());
    }

    /** Gets association info by id. */
    @Nullable
    public AssociationInfo getAssociationInfo(int associationId) {
        List<AssociationInfo> connectedAssociations = getConnectedAssociations();
        for (AssociationInfo associationInfo : connectedAssociations) {
            if (associationInfo.getId() == associationId) {
                return associationInfo;
            }
        }
        return null;
    }

    public enum SendMessageResult {
        SUCCESS,
        FAILURE_MESSAGE_SERIALIZATION_FAILED,
        FAILURE_ASSOCIATION_NOT_FOUND,
        FAILURE_INTERNAL_ERROR,
    }

    /** Sends message to association id. */
    public SendMessageResult sendMessage(int associationId, @NonNull T message) {
        return sendMessage(new int[] {associationId}, Objects.requireNonNull(message));
    }

    /** Sends message to association ids. */
    public SendMessageResult sendMessage(@NonNull int[] associationIds, @NonNull T message) {

        Objects.requireNonNull(associationIds);
        Objects.requireNonNull(message);

        byte[] serializedMessage;
        try {
            serializedMessage = serializeMessage(message);
        } catch (IOException e) {
            Log.e(TAG, "Failed to serialize message: " + message, e);
            recordMessageSentEventForLogging(associationIds.length, message, 1 /* failure */);
            return SendMessageResult.FAILURE_MESSAGE_SERIALIZATION_FAILED;
        }

        for (int associationId : associationIds) {
            if (getAssociationInfo(associationId) == null) {
                Log.w(TAG, "Association " + associationId + " is not connected.");
                recordMessageSentEventForLogging(associationIds.length, message, 2 /* not found */);
                return SendMessageResult.FAILURE_ASSOCIATION_NOT_FOUND;
            }
        }

        try {
            if (mCompanionDeviceManager != null) {
                mCompanionDeviceManager.sendMessage(
                        mMessageTransportId, serializedMessage, associationIds);
                recordMessageSentEventForLogging(associationIds.length, message, 0 /* success */);
                return SendMessageResult.SUCCESS;
            }
            return SendMessageResult.FAILURE_INTERNAL_ERROR;
        } catch (Exception e) {
            Log.e(TAG, "Failed to send message to associations", e);
            recordMessageSentEventForLogging(
                    associationIds.length, message, 3 /* internal error */);
            return SendMessageResult.FAILURE_INTERNAL_ERROR;
        }
    }

    /** Sends message to all connected associations. */
    public SendMessageResult sendMessage(@NonNull T message) {
        return sendMessage(
                getConnectedAssociations().stream().mapToInt(AssociationInfo::getId).toArray(),
                Objects.requireNonNull(message));
    }

    private void onMessageReceivedInternal(int associationId, byte[] data) {
        if (getAssociationInfo(associationId) == null) {
            Log.v(
                    TAG,
                    "Received message for association "
                            + associationId
                            + " which does not belong to user "
                            + mUserId
                            + ", ignoring.");
            return;
        }
        try {
            T typedMessage = deserializeMessage(data);
            recordMessageReceivedEventForLogging(typedMessage);
            synchronized (mListeners) {
                for (Listener<T> listener : mListeners) {
                    listener.onMessageReceived(associationId, typedMessage);
                }
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to parse message", e);
        }
    }

    protected abstract byte[] serializeMessage(T message) throws IOException;

    protected abstract T deserializeMessage(byte[] data) throws IOException;

    protected abstract void recordMessageSentEventForLogging(
            int targetAssociationCount, @NonNull T message, int result);

    protected abstract void recordMessageReceivedEventForLogging(@NonNull T message);
}
