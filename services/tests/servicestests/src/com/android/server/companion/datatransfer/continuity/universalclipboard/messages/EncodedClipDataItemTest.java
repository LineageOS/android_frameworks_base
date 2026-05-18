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

import android.net.Uri;

import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.server.companion.datatransfer.continuity.messages.ProtoTest;

import org.junit.Test;

public class EncodedClipDataItemTest extends ProtoTest<EncodedClipDataItem> {
    @Override
    protected Proto.Builder<EncodedClipDataItem> newBuilder() {
        return new EncodedClipDataItem.Builder();
    }

    @Test
    public void testWriteAndRead_roundTrip_works_allFields() throws Exception {
        verifyRoundTrip(
                new EncodedClipDataItem.Builder()
                        .setText("hello world")
                        .setHtmlText("<p>hello world</p>")
                        .setUri(Uri.parse("https://www.google.com"))
                        .build());
    }

    @Test
    public void testWriteAndRead_roundTrip_works_onlyText() throws Exception {
        verifyRoundTrip(new EncodedClipDataItem.Builder().setText("hello world").build());
    }

    @Test
    public void testWriteAndRead_roundTrip_works_onlyHtmlText() throws Exception {
        verifyRoundTrip(
                new EncodedClipDataItem.Builder().setHtmlText("<p>hello world</p>").build());
    }

    @Test
    public void testWriteAndRead_roundTrip_works_onlyUri() throws Exception {
        verifyRoundTrip(
                new EncodedClipDataItem.Builder()
                        .setUri(Uri.parse("https://www.google.com"))
                        .build());
    }

    @Test
    public void testWriteAndRead_roundTrip_works_empty() throws Exception {
        verifyRoundTrip(new EncodedClipDataItem.Builder().build());
    }
}
