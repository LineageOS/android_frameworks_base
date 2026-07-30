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

import static android.app.Notification.FLAG_NO_DISMISS;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.ArrayMap;
import android.util.Pair;
import android.util.Slog;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;
import android.util.proto.ProtoParseException;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Manages the cross-device computer control notification on the peripheral/remote device.
 * Receives state updates from the CDM channel to display, update, or dismiss the notification.
 */
@SuppressLint("AndroidFrameworkRequiresPermission")
final class ComputerControlPeripheralNotificationController implements
        ComputerControlCdmMonitor.Listener {
    private static final String TAG = "ComputerControlPeripheralNotificationController";
    private static final String NOTIFICATION_TAG = "ComputerControlPeripheralNotification";
    private static final int PROTO_VERSION = 1;
    private static final int INVALID_ASSOCIATION_ID = -1;
    private static final String NOTIFICATION_CHANNEL_ID = "computer_control_cross_device_channel";
    private static final String ACTION_STOP_SESSION =
            "com.android.server.companion.virtual.computercontrol.ACTION_STOP_SESSION";
    private static final String EXTRA_ASSOCIATION_ID = "association_id";
    private static final String EXTRA_VIRTUAL_DEVICE_ID = "virtual_device_id";

    private final Context mContext;
    private final NotificationManager mNotificationManager;
    private final ComputerControlCdmMonitor mCdmMonitor;
    private final PendingIntentFactory mPendingIntentFactory;

    private final Object mLock = new Object();
    // Mapping of (virtualDeviceId, associationId) -> notificationId
    @GuardedBy("mLock")
    private final Map<Pair<Integer, Integer>, Integer> mNotificationIdMap = new ArrayMap<>();
    @GuardedBy("mLock")
    private int mNextNotificationId = 1;

    interface PendingIntentFactory {
        PendingIntent createBroadcast(int requestCode, Intent intent, int flags);
    }

    ComputerControlPeripheralNotificationController(
            @NonNull Context context,
            @NonNull ComputerControlCdmMonitor cdmMonitor) {
        this(context, cdmMonitor,
                (requestCode, intent, flags) -> PendingIntent.getBroadcast(context, requestCode,
                        intent, flags));
    }

    @VisibleForTesting
    ComputerControlPeripheralNotificationController(
            @NonNull Context context,
            @NonNull ComputerControlCdmMonitor cdmMonitor,
            @NonNull PendingIntentFactory pendingIntentFactory) {
        mContext = Objects.requireNonNull(context);
        mNotificationManager = context.getSystemService(NotificationManager.class);
        mCdmMonitor = Objects.requireNonNull(cdmMonitor);
        mPendingIntentFactory = pendingIntentFactory;

        setupNotificationChannel();
        registerBroadcastReceiver();
    }

    @Override
    public void onMessageReceived(int associationId, byte[] message) {
        Slog.v(TAG, "onMessageReceived called for associationId " + associationId);
        try {
            final ProtoInputStream proto = new ProtoInputStream(message);

            int virtualDeviceId = Context.DEVICE_ID_INVALID;
            String deviceName = null;
            String ownerAppName = null;
            List<String> targetAppNames = new ArrayList<>();
            int sessionState = ComputerControlCrossDeviceNotificationProto.UNKNOWN;

            while (proto.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
                switch (proto.getFieldNumber()) {
                    case (int) ComputerControlCrossDeviceNotificationProto.VIRTUAL_DEVICE_ID:
                        virtualDeviceId = proto.readInt(
                                ComputerControlCrossDeviceNotificationProto.VIRTUAL_DEVICE_ID);
                        break;
                    case (int) ComputerControlCrossDeviceNotificationProto.DEVICE_NAME:
                        deviceName = proto.readString(
                                ComputerControlCrossDeviceNotificationProto.DEVICE_NAME);
                        break;
                    case (int) ComputerControlCrossDeviceNotificationProto.OWNER_APP_NAME:
                        ownerAppName = proto.readString(
                                ComputerControlCrossDeviceNotificationProto.OWNER_APP_NAME);
                        break;
                    case (int) ComputerControlCrossDeviceNotificationProto.SESSION_STATE:
                        sessionState = proto.readInt(
                                ComputerControlCrossDeviceNotificationProto.SESSION_STATE);
                        break;
                    case (int) ComputerControlCrossDeviceNotificationProto.TARGET_APP_NAMES:
                        targetAppNames.add(proto.readString(
                                ComputerControlCrossDeviceNotificationProto.TARGET_APP_NAMES));
                        break;
                }
            }

            if (virtualDeviceId != Context.DEVICE_ID_INVALID) {
                handleNotificationState(associationId, virtualDeviceId, sessionState, deviceName,
                        ownerAppName, targetAppNames);
            }
        } catch (IOException | ProtoParseException e) {
            Slog.w(TAG, "Failed to parse incoming notification proto", e);
        }
    }

    @Override
    public void onAgentConnectionStopped(int associationId) {
        Slog.v(TAG, "onAgentConnectionStopped called for associationId " + associationId);
        // TODO(b/522271783): Make the notification dismissible and update its content accordingly.
    }

    private void setupNotificationChannel() {
        final NotificationChannel channel = new NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                mContext.getString(R.string.computer_control_notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH);
        mNotificationManager.createNotificationChannel(channel);
    }

    private void registerBroadcastReceiver() {
        final IntentFilter filter = new IntentFilter(ACTION_STOP_SESSION);
        mContext.registerReceiverForAllUsers(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (ACTION_STOP_SESSION.equals(intent.getAction())) {
                    final int virtualDeviceId = intent.getIntExtra(EXTRA_VIRTUAL_DEVICE_ID,
                            Context.DEVICE_ID_INVALID);
                    final int associationId = intent.getIntExtra(EXTRA_ASSOCIATION_ID,
                            INVALID_ASSOCIATION_ID);

                    if (virtualDeviceId != Context.DEVICE_ID_INVALID
                            && associationId != INVALID_ASSOCIATION_ID) {
                        sendStopActionToHost(associationId, virtualDeviceId);
                        // Also cancel this notification optimistically.
                        cancelNotification(virtualDeviceId, associationId);
                    }
                }
            }
        }, filter, null, null, Context.RECEIVER_NOT_EXPORTED);
    }

    private void handleNotificationState(int associationId, int virtualDeviceId, int sessionState,
            @Nullable String deviceName, @Nullable String ownerAppName,
            @NonNull List<String> targetAppNames) {
        Slog.v(TAG, "handleNotificationState called: associationId=" + associationId
                + ", virtualDeviceId=" + virtualDeviceId + ", deviceName=" + deviceName
                + ", ownerAppName=" + ownerAppName);
        if (sessionState == ComputerControlCrossDeviceNotificationProto.CLOSED) {
            cancelNotification(virtualDeviceId, associationId);
            return;
        }

        if (sessionState == ComputerControlCrossDeviceNotificationProto.ACTIVE) {
            showNotification(associationId, virtualDeviceId, deviceName, ownerAppName,
                    targetAppNames);
        }
    }

    private void showNotification(int associationId, int virtualDeviceId,
            @Nullable String deviceName, @Nullable String ownerAppName,
            @NonNull List<String> targetAppNames) {
        Slog.v(TAG, "showNotification called: associationId=" + associationId
                + ", virtualDeviceId=" + virtualDeviceId + ", deviceName=" + deviceName
                + ", ownerAppName=" + ownerAppName + ", targetAppNames=" + targetAppNames);

        if (deviceName == null || ownerAppName == null || targetAppNames.isEmpty()) {
            Slog.e(TAG, "Notification posting failed due to missing data");
            return;
        }

        final String title = mContext.getString(R.string.computer_control_notification_title,
                deviceName);
        final String appList = String.join(", ", targetAppNames);
        final String text = mContext.getString(R.string.computer_control_notification_text,
                ownerAppName, appList);

        final Intent stopIntent = new Intent(ACTION_STOP_SESSION);
        stopIntent.setPackage(mContext.getPackageName()); // Send to self
        stopIntent.putExtra(EXTRA_VIRTUAL_DEVICE_ID, virtualDeviceId);
        stopIntent.putExtra(EXTRA_ASSOCIATION_ID, associationId);

        final int notificationId = getNotificationId(virtualDeviceId, associationId);

        final PendingIntent stopPendingIntent = mPendingIntentFactory.createBroadcast(
                notificationId /* requestCode */, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        final Notification.Action stopAction = new Notification.Action.Builder(
                null,
                mContext.getString(R.string.computer_control_notification_stop_action),
                stopPendingIntent).build();

        final Notification notification = new Notification.Builder(mContext,
                NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_info)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .addAction(stopAction)
                .build();
        notification.flags |= FLAG_NO_DISMISS;

        mNotificationManager.notify(NOTIFICATION_TAG, notificationId, notification);
    }

    private int getNotificationId(int virtualDeviceId, int associationId) {
        Pair<Integer, Integer> key = Pair.create(virtualDeviceId, associationId);
        synchronized (mLock) {
            if (mNotificationIdMap.containsKey(key)) {
                return mNotificationIdMap.get(key);
            }
            int newId = mNextNotificationId++;
            mNotificationIdMap.put(key, newId);
            return newId;
        }
    }

    private void cancelNotification(int virtualDeviceId, int associationId) {
        final Pair<Integer, Integer> key = Pair.create(virtualDeviceId, associationId);
        final Integer id;
        synchronized (mLock) {
            id = mNotificationIdMap.remove(key);
        }
        if (id != null) {
            Slog.v(TAG, "Cancelling notification with id " + id);
            mNotificationManager.cancel(NOTIFICATION_TAG, id);
        }
    }

    private void sendStopActionToHost(int associationId, int virtualDeviceId) {
        final ProtoOutputStream proto = new ProtoOutputStream();
        proto.write(ComputerControlCrossDeviceActionProto.VERSION, PROTO_VERSION);
        proto.write(ComputerControlCrossDeviceActionProto.VIRTUAL_DEVICE_ID, virtualDeviceId);

        proto.write(ComputerControlCrossDeviceActionProto.ACTION,
                ComputerControlCrossDeviceActionProto.STOP_SESSION);

        Slog.v(TAG, "Sending stop action to host for associationId " + associationId);
        mCdmMonitor.sendPayload(associationId, proto.getBytes());
    }
}
