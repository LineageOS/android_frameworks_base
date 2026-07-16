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

import static com.android.internal.util.FrameworkStatsLog.TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNKNOWN;

import android.annotation.NonNull;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;

import java.io.IOException;
import java.util.Objects;

public record UniversalClipboardClipChangedMessage(
        @NonNull EncodedClipDescription description, int itemCount)
        implements TaskContinuityMessage.Data {

    public UniversalClipboardClipChangedMessage {
        Objects.requireNonNull(description);
    }

    @Override
    public long getDataField() {
        return android.companion.TaskContinuityMessage.UNIVERSAL_CLIPBOARD_CLIP_CHANGED;
    }

    @Override
    public int getTypeForMetrics() {
        return TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNKNOWN;
    }

    public static class Builder extends Proto.Builder<UniversalClipboardClipChangedMessage> {
        private EncodedClipDescription description = new EncodedClipDescription.Builder().build();
        private int itemCount;

        public UniversalClipboardClipChangedMessage.Builder setDescription(
                @NonNull EncodedClipDescription description) {
            this.description = Objects.requireNonNull(description);
            return this;
        }

        public UniversalClipboardClipChangedMessage.Builder setItemCount(int itemCount) {
            this.itemCount = itemCount;
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            switch (fieldNumber) {
                case (int) android.companion.UniversalClipboardClipChangedMessage.DESCRIPTION -> {
                    setDescription(
                            new EncodedClipDescription.Builder()
                                    .readFromField(
                                            pis,
                                            android.companion.UniversalClipboardClipChangedMessage
                                                    .DESCRIPTION)
                                    .build());
                }
                case (int) android.companion.UniversalClipboardClipChangedMessage.ITEM_COUNT -> {
                    setItemCount(
                            pis.readInt(
                                    android.companion.UniversalClipboardClipChangedMessage
                                            .ITEM_COUNT));
                }
            }
        }

        @Override
        public UniversalClipboardClipChangedMessage build() {
            return new UniversalClipboardClipChangedMessage(description, itemCount);
        }
    }

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos);

        Proto.writeField(
                pos,
                android.companion.UniversalClipboardClipChangedMessage.DESCRIPTION,
                description);
        pos.write(android.companion.UniversalClipboardClipChangedMessage.ITEM_COUNT, itemCount);
    }
}
