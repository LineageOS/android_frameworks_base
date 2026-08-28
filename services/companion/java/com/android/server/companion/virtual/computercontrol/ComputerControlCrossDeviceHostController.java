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
import android.companion.DeviceId;
import android.companion.virtual.computercontrol.LifecycleState;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.util.Slog;
import android.util.SparseArray;
import android.util.proto.ProtoOutputStream;

import com.android.internal.annotations.GuardedBy;

import java.util.function.BiConsumer;
import java.util.function.IntFunction;

/**
 * Handles communication with remote devices during a computer control session.
 * Encodes session state and target packages into notifications to be sent to the remote device,
 * and decodes inbound session actions.
 */
final class ComputerControlCrossDeviceHostController implements
        ComputerControlSessionProcessor.SessionLifecycleListener {

    private static final String TAG = "ComputerControlCrossDeviceHostController";
    private static final int PROTO_VERSION = 1;

    private final BiConsumer<DeviceId, byte[]> mPayloadConsumer;
    private final IntFunction<CrossDeviceAuthenticatedMessage> mMessageProvider;
    @GuardedBy("itself")
    private final SparseArray<CrossDeviceAuthenticatedMessage> mCachedAuthMessages =
            new SparseArray<>();

    ComputerControlCrossDeviceHostController(
            @NonNull BiConsumer<DeviceId, byte[]> payloadConsumer,
            @NonNull IntFunction<CrossDeviceAuthenticatedMessage> messageSupplier) {
        mPayloadConsumer = payloadConsumer;
        mMessageProvider = messageSupplier;
    }

    @Override
    public void onSessionStateChanged(int virtualDeviceId, @NonNull LifecycleState state) {
        Slog.d(TAG, "onSessionStateChanged called for automation at state " + state);

        final int outState;
        if (state == LifecycleState.ACTIVE) {
            outState = ComputerControlCrossDevicePayloadProto.ACTIVE;
        } else if (state instanceof LifecycleState.Closed) {
            outState = ComputerControlCrossDevicePayloadProto.CLOSED;
        } else {
            Slog.d(TAG, "No need to send CDM message for state " + state);
            return;
        }

        CrossDeviceAuthenticatedMessage message = mMessageProvider.apply(virtualDeviceId);
        synchronized (mCachedAuthMessages) {
            if (message != null) {
                mCachedAuthMessages.put(virtualDeviceId, message);
            } else {
                message = mCachedAuthMessages.get(virtualDeviceId);
            }

            if (state instanceof LifecycleState.Closed) {
                mCachedAuthMessages.remove(virtualDeviceId);
            }
        }

        if (message == null) {
            Slog.w(TAG, "x-device auth message not found for session with virtual device id "
                    + virtualDeviceId);
            return;
        }
        sendNotificationPayload(outState, message);
    }

    void monitor() {
        synchronized (mCachedAuthMessages) { /* no-op */ }
    }

    private void sendNotificationPayload(int sessionState,
            @NonNull CrossDeviceAuthenticatedMessage message) {
        final ProtoOutputStream proto = new ProtoOutputStream();
        proto.write(ComputerControlCrossDevicePayloadProto.VERSION, PROTO_VERSION);
        proto.write(ComputerControlCrossDevicePayloadProto.SESSION_STATE, sessionState);
        final String packageName = message.getCallingPackage().getPackageName();
        final int userId = message.getCallingPackage().getUser().getIdentifier();
        proto.write(
                ComputerControlCrossDevicePayloadProto.PERIPHERAL_AGENT_PACKAGE_NAME, packageName);
        proto.write(ComputerControlCrossDevicePayloadProto.USER_ID, userId);

        final DeviceId deviceId = message.getSourceDeviceId();
        Slog.v(TAG, "Sending notification payload to peripheral for CDM DeviceId " + deviceId
                + " with session state " + sessionState + " and agent package " + packageName
                + " and agent userId " + userId);
        mPayloadConsumer.accept(deviceId, proto.getBytes());
    }
}
