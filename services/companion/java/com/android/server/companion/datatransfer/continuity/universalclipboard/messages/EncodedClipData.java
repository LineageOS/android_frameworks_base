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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Represents an encoded clip data proto message. */
public record EncodedClipData(
        @Nullable String label,
        boolean isSensitive,
        long timestampMs,
        @NonNull List<EncodedClipDataItem> items)
        implements Proto {

    public EncodedClipData {
        items = List.copyOf(Objects.requireNonNull(items));
    }

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos);

        pos.writeString(android.companion.EncodedClipData.LABEL, label);
        pos.write(android.companion.EncodedClipData.IS_SENSITIVE, isSensitive);
        pos.write(android.companion.EncodedClipData.TIMESTAMP_MS, timestampMs);

        for (int i = 0; i < items.size(); i++) {
            Proto.writeField(pos, android.companion.EncodedClipData.ITEMS, items.get(i));
        }
    }

    public static class Builder extends Proto.Builder<EncodedClipData> {
        private String mLabel;
        private boolean mIsSensitive;
        private long mTimestampMs;
        @NonNull private final List<EncodedClipDataItem> mItems = new ArrayList<>();

        @NonNull
        public Builder setLabel(@Nullable String label) {
            mLabel = label;
            return this;
        }

        @NonNull
        public Builder setIsSensitive(boolean isSensitive) {
            mIsSensitive = isSensitive;
            return this;
        }

        @NonNull
        public Builder setTimestampMs(long timestampMs) {
            mTimestampMs = timestampMs;
            return this;
        }

        @NonNull
        public Builder addItem(@NonNull EncodedClipDataItem item) {
            mItems.add(Objects.requireNonNull(item));
            return this;
        }

        @NonNull
        public Builder setItems(@NonNull List<EncodedClipDataItem> items) {
            mItems.clear();
            mItems.addAll(Objects.requireNonNull(items));
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            switch (fieldNumber) {
                case (int) android.companion.EncodedClipData.LABEL -> {
                    setLabel(pis.readString(android.companion.EncodedClipData.LABEL));
                }
                case (int) android.companion.EncodedClipData.IS_SENSITIVE -> {
                    setIsSensitive(pis.readBoolean(android.companion.EncodedClipData.IS_SENSITIVE));
                }
                case (int) android.companion.EncodedClipData.TIMESTAMP_MS -> {
                    setTimestampMs(pis.readLong(android.companion.EncodedClipData.TIMESTAMP_MS));
                }
                case (int) android.companion.EncodedClipData.ITEMS -> {
                    addItem(
                            new EncodedClipDataItem.Builder()
                                    .readFromField(pis, android.companion.EncodedClipData.ITEMS)
                                    .build());
                }
            }
        }

        @Override
        @NonNull
        public EncodedClipData build() {
            return new EncodedClipData(mLabel, mIsSensitive, mTimestampMs, mItems);
        }
    }
}
