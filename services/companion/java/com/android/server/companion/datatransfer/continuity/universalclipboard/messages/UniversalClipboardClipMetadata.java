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

import android.annotation.NonNull;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import com.android.server.companion.datatransfer.continuity.messages.Proto;

import java.io.IOException;
import java.util.Objects;

public record UniversalClipboardClipMetadata(
        @NonNull String transferId,
        @NonNull String deviceId,
        @NonNull String deviceName,
        int expectedChunkCount)
        implements Proto {

    public static class Builder extends Proto.Builder<UniversalClipboardClipMetadata> {
        private String transferId = "";
        private String deviceId = "";
        private String deviceName = "";
        private int expectedChunkCount = 0;

        public UniversalClipboardClipMetadata.Builder setTransferId(@NonNull String transferId) {
            this.transferId = Objects.requireNonNull(transferId);
            return this;
        }

        public UniversalClipboardClipMetadata.Builder setDeviceId(@NonNull String deviceId) {
            this.deviceId = Objects.requireNonNull(deviceId);
            return this;
        }

        public UniversalClipboardClipMetadata.Builder setExpectedChunkCount(
                int expectedChunkCount) {
            this.expectedChunkCount = expectedChunkCount;
            return this;
        }

        public UniversalClipboardClipMetadata.Builder setDeviceName(@NonNull String deviceName) {
            this.deviceName = Objects.requireNonNull(deviceName);
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            switch (fieldNumber) {
                case (int) android.companion.UniversalClipboardClipMetadata.TRANSFER_ID -> {
                    setTransferId(
                            pis.readString(
                                    android.companion.UniversalClipboardClipMetadata.TRANSFER_ID));
                }
                case (int) android.companion.UniversalClipboardClipMetadata.DEVICE_ID -> {
                    setDeviceId(
                            pis.readString(
                                    android.companion.UniversalClipboardClipMetadata.DEVICE_ID));
                }
                case (int) android.companion.UniversalClipboardClipMetadata.DEVICE_NAME -> {
                    setDeviceName(
                            pis.readString(
                                    android.companion.UniversalClipboardClipMetadata.DEVICE_NAME));
                }
                case (int)
                                android.companion.UniversalClipboardClipMetadata
                                        .EXPECTED_CHUNK_COUNT -> {
                    setExpectedChunkCount(
                            pis.readInt(
                                    android.companion.UniversalClipboardClipMetadata
                                            .EXPECTED_CHUNK_COUNT));
                }
            }
        }

        @Override
        public UniversalClipboardClipMetadata build() {
            return new UniversalClipboardClipMetadata(
                    transferId, deviceId, deviceName, expectedChunkCount);
        }
    }

    @Override
    public void write(@androidx.annotation.NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos);

        pos.write(android.companion.UniversalClipboardClipMetadata.TRANSFER_ID, transferId());
        pos.write(android.companion.UniversalClipboardClipMetadata.DEVICE_ID, deviceId());
        pos.write(android.companion.UniversalClipboardClipMetadata.DEVICE_NAME, deviceName());
        pos.write(
                android.companion.UniversalClipboardClipMetadata.EXPECTED_CHUNK_COUNT,
                expectedChunkCount());
    }
}
