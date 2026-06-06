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

package com.android.server.companion.datatransfer.continuity.universalclipboard;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ClipData;
import android.content.ClipDescription;
import android.os.PersistableBundle;

import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipData;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Encoder for converting between {@link ClipData} and {@link EncodedClipData}. */
public class ClipDataEncoder {

    private static final String TAG = ClipDataEncoder.class.getSimpleName();

    public ClipDataEncoder() {}

    /** Encodes a {@link ClipData} into an {@link EncodedClipData}. */
    @NonNull
    public EncodedClipData encode(@NonNull ClipData clipData) {
        Objects.requireNonNull(clipData);
        EncodedClipData.Builder encodedClipDataBuilder = new EncodedClipData.Builder();

        ClipDescription description = clipData.getDescription();
        if (description != null) {
            if (description.getLabel() != null) {
                encodedClipDataBuilder.setLabel(description.getLabel().toString());
            }

            if (description.getExtras() != null) {
                encodedClipDataBuilder.setIsSensitive(
                        description
                                .getExtras()
                                .getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false));
            }

            encodedClipDataBuilder.setTimestampMs(description.getTimestamp());
        } else {
            encodedClipDataBuilder.setIsSensitive(false);
            encodedClipDataBuilder.setTimestampMs(System.currentTimeMillis());
        }

        for (int i = 0; i < clipData.getItemCount(); i++) {
            EncodedClipDataItem.Builder itemBuilder = new EncodedClipDataItem.Builder();
            ClipData.Item item = clipData.getItemAt(i);
            if (item.getText() != null) {
                itemBuilder.setText(item.getText().toString());
            }
            if (item.getHtmlText() != null) {
                itemBuilder.setHtmlText(item.getHtmlText());
            }

            encodedClipDataBuilder.addItem(itemBuilder.build());
        }

        return encodedClipDataBuilder.build();
    }

    /** Decodes an {@link EncodedClipData} into a {@link ClipData}. */
    @Nullable
    public ClipData decode(@NonNull EncodedClipData encodedClipData) {
        Objects.requireNonNull(encodedClipData);

        List<EncodedClipDataItem> encodedItems = encodedClipData.items();
        if (encodedItems == null || encodedItems.isEmpty()) {
            return null;
        }

        ArrayList<ClipData.Item> items = new ArrayList<>();
        Set<String> mimeTypes = new HashSet<>();
        for (int i = 0; i < encodedItems.size(); i++) {
            ClipData.Item.Builder clipDataItemBuilder = new ClipData.Item.Builder();
            EncodedClipDataItem item = encodedItems.get(i);
            if (item.text() != null) {
                mimeTypes.add(ClipDescription.MIMETYPE_TEXT_PLAIN);
                clipDataItemBuilder = clipDataItemBuilder.setText(item.text());
            }

            if (item.htmlText() != null) {
                mimeTypes.add(ClipDescription.MIMETYPE_TEXT_HTML);
                clipDataItemBuilder = clipDataItemBuilder.setHtmlText(item.htmlText());
            }

            if (item.uri() != null) {
                mimeTypes.add(ClipDescription.MIMETYPE_TEXT_URILIST);
                clipDataItemBuilder = clipDataItemBuilder.setUri(item.uri());
            }

            items.add(clipDataItemBuilder.build());
        }

        ClipDescription description =
                new ClipDescription(encodedClipData.label(), mimeTypes.toArray(new String[0]));
        description.setTimestamp(encodedClipData.timestampMs());

        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, encodedClipData.isSensitive());
        extras.putBoolean(ClipDescription.EXTRA_IS_REMOTE_DEVICE, true);
        description.setExtras(extras);

        return new ClipData(description, items);
    }
}
