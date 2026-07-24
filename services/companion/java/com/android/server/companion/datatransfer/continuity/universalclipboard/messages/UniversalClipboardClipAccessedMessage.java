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

import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.internal.util.FrameworkStatsLog;

import java.io.IOException;
import java.util.Objects;

public record UniversalClipboardClipAccessedMessage(
        @NonNull String deviceName, @NonNull String appName, long timestamp, int accessType)
        implements TaskContinuityMessage.Data {

    @Override
    public long getDataField() {
        return android.companion.TaskContinuityMessage.UNIVERSAL_CLIPBOARD_CLIP_ACCESSED;
    }

    @Override
    public int getTypeForMetrics() {
        return FrameworkStatsLog.TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNIVERSAL_CLIPBOARD_CLIP_ACCESSED;
    }

    public UniversalClipboardClipAccessedMessage {
        Objects.requireNonNull(deviceName);
        Objects.requireNonNull(appName);
    }

    public static class Builder extends Proto.Builder<UniversalClipboardClipAccessedMessage> {
        private String deviceName = "";
        private String appName = "";
        private long timestamp = 0;
        private int accessType = android.companion.UniversalClipboardClipAccessedMessage.UNKNOWN;

        public UniversalClipboardClipAccessedMessage.Builder setDeviceName(
                @NonNull String deviceName) {
            this.deviceName = Objects.requireNonNull(deviceName);
            return this;
        }

        public UniversalClipboardClipAccessedMessage.Builder setAppName(@NonNull String appName) {
            this.appName = Objects.requireNonNull(appName);
            return this;
        }

        public UniversalClipboardClipAccessedMessage.Builder setTimestamp(long timestamp) {
            this.timestamp = timestamp;
            return this;
        }

        public UniversalClipboardClipAccessedMessage.Builder setAccessType(int accessType) {
            this.accessType = accessType;
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            switch (fieldNumber) {
                case (int) android.companion.UniversalClipboardClipAccessedMessage.DEVICE_NAME -> {
                    setDeviceName(
                            pis.readString(
                                    android.companion.UniversalClipboardClipAccessedMessage
                                            .DEVICE_NAME));
                }
                case (int) android.companion.UniversalClipboardClipAccessedMessage.APP_NAME -> {
                    setAppName(
                            pis.readString(
                                    android.companion.UniversalClipboardClipAccessedMessage
                                            .APP_NAME));
                }
                case (int) android.companion.UniversalClipboardClipAccessedMessage.TIMESTAMP -> {
                    setTimestamp(
                            pis.readLong(
                                    android.companion.UniversalClipboardClipAccessedMessage
                                            .TIMESTAMP));
                }
                case (int) android.companion.UniversalClipboardClipAccessedMessage.ACCESS_TYPE -> {
                    setAccessType(
                            pis.readInt(
                                    android.companion.UniversalClipboardClipAccessedMessage
                                            .ACCESS_TYPE));
                }
            }
        }

        @Override
        public UniversalClipboardClipAccessedMessage build() {
            return new UniversalClipboardClipAccessedMessage(
                    deviceName, appName, timestamp, accessType);
        }
    }

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos);

        pos.write(
                android.companion.UniversalClipboardClipAccessedMessage.DEVICE_NAME, deviceName());
        pos.write(android.companion.UniversalClipboardClipAccessedMessage.APP_NAME, appName());
        pos.write(android.companion.UniversalClipboardClipAccessedMessage.TIMESTAMP, timestamp());
        pos.write(
                android.companion.UniversalClipboardClipAccessedMessage.ACCESS_TYPE, accessType());
    }
}
