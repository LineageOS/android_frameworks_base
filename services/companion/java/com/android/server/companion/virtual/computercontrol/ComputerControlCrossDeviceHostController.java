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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.companion.DeviceId;
import android.companion.virtual.computercontrol.LifecycleState;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.util.ArraySet;
import android.util.Slog;
import android.util.SparseArray;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;
import android.util.proto.ProtoParseException;

import com.android.internal.annotations.GuardedBy;
import com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Handles communication with remote devices during a computer control session.
 * Encodes session state and target packages into notifications to be sent to the remote device,
 * and decodes inbound session actions.
 */
final class ComputerControlCrossDeviceHostController implements
        ComputerControlSessionProcessor.SessionLifecycleListener,
        ComputerControlSessionProcessor.TargetPackagesListener,
        ComputerControlCdmMonitor.Listener {

    private static final String TAG = "ComputerControlCrossDeviceHostController";
    private static final int PROTO_VERSION = 1;

    private final Context mContext;
    private final ComputerControlCdmMonitor mCdmMonitor;
    private final ComputerControlSessionProcessor mProcessor;

    private final Object mLock = new Object();
    @GuardedBy("mLock")
    private final SparseArray<NotificationInfo> mNotificationInfos = new SparseArray<>();

    ComputerControlCrossDeviceHostController(
            @NonNull Context context,
            @NonNull ComputerControlCdmMonitor cdmMonitor,
            @NonNull ComputerControlSessionProcessor processor) {
        mContext = context;
        mCdmMonitor = cdmMonitor;
        mProcessor = processor;
    }

    @Override
    public void onSessionStateChanged(int virtualDeviceId, @NonNull LifecycleState state) {
        Slog.d(TAG, "onSessionStateChanged called for automation at state " + state);

        final int outState;
        if (state == LifecycleState.ACTIVE) {
            outState = ComputerControlCrossDeviceNotificationProto.ACTIVE;
        } else if (state instanceof LifecycleState.Closed) {
            outState = ComputerControlCrossDeviceNotificationProto.CLOSED;
        } else if (state instanceof LifecycleState.Blocked) {
            outState = ComputerControlCrossDeviceNotificationProto.BLOCKED;
        } else {
            outState = ComputerControlCrossDeviceNotificationProto.UNKNOWN;
        }

        NotificationInfo info;
        synchronized (mLock) {
            info = mNotificationInfos.get(virtualDeviceId);
            if (info == null) {
                info = new NotificationInfo();
                mNotificationInfos.put(virtualDeviceId, info);
            }
            info.mSessionState = outState;

            if (outState == ComputerControlCrossDeviceNotificationProto.CLOSED) {
                mNotificationInfos.remove(virtualDeviceId);
            }
        }

        sendNotificationIfComplete(virtualDeviceId, info);
    }

    @Override
    public void onSessionTargetPackagesChanged(int virtualDeviceId,
            @NonNull String ownerPackageName, int ownerUserId, int ownerUid,
            @NonNull ArraySet<String> targetPackages) {
        Slog.d(TAG, "onSessionTargetPackagesChanged called for automation by agent package "
                + ownerPackageName);

        final PackageManager packageManager =
                ComputerControlUtils.getPackageManagerForUser(mContext, ownerUserId);
        final String ownerAppName =
                ComputerControlUtils.getAppLabel(ownerPackageName, packageManager);
        if (ownerAppName == null) {
            Slog.e(TAG, "onSessionTargetPackagesChanged: agent package name is null");
            return;
        }

        final List<String> targetAppNames = new ArrayList<>();
        for (int i = 0; i < targetPackages.size(); i++) {
            String targetPackage = targetPackages.valueAt(i);
            String appName = ComputerControlUtils.getAppLabel(targetPackage, packageManager);
            if (appName == null) {
                Slog.e(TAG, "onSessionTargetPackagesChanged: a target package name is null");
                return;
            }
            targetAppNames.add(appName);
        }

        NotificationInfo info;
        synchronized (mLock) {
            info = mNotificationInfos.get(virtualDeviceId);
            if (info == null) {
                info = new NotificationInfo();
                mNotificationInfos.put(virtualDeviceId, info);
            }
            info.mOwnerAppName = ownerAppName;
            info.mTargetAppNames.clear();
            info.mTargetAppNames.addAll(targetAppNames);
        }

        sendNotificationIfComplete(virtualDeviceId, info);
    }

    private void sendNotificationIfComplete(int virtualDeviceId, @NonNull NotificationInfo info) {
        setSessionCompanionDeviceId(virtualDeviceId, info);
        final boolean isComplete;
        synchronized (mLock) {
            isComplete = info.isComplete();
        }

        if (isComplete) {
            sendNotificationPayload(virtualDeviceId, info);
        }
    }

    private void setSessionCompanionDeviceId(int virtualDeviceId, @NonNull NotificationInfo info) {
        synchronized (mLock) {
            if (info.mCompanionDeviceId != null) {
                return;
            }
        }

        final DeviceId deviceId = getCompanionDeviceIdForSession(virtualDeviceId);
        if (deviceId == null) {
            Slog.d(TAG, "onSessionStateChanged: CDM DeviceId is null");
        }
        synchronized (mLock) {
            info.mCompanionDeviceId = deviceId;
        }
    }

    private void sendNotificationPayload(int virtualDeviceId, @NonNull NotificationInfo info) {
        final ProtoOutputStream proto = new ProtoOutputStream();
        proto.write(ComputerControlCrossDeviceNotificationProto.VERSION, PROTO_VERSION);
        proto.write(ComputerControlCrossDeviceNotificationProto.VIRTUAL_DEVICE_ID,
                virtualDeviceId);
        final String deviceName = Settings.Global.getString(mContext.getContentResolver(),
                Settings.Global.DEVICE_NAME);
        if (deviceName != null) {
            proto.write(ComputerControlCrossDeviceNotificationProto.DEVICE_NAME, deviceName);
        }
        final DeviceId deviceId;
        synchronized (mLock) {
            proto.write(ComputerControlCrossDeviceNotificationProto.SESSION_STATE,
                    info.mSessionState);
            proto.write(ComputerControlCrossDeviceNotificationProto.OWNER_APP_NAME,
                    info.mOwnerAppName);
            for (int i = 0; i < info.mTargetAppNames.size(); i++) {
                proto.write(ComputerControlCrossDeviceNotificationProto.TARGET_APP_NAMES,
                        info.mTargetAppNames.valueAt(i));
            }
            deviceId = info.mCompanionDeviceId;
        }

        Slog.v(TAG, "Sending notification payload to peripheral for CDM DeviceId " + deviceId);
        mCdmMonitor.sendPayload(deviceId, proto.getBytes());
    }

    @Override
    public void onMessageReceived(int associationId, byte[] message) {
        Slog.v(TAG, "onMessageReceived called for associationId " + associationId);
        try {
            final ProtoInputStream proto = new ProtoInputStream(message);
            int virtualDeviceId = Context.DEVICE_ID_INVALID;
            int action = ComputerControlCrossDeviceActionProto.UNKNOWN;

            while (proto.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
                switch (proto.getFieldNumber()) {
                    case (int) ComputerControlCrossDeviceActionProto.VIRTUAL_DEVICE_ID:
                        virtualDeviceId = proto.readInt(
                                ComputerControlCrossDeviceActionProto.VIRTUAL_DEVICE_ID);
                        break;
                    case (int) ComputerControlCrossDeviceActionProto.ACTION:
                        action = proto.readInt(ComputerControlCrossDeviceActionProto.ACTION);
                        break;
                }
            }

            if (action == ComputerControlCrossDeviceActionProto.STOP_SESSION
                    && virtualDeviceId != Context.DEVICE_ID_INVALID) {
                mProcessor.closeSessionAsRemoteUser(associationId, virtualDeviceId);
            }
        } catch (IOException | ProtoParseException e) {
            Slog.w(TAG, "Failed to parse incoming action proto", e);
        }
    }

    @Override
    public void onAgentConnectionStopped(int associationId) {
        Slog.v(TAG, "onAgentConnectionStopped called for associationId " + associationId);
        // Host device does not automatically close session if CDM disconnects.
    }

    @Nullable
    private DeviceId getCompanionDeviceIdForSession(int virtualDeviceId) {
        var msg = mProcessor.getCrossDeviceAuthenticatedMessage(virtualDeviceId);
        return msg != null ? msg.getSourceDeviceId() : null;
    }

    private static final class NotificationInfo {
        @Nullable
        DeviceId mCompanionDeviceId = null;
        @Nullable
        String mOwnerAppName = null;
        final ArraySet<String> mTargetAppNames = new ArraySet<>();
        int mSessionState = ComputerControlCrossDeviceNotificationProto.UNKNOWN;

        boolean isComplete() {
            return mSessionState != ComputerControlCrossDeviceNotificationProto.UNKNOWN
                    && mOwnerAppName != null
                    && mCompanionDeviceId != null
                    && !mTargetAppNames.isEmpty();
        }
    }
}
