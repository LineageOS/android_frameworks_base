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

package com.android.server.companion.datatransfer.continuity.messages;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import java.io.IOException;
import java.util.Objects;

public record UniversalClipboardClipMetadata(
        @NonNull String transferId,
        @NonNull String mimeType,
        long totalSize,
        boolean isSensitive,
        @NonNull String deviceName,
        long timestampWhenCopiedMs,
        int expectedChunkCount,
        @NonNull String label)
        implements Proto {
    public static class Builder extends Proto.Builder<UniversalClipboardClipMetadata> {
        private String transferId = "";
        private String mimeType = "";
        private long totalSize = 0L;
        private boolean isSensitive = false;
        private String deviceName = "";
        private long timestampWhenCopiedMs = 0L;
        private int expectedChunkCount = 0;
        private String label = "";

        public UniversalClipboardClipMetadata.Builder setTransferId(@NonNull String transferId) {
            this.transferId = Objects.requireNonNull(transferId);
            return this;
        }

        public UniversalClipboardClipMetadata.Builder setMimeType(@NonNull String mimeType) {
            this.mimeType = Objects.requireNonNull(mimeType);
            return this;
        }

        public UniversalClipboardClipMetadata.Builder setTotalSize(long totalSize) {
            this.totalSize = totalSize;
            return this;
        }

        public UniversalClipboardClipMetadata.Builder setSensitive(boolean isSensitive) {
            this.isSensitive = isSensitive;
            return this;
        }

        public UniversalClipboardClipMetadata.Builder setDeviceName(@NonNull String deviceName) {
            this.deviceName = Objects.requireNonNull(deviceName);
            return this;
        }

        public UniversalClipboardClipMetadata.Builder setTimestampWhenCopiedMs(
                long timestampWhenCopiedMs) {
            this.timestampWhenCopiedMs = timestampWhenCopiedMs;
            return this;
        }

        public UniversalClipboardClipMetadata.Builder setExpectedChunkCount(int expectedChunkCount) {
            this.expectedChunkCount = expectedChunkCount;
            return this;
        }

        public UniversalClipboardClipMetadata.Builder setLabel(@NonNull String label) {
            this.label = Objects.requireNonNull(label);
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
                case (int) android.companion.UniversalClipboardClipMetadata.MIME_TYPE -> {
                    setMimeType(
                            pis.readString(
                                    android.companion.UniversalClipboardClipMetadata.MIME_TYPE));
                }
                case (int) android.companion.UniversalClipboardClipMetadata.TOTAL_SIZE -> {
                    setTotalSize(
                            pis.readLong(
                                    android.companion.UniversalClipboardClipMetadata.TOTAL_SIZE));
                }
                case (int) android.companion.UniversalClipboardClipMetadata.IS_SENSITIVE -> {
                    setSensitive(
                            pis.readBoolean(
                                    android.companion.UniversalClipboardClipMetadata.IS_SENSITIVE));
                }
                case (int) android.companion.UniversalClipboardClipMetadata.DEVICE_NAME -> {
                    setDeviceName(
                            pis.readString(
                                    android.companion.UniversalClipboardClipMetadata.DEVICE_NAME));
                }
                case (int)
                                android.companion.UniversalClipboardClipMetadata
                                        .TIMESTAMP_WHEN_COPIED_MS -> {
                    setTimestampWhenCopiedMs(
                            pis.readLong(
                                    android.companion.UniversalClipboardClipMetadata
                                            .TIMESTAMP_WHEN_COPIED_MS));
                }
                case (int) android.companion.UniversalClipboardClipMetadata.EXPECTED_CHUNK_COUNT -> {
                    setExpectedChunkCount(
                            pis.readInt(
                                    android.companion.UniversalClipboardClipMetadata.EXPECTED_CHUNK_COUNT));
                }
                case (int) android.companion.UniversalClipboardClipMetadata.LABEL -> {
                    setLabel(
                            pis.readString(
                                    android.companion.UniversalClipboardClipMetadata.LABEL));
                }
            }
        }

        @Override
        public UniversalClipboardClipMetadata build() {
            return new UniversalClipboardClipMetadata(
                    transferId, mimeType, totalSize, isSensitive, deviceName, timestampWhenCopiedMs, expectedChunkCount, label);
        }
    }

    @Override
    public void write(@androidx.annotation.NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos);

        pos.write(android.companion.UniversalClipboardClipMetadata.TRANSFER_ID, transferId());
        pos.write(android.companion.UniversalClipboardClipMetadata.MIME_TYPE, mimeType());
        pos.write(android.companion.UniversalClipboardClipMetadata.TOTAL_SIZE, totalSize());
        pos.write(android.companion.UniversalClipboardClipMetadata.IS_SENSITIVE, isSensitive());
        pos.write(android.companion.UniversalClipboardClipMetadata.DEVICE_NAME, deviceName());
        pos.write(
                android.companion.UniversalClipboardClipMetadata.TIMESTAMP_WHEN_COPIED_MS,
                timestampWhenCopiedMs());
        pos.write(android.companion.UniversalClipboardClipMetadata.EXPECTED_CHUNK_COUNT, expectedChunkCount());
        pos.write(android.companion.UniversalClipboardClipMetadata.LABEL, label());
    }
}
