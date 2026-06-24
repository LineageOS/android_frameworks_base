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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Represents an encoded clip data proto message. */
public record EncodedClipData(
        @NonNull EncodedClipDescription description, @NonNull List<EncodedClipDataItem> items)
        implements Proto {

    public EncodedClipData {
        Objects.requireNonNull(description);
        items = List.copyOf(Objects.requireNonNull(items));
    }

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos);

        Proto.writeField(pos, android.companion.EncodedClipData.DESCRIPTION, description);

        for (int i = 0; i < items.size(); i++) {
            Proto.writeField(pos, android.companion.EncodedClipData.ITEMS, items.get(i));
        }
    }

    public static class Builder extends Proto.Builder<EncodedClipData> {
        private EncodedClipDescription mDescription = new EncodedClipDescription.Builder().build();
        @NonNull private final List<EncodedClipDataItem> mItems = new ArrayList<>();

        @NonNull
        public Builder setDescription(@NonNull EncodedClipDescription description) {
            Objects.requireNonNull(description);
            mDescription = description;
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
                case (int) android.companion.EncodedClipData.DESCRIPTION -> {
                    setDescription(
                            new EncodedClipDescription.Builder()
                                    .readFromField(
                                            pis, android.companion.EncodedClipData.DESCRIPTION)
                                    .build());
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
            return new EncodedClipData(mDescription, mItems);
        }
    }
}
