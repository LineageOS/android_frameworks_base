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

import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.server.companion.datatransfer.continuity.messages.ProtoTest;
import org.junit.Test;

public class UniversalClipboardClipChangedMessageTest
        extends ProtoTest<UniversalClipboardClipChangedMessage> {

    @Override
    protected Proto.Builder<UniversalClipboardClipChangedMessage> newBuilder() {
        return new UniversalClipboardClipChangedMessage.Builder();
    }

    @Test
    public void testRoundTrip_populated() throws Exception {
        EncodedClipDescription description =
                new EncodedClipDescription.Builder()
                        .setLabel("label")
                        .setIsSensitive(true)
                        .setTimestampMs(123456789L)
                        .build();

        UniversalClipboardClipChangedMessage value =
                new UniversalClipboardClipChangedMessage.Builder()
                        .setDescription(description)
                        .build();

        verifyRoundTrip(value);
    }
}
