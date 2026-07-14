/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.companion.datatransfer.continuity.messages;

import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestResultMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.RemoteTaskInfo;
import com.android.server.companion.datatransfer.continuity.handoff.messages.TaskStackBroadcastMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipChangedMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferChunkMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferStartMessage;

import org.junit.Test;

public class TaskContinuityMessageTest extends ProtoTest<TaskContinuityMessage> {
    @Override
    protected TaskContinuityMessage.Builder newBuilder() {
        return new TaskContinuityMessage.Builder();
    }

    @Test
    public void testRoundTrip_allDataBuilders_work() throws Exception {
        RemoteTaskInfo remoteTaskInfo = new RemoteTaskInfo.Builder().setId(1).build();

        verifyRoundTrip(new TaskContinuityMessage.Builder().setData(
                new TaskStackBroadcastMessage.Builder()
                        .addRemoteTask(remoteTaskInfo)
                        .build())
                .build());
        verifyRoundTrip(new TaskContinuityMessage.Builder().setData(
                new HandoffRequestMessage.Builder().setTaskId(1).build()).build());
        verifyRoundTrip(new TaskContinuityMessage.Builder().setData(
                new HandoffRequestResultMessage.Builder().setTaskId(1).build()).build());
        verifyRoundTrip(new TaskContinuityMessage.Builder().setData(
                new UniversalClipboardClipTransferStartMessage.Builder()
                        .setTransferId("1")
                        .build())
                .build());
        verifyRoundTrip(new TaskContinuityMessage.Builder().setData(
                new UniversalClipboardClipTransferChunkMessage.Builder()
                        .setTransferId("1")
                        .build())
                .build());
        verifyRoundTrip(new TaskContinuityMessage.Builder().setData(
                new UniversalClipboardClipChangedMessage.Builder()
                        .setDescription(new EncodedClipDescription.Builder().setTimestampMs(1).build())
                        .build())
                .build());
    }
}
