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

package com.android.server.companion.datatransfer.continuity.handoff.tasks;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.companion.AssociationInfo;
import android.util.Slog;

import com.android.server.companion.datatransfer.continuity.connectivity.SystemDataTransportMessenger;
import com.android.server.companion.datatransfer.continuity.handoff.messages.SubscriptionType;
import com.android.server.companion.datatransfer.continuity.handoff.messages.TaskStackSubscriptionUpdateMessage;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stores subscriptions to task updates from associated devices and sends task subscription
 * messages.
 */
public class TaskSubscriptionManager {

    private static final String TAG = TaskSubscriptionManager.class.getSimpleName();

    private final SystemDataTransportMessenger mSystemDataTransportMessenger;

    // Subscriptions from this device to associated devices.
    private final ConcurrentHashMap<Integer, SubscriptionType> mSubscriptions =
            new ConcurrentHashMap<>();

    public TaskSubscriptionManager(
            @NonNull SystemDataTransportMessenger systemDataTransportMessenger) {
        mSystemDataTransportMessenger = Objects.requireNonNull(systemDataTransportMessenger);
    }

    /** Gets the subscription type we requested from a remote device. */
    @NonNull
    public SubscriptionType getSubscription(int associationId) {
        SubscriptionType subscription = mSubscriptions.get(associationId);
        if (subscription == null) {
            Slog.w(
                    TAG,
                    "getSubscription: Association ID "
                            + associationId
                            + " not found in mSubscriptions");
            return SubscriptionType.NONE;
        }
        return subscription;
    }

    /** Handles association changes: prunes inactive associations and subscribes to new ones. */
    public void onAssociationsChanged(@NonNull List<Integer> activeAssociationIds) {
        Objects.requireNonNull(activeAssociationIds);
        synchronized (mSubscriptions) {
            for (int id : mSubscriptions.keySet()) {
                if (!activeAssociationIds.contains(id)) {
                    removeSubscription(id);
                }
            }
        }

        for (int associationId : activeAssociationIds) {
            if (!mSubscriptions.containsKey(associationId)) {
                AssociationInfo association =
                        mSystemDataTransportMessenger.getAssociationInfo(associationId);
                if (association != null) {
                    sendSubscription(associationId, getDesiredSubscriptionType(association));
                }
            }
        }
    }

    /** Removes subscribed to mapping for the given association. */
    public void removeSubscription(int associationId) {
        SubscriptionType removed = mSubscriptions.remove(associationId);
        if (removed != null) {
            Slog.i(
                    TAG,
                    "Removed subscription to "
                            + associationId
                            + " (was subscription type "
                            + removed
                            + ")");
        }
    }

    public void sendSubscriptionToAll() {
        for (AssociationInfo association :
                mSystemDataTransportMessenger.getConnectedAssociations()) {
            sendSubscription(association.getId(), getDesiredSubscriptionType(association));
        }
    }

    public void disableSubscriptionToAll() {
        for (AssociationInfo association :
                mSystemDataTransportMessenger.getConnectedAssociations()) {
            sendSubscription(association.getId(), SubscriptionType.NONE);
        }
    }

    private void sendSubscription(int associationId, @NonNull SubscriptionType subscriptionType) {
        Objects.requireNonNull(subscriptionType);
        Slog.i(
                TAG,
                "Sending subscription update to association "
                        + associationId
                        + " with type "
                        + subscriptionType);
        TaskStackSubscriptionUpdateMessage message =
                new TaskStackSubscriptionUpdateMessage(subscriptionType);
        mSystemDataTransportMessenger.sendMessage(
                associationId, new TaskContinuityMessage.Builder().setData(message).build());
        mSubscriptions.put(associationId, subscriptionType);
    }

    @NonNull
    private SubscriptionType getDesiredSubscriptionType(@NonNull AssociationInfo association) {
        Objects.requireNonNull(association);
        // TODO: brandosocarras - determine desired subscription type based on association
        // information.
        return SubscriptionType.HANDOFF_ELIGIBLE_ONLY;
    }
}
