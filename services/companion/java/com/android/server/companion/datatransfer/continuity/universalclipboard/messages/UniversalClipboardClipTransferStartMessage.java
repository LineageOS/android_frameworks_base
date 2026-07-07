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

package com.android.server.companion.datatransfer.continuity.universalclipboard.messages;

import static com.android.internal.util.FrameworkStatsLog.TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNIVERSAL_CLIPBOARD_METADATA;

import android.annotation.NonNull;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;

import java.io.IOException;
import java.util.Objects;

public record UniversalClipboardClipTransferStartMessage(
        @NonNull String transferId,
        @NonNull String deviceId,
        @NonNull String deviceName,
        int expectedChunkCount)
        implements TaskContinuityMessage.Data {

    public UniversalClipboardClipTransferStartMessage {
        Objects.requireNonNull(transferId);
        Objects.requireNonNull(deviceId);
        Objects.requireNonNull(deviceName);
    }

    @Override
    public int getDataField() {
        return (int)
                android.companion.TaskContinuityMessage.UNIVERSAL_CLIPBOARD_CLIP_TRANSFER_START;
    }

    @Override
    public int getTypeForMetrics() {
        return TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNIVERSAL_CLIPBOARD_METADATA;
    }

    public static class Builder extends Proto.Builder<UniversalClipboardClipTransferStartMessage> {
        private String transferId = "";
        private String deviceId = "";
        private String deviceName = "";
        private int expectedChunkCount = 0;

        public UniversalClipboardClipTransferStartMessage.Builder setTransferId(
                @NonNull String transferId) {
            this.transferId = Objects.requireNonNull(transferId);
            return this;
        }

        public UniversalClipboardClipTransferStartMessage.Builder setDeviceId(
                @NonNull String deviceId) {
            this.deviceId = Objects.requireNonNull(deviceId);
            return this;
        }

        public UniversalClipboardClipTransferStartMessage.Builder setExpectedChunkCount(
                int expectedChunkCount) {
            this.expectedChunkCount = expectedChunkCount;
            return this;
        }

        public UniversalClipboardClipTransferStartMessage.Builder setDeviceName(
                @NonNull String deviceName) {
            this.deviceName = Objects.requireNonNull(deviceName);
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            switch (fieldNumber) {
                case (int)
                                android.companion.UniversalClipboardClipTransferStartMessage
                                        .TRANSFER_ID -> {
                    setTransferId(
                            pis.readString(
                                    android.companion.UniversalClipboardClipTransferStartMessage
                                            .TRANSFER_ID));
                }
                case (int)
                                android.companion.UniversalClipboardClipTransferStartMessage
                                        .DEVICE_ID -> {
                    setDeviceId(
                            pis.readString(
                                    android.companion.UniversalClipboardClipTransferStartMessage
                                            .DEVICE_ID));
                }
                case (int)
                                android.companion.UniversalClipboardClipTransferStartMessage
                                        .DEVICE_NAME -> {
                    setDeviceName(
                            pis.readString(
                                    android.companion.UniversalClipboardClipTransferStartMessage
                                            .DEVICE_NAME));
                }
                case (int)
                                android.companion.UniversalClipboardClipTransferStartMessage
                                        .EXPECTED_CHUNK_COUNT -> {
                    setExpectedChunkCount(
                            pis.readInt(
                                    android.companion.UniversalClipboardClipTransferStartMessage
                                            .EXPECTED_CHUNK_COUNT));
                }
            }
        }

        @Override
        public UniversalClipboardClipTransferStartMessage build() {
            return new UniversalClipboardClipTransferStartMessage(
                    transferId, deviceId, deviceName, expectedChunkCount);
        }
    }

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos);

        pos.write(
                android.companion.UniversalClipboardClipTransferStartMessage.TRANSFER_ID,
                transferId());
        pos.write(
                android.companion.UniversalClipboardClipTransferStartMessage.DEVICE_ID, deviceId());
        pos.write(
                android.companion.UniversalClipboardClipTransferStartMessage.DEVICE_NAME,
                deviceName());
        pos.write(
                android.companion.UniversalClipboardClipTransferStartMessage.EXPECTED_CHUNK_COUNT,
                expectedChunkCount());
    }
}
