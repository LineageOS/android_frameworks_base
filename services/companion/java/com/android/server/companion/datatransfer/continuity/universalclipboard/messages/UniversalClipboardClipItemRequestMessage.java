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

public record UniversalClipboardClipItemRequestMessage(
        @NonNull EncodedClipDescription description, int itemId)
        implements TaskContinuityMessage.Data {

    public UniversalClipboardClipItemRequestMessage {
        Objects.requireNonNull(description);
    }

    @Override
    public long getDataField() {
        return android.companion.TaskContinuityMessage.UNIVERSAL_CLIPBOARD_CLIP_ITEM_REQUEST;
    }

    @Override
    public int getTypeForMetrics() {
        return TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNKNOWN;
    }

    public static class Builder extends Proto.Builder<UniversalClipboardClipItemRequestMessage> {
        private EncodedClipDescription mDescription;
        private int mItemId = 0;

        public UniversalClipboardClipItemRequestMessage.Builder setDescription(
                @NonNull EncodedClipDescription description) {
            mDescription = description;
            return this;
        }

        public UniversalClipboardClipItemRequestMessage.Builder setItemId(int itemId) {
            mItemId = itemId;
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            switch (fieldNumber) {
                case (int)
                                android.companion.UniversalClipboardClipItemRequestMessage
                                        .DESCRIPTION -> {
                    setDescription(
                            new EncodedClipDescription.Builder()
                                    .readFromField(
                                            pis,
                                            android.companion
                                                    .UniversalClipboardClipItemRequestMessage
                                                    .DESCRIPTION)
                                    .build());
                }
                case (int) android.companion.UniversalClipboardClipItemRequestMessage.ITEM_ID -> {
                    setItemId(
                            pis.readInt(
                                    android.companion.UniversalClipboardClipItemRequestMessage
                                            .ITEM_ID));
                }
            }
        }

        @Override
        public UniversalClipboardClipItemRequestMessage build() {
            return new UniversalClipboardClipItemRequestMessage(mDescription, mItemId);
        }
    }

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos);

        Proto.writeField(
                pos,
                android.companion.UniversalClipboardClipItemRequestMessage.DESCRIPTION,
                description());
        pos.write(android.companion.UniversalClipboardClipItemRequestMessage.ITEM_ID, itemId());
    }
}
