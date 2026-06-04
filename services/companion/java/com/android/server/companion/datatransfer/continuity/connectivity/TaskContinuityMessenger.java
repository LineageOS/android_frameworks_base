/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.companion.datatransfer.continuity.connectivity;

import static android.companion.CompanionDeviceManager.MESSAGE_ONEWAY_TASK_CONTINUITY;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.content.Context;
import android.content.pm.PackageManagerInternal;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.util.FrameworkStatsLog;
import com.android.server.LocalServices;
import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Facilitates communication between devices, including sending and receiving messages between
 * devices. Internally, it uses the {@link CompanionDeviceManager} to send and receive messages.
 */
public class TaskContinuityMessenger {

    private static final String TAG = TaskContinuityMessenger.class.getSimpleName();

    private final int mUserId;
    private final Context mContext;

    private final @CompanionDeviceManager.DataSyncTypes int mFlags;

    @GuardedBy("mListeners")
    private final ArraySet<Listener> mListeners = new ArraySet<>(0);

    @GuardedBy("this")
    private final ArrayMap<Integer, AssociationInfo> mConnectedAssociations = new ArrayMap<>(0);

    @GuardedBy("this")
    private boolean mIsRegistered = false;

    private final BiConsumer<Integer, byte[]> mIncomingMessageConsumer = this::onMessageReceived;

    private final Consumer<List<AssociationInfo>> mTransportsChangedListener =
            this::checkIfTransportsChanged;

    private final CompanionDeviceManager.OnAssociationsChangedListener
            mAssociationsChangedListener = this::checkIfTransportsChanged;

    public interface Listener {
        void onAssociationConnected(@NonNull AssociationInfo associationInfo);

        void onAssociationDisconnected(int associationId);

        void onMessageReceived(int associationId, @NonNull TaskContinuityMessage message);
    }

    public TaskContinuityMessenger(
            int userId, @NonNull Context context, @CompanionDeviceManager.DataSyncTypes int flags) {
        mUserId = userId;
        mContext = Objects.requireNonNull(context);
        mFlags = flags;
    }

    public void addListener(@NonNull Listener listener) {
        synchronized (this) {
            CompanionDeviceManager companionDeviceManager =
                    (CompanionDeviceManager)
                            mContext.getSystemService(Context.COMPANION_DEVICE_SERVICE);
            if (!mIsRegistered) {
                companionDeviceManager.addOnMessageReceivedListener(
                        mContext.getMainExecutor(),
                        MESSAGE_ONEWAY_TASK_CONTINUITY,
                        mIncomingMessageConsumer);
                companionDeviceManager.addOnTransportsChangedListener(
                        mContext.getMainExecutor(), mTransportsChangedListener);
                companionDeviceManager.addOnAssociationsChangedListener(
                        mContext.getMainExecutor(), mAssociationsChangedListener);
                mIsRegistered = true;
            }
        }

        synchronized (mListeners) {
            mListeners.add(Objects.requireNonNull(listener));
        }
    }

    public void removeListener(@NonNull Listener listener) {
        synchronized (this) {
            synchronized (mListeners) {
                mListeners.remove(Objects.requireNonNull(listener));
                if (mListeners.isEmpty()) {
                    CompanionDeviceManager companionDeviceManager =
                            (CompanionDeviceManager)
                                    mContext.getSystemService(Context.COMPANION_DEVICE_SERVICE);
                    if (mIsRegistered) {
                        companionDeviceManager.removeOnMessageReceivedListener(
                                MESSAGE_ONEWAY_TASK_CONTINUITY, mIncomingMessageConsumer);
                        companionDeviceManager.removeOnTransportsChangedListener(
                                mTransportsChangedListener);
                        companionDeviceManager.removeOnAssociationsChangedListener(
                                mAssociationsChangedListener);
                        mIsRegistered = false;
                    }
                }
            }
        }
    }

    @NonNull
    public List<AssociationInfo> getConnectedAssociations() {
        CompanionDeviceManager companionDeviceManager =
                (CompanionDeviceManager)
                        mContext.getSystemService(Context.COMPANION_DEVICE_SERVICE);
        List<AssociationInfo> associationsWithTransports =
                companionDeviceManager.getAllAssociationsWithTransports();
        List<AssociationInfo> connectedAssociations = new ArrayList<>();
        for (AssociationInfo associationInfo : associationsWithTransports) {
            boolean isFeatureEnabled = (associationInfo.getSystemDataSyncFlags() & mFlags) != 0;

            boolean isAssociationAvailableToUser =
                    LocalServices.getService(PackageManagerInternal.class)
                                    .getPackageUid(associationInfo.getPackageName(), 0, mUserId)
                            >= 0;

            if (isFeatureEnabled && isAssociationAvailableToUser) {
                connectedAssociations.add(associationInfo);
            }
        }

        return connectedAssociations;
    }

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

    public SendMessageResult sendMessage(
            int associationId, @NonNull TaskContinuityMessage message) {
        return sendMessage(new int[] {associationId}, Objects.requireNonNull(message));
    }

