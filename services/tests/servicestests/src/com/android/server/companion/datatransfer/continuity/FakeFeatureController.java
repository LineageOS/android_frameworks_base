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

package com.android.server.companion.datatransfer.continuity;

import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestResultMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.TaskStackBroadcastMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipChangedMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestResponseMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferChunkMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferStartMessage;

import java.util.ArrayList;
import java.util.List;

class FakeFeatureController extends FeatureController {

    public int mOnEnabledCallCount = 0;
    public int mOnDisabledCallCount = 0;
    public List<TaskStackBroadcastMessage> mTaskStackBroadcastMessages = new ArrayList<>();
    public List<HandoffRequestMessage> mHandoffRequestMessages = new ArrayList<>();
    public List<HandoffRequestResultMessage> mHandoffRequestResultMessages = new ArrayList<>();
    public List<UniversalClipboardClipTransferStartMessage>
            mUniversalClipboardClipTransferStartMessage = new ArrayList<>();
    public List<UniversalClipboardClipTransferChunkMessage>
            mUniversalClipboardClipTransferChunkMessage = new ArrayList<>();
    public List<UniversalClipboardClipChangedMessage> mUniversalClipboardClipChangedMessages =
            new ArrayList<>();
    public List<UniversalClipboardClipItemRequestResponseMessage>
            mUniversalClipboardClipItemRequestResponseMessages = new ArrayList<>();

    public FakeFeatureController(int userId, TaskContinuityMessenger messenger) {
        super(userId, messenger);
    }

    @Override
    protected String getTag() {
        return "FakeFeatureController";
    }

    @Override
    protected void onEnabled() {
        mOnEnabledCallCount++;
    }

    @Override
    public void onDisabled() {
        mOnDisabledCallCount++;
    }

    @Override
    public void onTaskStackBroadcastMessageReceived(
            int associationId, TaskStackBroadcastMessage taskStackBroadcastMessage) {
        mTaskStackBroadcastMessages.add(taskStackBroadcastMessage);
    }

    @Override
    public void onHandoffRequestMessageReceived(
            int associationId, HandoffRequestMessage handoffRequestMessage) {
        mHandoffRequestMessages.add(handoffRequestMessage);
    }

    @Override
    public void onHandoffRequestResultMessageReceived(
            int associationId, HandoffRequestResultMessage handoffRequestResultMessage) {
        mHandoffRequestResultMessages.add(handoffRequestResultMessage);
    }

    @Override
    public void onUniversalClipboardClipTransferStartMessageReceived(
            int associationId, UniversalClipboardClipTransferStartMessage metadata) {
        mUniversalClipboardClipTransferStartMessage.add(metadata);
    }

    @Override
    public void onUniversalClipboardClipTransferChunkMessageReceived(
            int associationId, UniversalClipboardClipTransferChunkMessage chunkData) {
        mUniversalClipboardClipTransferChunkMessage.add(chunkData);
    }

    @Override
    public void onUniversalClipboardClipChangedMessageReceived(
            int associationId, UniversalClipboardClipChangedMessage clipChanged) {
        mUniversalClipboardClipChangedMessages.add(clipChanged);
    }

    @Override
    public void onUniversalClipboardClipItemRequestResponseMessageReceived(
            int associationId, UniversalClipboardClipItemRequestResponseMessage message) {
        mUniversalClipboardClipItemRequestResponseMessages.add(message);
    }
}
