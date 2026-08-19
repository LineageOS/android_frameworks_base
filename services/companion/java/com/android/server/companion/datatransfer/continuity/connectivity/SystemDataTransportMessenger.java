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
import android.annotation.RequiresNoPermission;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.IOnAssociationsChangedListener;
import android.companion.IOnMessageReceivedListener;
import android.companion.IOnTransportsChangedListener;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.util.FrameworkStatsLog;
import com.android.server.LocalServices;
import com.android.server.companion.CompanionDeviceManagerServiceInternal;
import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Facilitates communication between devices, including sending and receiving messages between
 * devices. Internally, it uses the {@link CompanionDeviceManagerServiceInternal} to send and
 * receive messages.
 */
public class SystemDataTransportMessenger {

    private static final String TAG = SystemDataTransportMessenger.class.getSimpleName();

    private final int mUserId;
    private final @CompanionDeviceManager.DataSyncTypes int mFlags;
    private final CompanionDeviceManagerServiceInternal mCompanionDeviceManagerInternal;
    private final Executor mExecutor;

    @GuardedBy("mListeners")
    private final ArraySet<Listener> mListeners = new ArraySet<>(0);

    @GuardedBy("mListeners")
    private List<AssociationInfo> mLastConnectedAssociations = null;

    @GuardedBy("this")
    private boolean mIsRegistered = false;

    private final IOnMessageReceivedListener mIncomingMessageConsumer =
            new IOnMessageReceivedListener.Stub() {
                @Override
                public void onMessageReceived(int associationId, byte[] data) {
                    mExecutor.execute(
                            () ->
                                    SystemDataTransportMessenger.this.onMessageReceived(
                                            associationId, data));
                }
            };

    private final IOnTransportsChangedListener mTransportsChangedListener =
            new IOnTransportsChangedListener.Stub() {
                @Override
                public void onTransportsChanged(List<AssociationInfo> associations) {
                    mExecutor.execute(
                            () ->
                                    SystemDataTransportMessenger.this.checkIfTransportsChanged(
                                            associations));
                }
            };

    private final IOnAssociationsChangedListener mAssociationsChangedListener =
            new IOnAssociationsChangedListener.Stub() {
                @Override
                @RequiresNoPermission
                public void onAssociationsChanged(List<AssociationInfo> associations) {
                    mExecutor.execute(
                            () ->
                                    SystemDataTransportMessenger.this.checkIfTransportsChanged(
                                            associations));
                }
            };

    public interface Listener {
        void onAssociationsChanged(@NonNull List<AssociationInfo> associationInfos);

        void onMessageReceived(int associationId, @NonNull TaskContinuityMessage message);
    }

    public SystemDataTransportMessenger(
            int userId,
            @CompanionDeviceManager.DataSyncTypes int flags,
            @NonNull Executor executor) {
        mUserId = userId;
        mFlags = flags;
        mCompanionDeviceManagerInternal =
                LocalServices.getService(CompanionDeviceManagerServiceInternal.class);
        mExecutor = Objects.requireNonNull(executor);
    }

    public void addListener(@NonNull Listener listener) {
        synchronized (this) {
            if (!mIsRegistered) {
                mCompanionDeviceManagerInternal.addOnMessageReceivedListener(
                        MESSAGE_ONEWAY_TASK_CONTINUITY, mIncomingMessageConsumer);
                mCompanionDeviceManagerInternal.addOnTransportsChangedListener(
                        mTransportsChangedListener);
                mCompanionDeviceManagerInternal.addOnAssociationsChangedListener(
                        mAssociationsChangedListener, mUserId);
                mIsRegistered = true;
            }
        }

        synchronized (mListeners) {
            mListeners.add(Objects.requireNonNull(listener));
            List<AssociationInfo> current = getConnectedAssociations();
            mLastConnectedAssociations = current;
            listener.onAssociationsChanged(current);
        }
    }

    public void removeListener(@NonNull Listener listener) {
        synchronized (mListeners) {
            mListeners.remove(Objects.requireNonNull(listener));
            if (mListeners.isEmpty()) {
                synchronized (this) {
                    if (mIsRegistered) {
                        mCompanionDeviceManagerInternal.removeOnMessageReceivedListener(
                                MESSAGE_ONEWAY_TASK_CONTINUITY, mIncomingMessageConsumer);
                        mCompanionDeviceManagerInternal.removeOnTransportsChangedListener(
                                mTransportsChangedListener);
                        mCompanionDeviceManagerInternal.removeOnAssociationsChangedListener(
                                mAssociationsChangedListener, mUserId);
                        mIsRegistered = false;
                    }
                }
            }
        }
    }

    @NonNull
    public List<AssociationInfo> getConnectedAssociations() {
        List<AssociationInfo> associationsWithTransports =
                mCompanionDeviceManagerInternal.getAllAssociationsWithTransports();
        List<AssociationInfo> connectedAssociations = new ArrayList<>();
        for (AssociationInfo associationInfo : associationsWithTransports) {
            boolean isFeatureEnabled = (associationInfo.getSystemDataSyncFlags() & mFlags) != 0;

            boolean isAssociationAvailableToUser = associationInfo.getUserId() == mUserId;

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

        try {
            mCompanionDeviceManagerInternal.sendMessage(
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
        return sendMessage(
                getConnectedAssociations().stream().mapToInt(AssociationInfo::getId).toArray(),
                Objects.requireNonNull(message));
    }

    private void checkIfTransportsChanged(@NonNull List<AssociationInfo> associationInfos) {
        Objects.requireNonNull(associationInfos);
        List<AssociationInfo> currentAssociationInfos = getConnectedAssociations();
        synchronized (mListeners) {
            if (Objects.equals(mLastConnectedAssociations, currentAssociationInfos)) {
                return;
            }
            mLastConnectedAssociations = currentAssociationInfos;
            for (Listener listener : mListeners) {
                listener.onAssociationsChanged(currentAssociationInfos);
            }
        }
    }

    private void onMessageReceived(int associationId, byte[] data) {
        if (getAssociationInfo(associationId) == null) {
            Slog.v(
                    TAG,
                    "Received message for association "
                            + associationId
                            + " which does not belong to user "
                            + mUserId
                            + ", ignoring.");
            return;
        }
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