    public SendMessageResult sendMessage(
            @NonNull int[] associationIds, @NonNull TaskContinuityMessage message) {

        Objects.requireNonNull(associationIds);
        Objects.requireNonNull(message);

        Slog.i(TAG, "Sending message to " + associationIds.length + " associations.");
        byte[] serializedMessage;
        try {
            serializedMessage = Proto.toBytes(message);
        } catch (IOException e) {
            Slog.e(TAG, "Failed to serialize message: " + message, e);
            recordMessageSentEventForLogging(
                    associationIds.length,
                    message,
                    FrameworkStatsLog
                            .TASK_CONTINUITY_MESSAGE_SENT__RESULT__TASK_CONTINUITY_MESSAGE_SENT_RESULT_FAILURE_MESSAGE_SERIALIZATION_FAILED);
            return SendMessageResult.FAILURE_MESSAGE_SERIALIZATION_FAILED;
        }

        for (int associationId : associationIds) {
            if (getAssociationInfo(associationId) == null) {
                Slog.w(TAG, "Association " + associationId + " is not connected.");
                recordMessageSentEventForLogging(
                        associationIds.length,
                        message,
                        FrameworkStatsLog
                                .TASK_CONTINUITY_MESSAGE_SENT__RESULT__TASK_CONTINUITY_MESSAGE_SENT_RESULT_FAILURE_ASSOCIATION_NOT_FOUND);
                return SendMessageResult.FAILURE_ASSOCIATION_NOT_FOUND;
            }
        }

        CompanionDeviceManager companionDeviceManager =
                (CompanionDeviceManager)
                        mContext.getSystemService(Context.COMPANION_DEVICE_SERVICE);
        try {
            companionDeviceManager.sendMessage(
                    CompanionDeviceManager.MESSAGE_ONEWAY_TASK_CONTINUITY,
                    serializedMessage,
                    associationIds);
            Slog.i(TAG, "Sending message to " + associationIds.length + " associations.");
            recordMessageSentEventForLogging(
                    associationIds.length,
                    message,
                    FrameworkStatsLog
                            .TASK_CONTINUITY_MESSAGE_SENT__RESULT__TASK_CONTINUITY_MESSAGE_SENT_RESULT_SUCCESS);
            return SendMessageResult.SUCCESS;
        } catch (Exception e) {
            Slog.e(TAG, "Failed to send message to associations", e);
            recordMessageSentEventForLogging(
                    associationIds.length,
                    message,
                    FrameworkStatsLog
                            .TASK_CONTINUITY_MESSAGE_SENT__RESULT__TASK_CONTINUITY_MESSAGE_SENT_RESULT_FAILURE_INTERNAL_ERROR);
            return SendMessageResult.FAILURE_INTERNAL_ERROR;
        }
    }

    public SendMessageResult sendMessage(@NonNull TaskContinuityMessage message) {
        int[] connectedAssociations;
        synchronized (this) {
            connectedAssociations = new int[mConnectedAssociations.size()];
            for (int i = 0; i < mConnectedAssociations.size(); i++) {
                connectedAssociations[i] = mConnectedAssociations.keyAt(i);
            }
        }

        return sendMessage(connectedAssociations, Objects.requireNonNull(message));
    }

    private void checkIfTransportsChanged(List<AssociationInfo> associationInfos) {
        List<AssociationInfo> currentAssociationInfos = getConnectedAssociations();
        ArraySet<Integer> oldAssociationIds;
        synchronized (this) {
            oldAssociationIds = new ArraySet<>(mConnectedAssociations.keySet());
            for (AssociationInfo associationInfo : currentAssociationInfos) {
                // Only notify listeners of a new association if it was not already connected.
                if (!oldAssociationIds.remove(associationInfo.getId())) {
                    mConnectedAssociations.put(associationInfo.getId(), associationInfo);
                    Slog.i(TAG, "Transport connected for association: " + associationInfo.getId());
                    synchronized (mListeners) {
                        for (Listener listener : mListeners) {
                            listener.onAssociationConnected(associationInfo);
                        }
                    }
                }
            }

            // Any remaining associations in oldAssociationIds are no longer connected.
            for (Integer associationId : oldAssociationIds) {
                Slog.i(TAG, "Transport disconnected for association: " + associationId);

                mConnectedAssociations.remove(associationId);
            }
        }

        synchronized (mListeners) {
            for (Integer associationId : oldAssociationIds) {
                for (Listener listener : mListeners) {
                    listener.onAssociationDisconnected(associationId);
                }
            }
        }
    }

    private void onMessageReceived(int associationId, byte[] data) {
        Slog.v(TAG, "Received message from association id: " + associationId);
        try {
            TaskContinuityMessage taskContinuityMessage =
                    new TaskContinuityMessage.Builder().readFromBytes(data).build();
            FrameworkStatsLog.write(
                    FrameworkStatsLog.TASK_CONTINUITY_MESSAGE_RECEIVED,
                    taskContinuityMessage.getTypeForMetrics());
            synchronized (mListeners) {
                for (Listener listener : mListeners) {
                    listener.onMessageReceived(associationId, taskContinuityMessage);
                }
            }
        } catch (IOException e) {
            Slog.e(TAG, "Failed to parse task continuity message", e);
        }
    }

    private void recordMessageSentEventForLogging(
            int targetAssociationCount, @NonNull TaskContinuityMessage message, int result) {
        FrameworkStatsLog.write(
                FrameworkStatsLog.TASK_CONTINUITY_MESSAGE_SENT,
                Objects.requireNonNull(message).getTypeForMetrics(),
                targetAssociationCount,
                result);
    }
}
