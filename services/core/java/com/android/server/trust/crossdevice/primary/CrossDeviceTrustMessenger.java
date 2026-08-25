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
import android.companion.CompanionDeviceManager;
import android.content.Context;
import android.util.Log;

import com.android.server.trust.crossdevice.primary.messages.CrossDeviceTrustMessage;

import java.io.IOException;

/**
 * Messenger for interacting with CompanionDeviceManager to handle cross-device events and message
 * transports for the CrossDeviceTrust feature.
 */
public class CrossDeviceTrustMessenger
        extends SystemDataTransportMessenger<CrossDeviceTrustMessage> {

    private static final String TAG = "CDT_Messenger";

    public CrossDeviceTrustMessenger(Context context) {
        super(
                context,
                CompanionDeviceManager.MESSAGE_ONEWAY_CROSS_DEVICE_TRUST,
                0 // Disable flag filtering for now until a specific CrossDeviceTrust flag is added
        );
    }

    @Override
    protected byte[] serializeMessage(CrossDeviceTrustMessage message) throws IOException {
        // TODO: Implement actual protobuf serialization.
        return new byte[0];
    }

    @Override
    protected CrossDeviceTrustMessage deserializeMessage(byte[] data) throws IOException {
        // TODO: Implement actual protobuf deserialization.
        return new CrossDeviceTrustMessage();
    }

    @Override
    protected void recordMessageSentEventForLogging(
            int targetAssociationCount, @NonNull CrossDeviceTrustMessage message, int result) {
        // TODO: Implement Statsd logging
        Log.d(TAG, "recordMessageSentEventForLogging: " + targetAssociationCount + " " + result);
    }

    @Override
    protected void recordMessageReceivedEventForLogging(@NonNull CrossDeviceTrustMessage message) {
        // TODO: Implement Statsd logging
        Log.d(TAG, "recordMessageReceivedEventForLogging");
    }
}
