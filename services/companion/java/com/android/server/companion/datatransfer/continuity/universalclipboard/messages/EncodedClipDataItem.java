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
import android.net.Uri;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import com.android.server.companion.datatransfer.continuity.messages.Proto;

import java.io.IOException;
import java.util.Objects;

/** Represents an encoded clip data item proto message. */
public record EncodedClipDataItem(
        @Nullable String text, @Nullable String htmlText, @Nullable Uri uri) implements Proto {

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos);

        if (text != null) {
            pos.write(android.companion.EncodedClipDataItem.TEXT, text);
        }
        if (htmlText != null) {
            pos.write(android.companion.EncodedClipDataItem.HTML_TEXT, htmlText);
        }

        if (uri != null) {
            pos.write(android.companion.EncodedClipDataItem.RAW_URI, uri.toString());
        }
    }

    /** Builder for {@link EncodedClipDataItem}. */
    public static class Builder extends Proto.Builder<EncodedClipDataItem> {
        @Nullable private String mText;
        @Nullable private String mHtmlText;
        @Nullable private String mRawUri;

        /** Sets the text property. */
        @NonNull
        public Builder setText(@Nullable String text) {
            mText = text;
            return this;
        }

        /** Sets the html text property. */
        @NonNull
        public Builder setHtmlText(@Nullable String htmlText) {
            mHtmlText = htmlText;
            return this;
        }

        @NonNull
        public Builder setUri(@Nullable Uri uri) {
            mRawUri = uri == null ? null : uri.toString();
            return this;
        }

        @NonNull
        public Builder setRawUri(@Nullable String rawUri) {
            mRawUri = rawUri;
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            switch (fieldNumber) {
                case (int) android.companion.EncodedClipDataItem.TEXT -> {
                    setText(pis.readString(android.companion.EncodedClipDataItem.TEXT));
                }
                case (int) android.companion.EncodedClipDataItem.HTML_TEXT -> {
                    setHtmlText(pis.readString(android.companion.EncodedClipDataItem.HTML_TEXT));
                }
                case (int) android.companion.EncodedClipDataItem.RAW_URI -> {
                    setUri(
                            Uri.parse(
                                    pis.readString(android.companion.EncodedClipDataItem.RAW_URI)));
                }
            }
        }

        @Override
        @NonNull
        public EncodedClipDataItem build() {
            return new EncodedClipDataItem(
                    mText, mHtmlText, mRawUri == null ? null : Uri.parse(mRawUri));
        }
    }
}
