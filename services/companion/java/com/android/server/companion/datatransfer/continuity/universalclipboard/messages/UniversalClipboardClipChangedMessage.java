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

public record UniversalClipboardClipChangedMessage(long creationTimestampMs) implements Proto {

    public static class Builder extends Proto.Builder<UniversalClipboardClipChangedMessage> {
        private long creationTimestampMs = 0L;

        public UniversalClipboardClipChangedMessage.Builder setCreationTimestampMs(
                long creationTimestampMs) {
            this.creationTimestampMs = creationTimestampMs;
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            switch (fieldNumber) {
                case (int)
                                android.companion.UniversalClipboardClipChangedMessage
                                        .CREATION_TIMESTAMP_MS -> {
                    setCreationTimestampMs(
                            pis.readLong(
                                    android.companion.UniversalClipboardClipChangedMessage
                                            .CREATION_TIMESTAMP_MS));
                }
            }
        }

        @Override
        public UniversalClipboardClipChangedMessage build() {
            return new UniversalClipboardClipChangedMessage(creationTimestampMs);
        }
    }

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos);

        pos.write(
                android.companion.UniversalClipboardClipChangedMessage.CREATION_TIMESTAMP_MS,
                creationTimestampMs());
    }
}
