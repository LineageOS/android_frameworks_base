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

import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public class ClipDataEncoder {

    private static final String TAG = ClipDataEncoder.class.getSimpleName();

    public ClipDataEncoder() {}

    /** Encodes a {@link ClipData.Item} into an {@link EncodedClipDataItem}. */
    @NonNull
    public EncodedClipDataItem encode(@NonNull ClipData.Item item) {
        Objects.requireNonNull(item);
        EncodedClipDataItem.Builder encodedClipDataItemBuilder = new EncodedClipDataItem.Builder();
        if (item.getText() != null) {
            encodedClipDataItemBuilder.setText(item.getText().toString());
        }
        if (item.getHtmlText() != null) {
            encodedClipDataItemBuilder.setHtmlText(item.getHtmlText());
        }
        return encodedClipDataItemBuilder.build();
    }

    /** Decodes clip details into a {@link ClipData}. */
    @Nullable
    public ClipData decode(
            @NonNull EncodedClipDescription encodedDescription,
            @NonNull List<EncodedClipDataItem> encodedItems) {
        Objects.requireNonNull(encodedDescription);
        Objects.requireNonNull(encodedItems);

        if (encodedItems == null || encodedItems.isEmpty()) {
            return null;
        }

        ArrayList<ClipData.Item> items = new ArrayList<>();
        Set<String> mimeTypes = new HashSet<>();
        for (int i = 0; i < encodedItems.size(); i++) {
            EncodedClipDataItem item = encodedItems.get(i);
            boolean hasText = item.text() != null;
            boolean hasHtml = item.htmlText() != null;
            if (!hasText && !hasHtml) {
                continue;
            }
            if (hasText) {
                mimeTypes.add(ClipDescription.MIMETYPE_TEXT_PLAIN);
            }
            if (hasHtml) {
                mimeTypes.add(ClipDescription.MIMETYPE_TEXT_HTML);
            }
            items.add(decode(item));
        }

        if (items.isEmpty()) {
            return null;
        }

        ClipDescription description =
                new ClipDescription(encodedDescription.label(), mimeTypes.toArray(new String[0]));
        description.setTimestamp(encodedDescription.timestampMs());
        description.setIsRemoteClipboard(true);
        description.setSourceDeviceName(encodedDescription.deviceName());

        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, encodedDescription.isSensitive());
        extras.putBoolean(ClipDescription.EXTRA_IS_REMOTE_DEVICE, true);
        description.setExtras(extras);

        return new ClipData(description, items);
    }

    /** Decodes an {@link EncodedClipDataItem} into a {@link ClipData.Item}. */
    @NonNull
    public ClipData.Item decode(@NonNull EncodedClipDataItem item) {
        Objects.requireNonNull(item);
        ClipData.Item.Builder clipDataItemBuilder = new ClipData.Item.Builder();
        if (item.text() != null) {
            clipDataItemBuilder.setText(item.text());
        }
        if (item.htmlText() != null) {
            clipDataItemBuilder.setHtmlText(item.htmlText());
        }
        return clipDataItemBuilder.build();
    }
}
