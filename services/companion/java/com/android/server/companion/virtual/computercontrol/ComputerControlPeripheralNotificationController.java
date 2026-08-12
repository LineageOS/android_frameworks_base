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
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.IntArray;
import android.util.Slog;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoParseException;

import com.android.internal.annotations.GuardedBy;
import com.android.server.LocalServices;
import com.android.server.notification.NotificationManagerInternal;

import java.io.IOException;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Manages the cross-device computer control notifications on the peripheral/remote device.
 */
final class ComputerControlPeripheralNotificationController implements
        ComputerControlCdmMonitor.Listener {
    private static final String TAG = "ComputerControlPeripheralNotificationController";
    private static final int INVALID_ASSOCIATION_ID = -1;
    private final CompanionDeviceManager mCompanionDeviceManager;
    @GuardedBy("itself")
    private final ArrayMap<NotificationKey, ComputerControlNotificationParams>
            mAgentNotificationMap = new ArrayMap<>();
    private final Context mContext;

    ComputerControlPeripheralNotificationController(
            @NonNull Context context,
            @NonNull CompanionDeviceManager companionDeviceManager) {
        mContext = context;
        mCompanionDeviceManager = companionDeviceManager;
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
        // TODO(b/522271783): Make all agent notifications dismissible for this associationId.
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
        synchronized (mAgentNotificationMap) {
            mAgentNotificationMap.put(
                    new NotificationKey(packageName, associationId, userId), params);
        }
    }

    boolean hasComputerControlPeripheralNotification(@NonNull String packageName,
            int userId, int associationId) {
        synchronized (mAgentNotificationMap) {
            return mAgentNotificationMap.containsKey(
                    new NotificationKey(packageName, associationId, userId));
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
        synchronized (mAgentNotificationMap) {
            for (int i = 0; i < mAgentNotificationMap.size(); i++) {
                final NotificationKey key = mAgentNotificationMap.keyAt(i);
                if (key.associationId() == associationId
                        && key.packageName().equals(agentPackageName)) {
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
        ComputerControlNotificationParams notificationParams;
        synchronized (mAgentNotificationMap) {
            notificationParams = mAgentNotificationMap.get(key);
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
        ComputerControlNotificationParams notificationParams;
        synchronized (mAgentNotificationMap) {
            notificationParams = mAgentNotificationMap.remove(key);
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

    private record NotificationKey(@NonNull String packageName, int associationId, int userId) {
    }
}
