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
import android.annotation.Nullable;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;
import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import java.io.IOException;
import java.util.Objects;

public record UniversalClipboardClipItemRequestResponseMessage(
        @NonNull EncodedClipDescription description,
        int itemId,
        @Nullable EncodedClipDataItem item,
        @Nullable FailureCode failureCode)
        implements TaskContinuityMessage.Data {

    public enum FailureCode {
        UNSPECIFIED(0),
        CURRENT_CLIP_DOES_NOT_MATCH(1),
        ITEM_ID_NOT_FOUND(2);

        private final int mValue;

        FailureCode(int value) {
            mValue = value;
        }

        public int getValue() {
            return mValue;
        }

        @Nullable
        public static FailureCode fromValue(int value) {
            for (FailureCode code : values()) {
                if (code.mValue == value) {
                    return code;
                }
            }
            return null;
        }
    }

    public UniversalClipboardClipItemRequestResponseMessage {
        Objects.requireNonNull(description);
        if (item != null && failureCode != null) {
            throw new IllegalArgumentException("Cannot set both item and failureCode");
        }
    }

    @Override
    public long getDataField() {
        return android.companion.TaskContinuityMessage
                        .UNIVERSAL_CLIPBOARD_CLIP_ITEM_REQUEST_RESPONSE;
    }

    @Override
    public int getTypeForMetrics() {
        return TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNKNOWN;
    }

    public static class Builder
            extends Proto.Builder<UniversalClipboardClipItemRequestResponseMessage> {
        private EncodedClipDescription mDescription = new EncodedClipDescription.Builder().build();
        private int mItemId = 0;
        private EncodedClipDataItem mItem;
        private FailureCode mFailureCode = FailureCode.UNSPECIFIED;

        public Builder setDescription(@NonNull EncodedClipDescription description) {
            mDescription = Objects.requireNonNull(description);
            return this;
        }

        public Builder setItemId(int itemId) {
            mItemId = itemId;
            return this;
        }

        public Builder setItem(@Nullable EncodedClipDataItem item) {
            mItem = item;
            if (item != null) {
                mFailureCode = null;
            }
            return this;
        }

        public Builder setFailureCode(@Nullable FailureCode failureCode) {
            mFailureCode = failureCode;
            if (failureCode != null) {
                mItem = null;
            }
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            switch (fieldNumber) {
                case (int)
                                android.companion.UniversalClipboardClipItemRequestResponseMessage
                                        .DESCRIPTION -> {
                    setDescription(
                            new EncodedClipDescription.Builder()
                                    .readFromField(
                                            pis,
                                            android.companion
                                                    .UniversalClipboardClipItemRequestResponseMessage
                                                    .DESCRIPTION)
                                    .build());
                }
                case (int)
                                android.companion.UniversalClipboardClipItemRequestResponseMessage
                                        .ITEM_ID -> {
                    setItemId(
                            pis.readInt(
                                    android.companion
                                            .UniversalClipboardClipItemRequestResponseMessage
                                            .ITEM_ID));
                }
                case (int)
                                android.companion.UniversalClipboardClipItemRequestResponseMessage
                                        .ITEM -> {
                    setItem(
                            new EncodedClipDataItem.Builder()
                                    .readFromField(
                                            pis,
                                            android.companion
                                                    .UniversalClipboardClipItemRequestResponseMessage
                                                    .ITEM)
                                    .build());
                }
                case (int)
                                android.companion.UniversalClipboardClipItemRequestResponseMessage
                                        .FAILURE_CODE -> {
                    setFailureCode(
                            FailureCode.fromValue(
                                    pis.readInt(
                                            android.companion
                                                    .UniversalClipboardClipItemRequestResponseMessage
                                                    .FAILURE_CODE)));
                }
            }
        }

        @Override
        @NonNull
        public UniversalClipboardClipItemRequestResponseMessage build() {
            return new UniversalClipboardClipItemRequestResponseMessage(
                    mDescription, mItemId, mItem, mFailureCode);
        }
    }

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos);

        Proto.writeField(
                pos,
                android.companion.UniversalClipboardClipItemRequestResponseMessage.DESCRIPTION,
                description());
        pos.write(
                android.companion.UniversalClipboardClipItemRequestResponseMessage.ITEM_ID,
                itemId());
        Proto.writeField(
                pos,
                android.companion.UniversalClipboardClipItemRequestResponseMessage.ITEM,
                item());
        if (failureCode() != null) {
            pos.write(
                    android.companion.UniversalClipboardClipItemRequestResponseMessage.FAILURE_CODE,
                    failureCode().getValue());
        }
    }
}
