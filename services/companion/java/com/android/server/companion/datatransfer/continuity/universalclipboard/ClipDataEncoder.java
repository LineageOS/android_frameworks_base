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
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;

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
        EncodedClipDescription.Builder encodedClipDescriptionBuilder =
                new EncodedClipDescription.Builder();
        if (description != null) {
            if (description.getLabel() != null) {
                encodedClipDescriptionBuilder.setLabel(description.getLabel().toString());
            }

            if (description.getExtras() != null) {
                encodedClipDescriptionBuilder.setIsSensitive(
                        description
                                .getExtras()
                                .getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false));
            }

            encodedClipDescriptionBuilder.setTimestampMs(description.getTimestamp());
        } else {
            encodedClipDescriptionBuilder.setIsSensitive(false);
            encodedClipDescriptionBuilder.setTimestampMs(System.currentTimeMillis());
        }
        encodedClipDataBuilder.setDescription(encodedClipDescriptionBuilder.build());

        for (int i = 0; i < clipData.getItemCount(); i++) {
            encodedClipDataBuilder.addItem(encode(clipData.getItemAt(i)));
        }

        return encodedClipDataBuilder.build();
    }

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
        if (item.getUri() != null) {
            encodedClipDataItemBuilder.setUri(item.getUri());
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
            if (item.text() != null) {
                mimeTypes.add(ClipDescription.MIMETYPE_TEXT_PLAIN);
            }

            if (item.htmlText() != null) {
                mimeTypes.add(ClipDescription.MIMETYPE_TEXT_HTML);
            }

            if (item.uri() != null) {
                mimeTypes.add(ClipDescription.MIMETYPE_TEXT_URILIST);
            }

            items.add(decode(item));
        }

        ClipDescription description =
                new ClipDescription(encodedDescription.label(), mimeTypes.toArray(new String[0]));
        description.setTimestamp(encodedDescription.timestampMs());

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
        if (item.uri() != null) {
            clipDataItemBuilder.setUri(item.uri());
        }
        return clipDataItemBuilder.build();
    }
}
