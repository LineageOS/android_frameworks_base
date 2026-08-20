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
import android.annotation.Nullable;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import com.android.server.companion.datatransfer.continuity.messages.Proto;

import java.io.IOException;
import java.util.Objects;

/** Represents a clip description proto message. */
public record EncodedClipDescription(
        @Nullable String label,
        long timestampMs,
        boolean isSensitive,
        @Nullable String deviceName)
        implements Proto {

    public EncodedClipDescription(
            @Nullable String label,
            long timestampMs,
            boolean isSensitive) {
        this(label, timestampMs, isSensitive, null);
    }

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos);

        if (label != null) {
            pos.write(android.companion.EncodedClipDescription.LABEL, label);
        }
        pos.write(android.companion.EncodedClipDescription.TIMESTAMP_MS, timestampMs);
        pos.write(android.companion.EncodedClipDescription.IS_SENSITIVE, isSensitive);
        if (deviceName != null) {
            pos.write(android.companion.EncodedClipDescription.DEVICE_NAME, deviceName);
        }
    }

    /** Builder for {@link EncodedClipDescription}. */
    public static class Builder extends Proto.Builder<EncodedClipDescription> {
        @Nullable private String mLabel;
        private long mTimestampMs;
        private boolean mIsSensitive;
        @Nullable private String mDeviceName;

        /** Sets the label property. */
        @NonNull
        public Builder setLabel(@Nullable String label) {
            mLabel = label;
            return this;
        }

        /** Sets the timestamp property. */
        @NonNull
        public Builder setTimestampMs(long timestampMs) {
            mTimestampMs = timestampMs;
            return this;
        }

        /** Sets the sensitive property. */
        @NonNull
        public Builder setIsSensitive(boolean isSensitive) {
            mIsSensitive = isSensitive;
            return this;
        }

        /** Sets the device name property. */
        @NonNull
        public Builder setDeviceName(@Nullable String deviceName) {
            mDeviceName = deviceName;
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            switch (fieldNumber) {
                case (int) android.companion.EncodedClipDescription.LABEL -> {
                    setLabel(pis.readString(android.companion.EncodedClipDescription.LABEL));
                }
                case (int) android.companion.EncodedClipDescription.TIMESTAMP_MS -> {
                    setTimestampMs(
                            pis.readLong(android.companion.EncodedClipDescription.TIMESTAMP_MS));
                }
                case (int) android.companion.EncodedClipDescription.IS_SENSITIVE -> {
                    setIsSensitive(
                            pis.readBoolean(android.companion.EncodedClipDescription.IS_SENSITIVE));
                }
                case (int) android.companion.EncodedClipDescription.DEVICE_NAME -> {
                    setDeviceName(
                            pis.readString(android.companion.EncodedClipDescription.DEVICE_NAME));
                }
            }
        }

        @Override
        @NonNull
        public EncodedClipDescription build() {
            return new EncodedClipDescription(mLabel, mTimestampMs, mIsSensitive, mDeviceName);
        }
    }
}
