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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import com.android.internal.util.FrameworkStatsLog;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestResultMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.TaskStackBroadcastMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipChangedMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferChunkMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferStartMessage;

import java.io.IOException;

/** Represents the "TaskContinuityMessage" proto */
public record TaskContinuityMessage(
        @Nullable TaskStackBroadcastMessage taskStackBroadcastMessage,
        @Nullable HandoffRequestMessage handoffRequestMessage,
        @Nullable HandoffRequestResultMessage handoffRequestResultMessage,
        @Nullable
                UniversalClipboardClipTransferStartMessage
                        universalClipboardClipTransferStartMessage,
        @Nullable
                UniversalClipboardClipTransferChunkMessage
                        universalClipboardClipTransferChunkMessage,
        @Nullable UniversalClipboardClipChangedMessage universalClipboardClipChangedMessage)
        implements Proto {

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        Proto.writeField(
                pos,
                android.companion.TaskContinuityMessage.TASK_STACK_BROADCAST,
                taskStackBroadcastMessage());
        Proto.writeField(
                pos,
                android.companion.TaskContinuityMessage.HANDOFF_REQUEST,
                handoffRequestMessage());
        Proto.writeField(
                pos,
                android.companion.TaskContinuityMessage.HANDOFF_REQUEST_RESULT,
                handoffRequestResultMessage());
        Proto.writeField(
                pos,
                android.companion.TaskContinuityMessage.UNIVERSAL_CLIPBOARD_CLIP_TRANSFER_START,
                universalClipboardClipTransferStartMessage());
        Proto.writeField(
                pos,
                android.companion.TaskContinuityMessage.UNIVERSAL_CLIPBOARD_CLIP_TRANSFER_CHUNK,
                universalClipboardClipTransferChunkMessage());
        Proto.writeField(
                pos,
                android.companion.TaskContinuityMessage.UNIVERSAL_CLIPBOARD_CLIP_CHANGED,
                universalClipboardClipChangedMessage());
    }

    public int getTypeForMetrics() {
        if (taskStackBroadcastMessage() != null) {
            return FrameworkStatsLog
                    .TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_TASK_STACK_BROADCAST;
        } else if (handoffRequestMessage() != null) {
            return FrameworkStatsLog
                    .TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_HANDOFF_REQUEST;
        } else if (handoffRequestResultMessage() != null) {
            return FrameworkStatsLog
                    .TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_HANDOFF_REQUEST_RESULT;
        } else if (universalClipboardClipTransferStartMessage() != null) {
            return FrameworkStatsLog
                    .TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNIVERSAL_CLIPBOARD_METADATA;
        } else if (universalClipboardClipTransferChunkMessage() != null) {
            return FrameworkStatsLog
                    .TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNIVERSAL_CLIPBOARD_CHUNK;
        } else {
            return FrameworkStatsLog
                    .TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNKNOWN;
        }
    }

    public static class Builder extends Proto.Builder<TaskContinuityMessage> {
        private HandoffRequestMessage mHandoffRequestMessage;
        private HandoffRequestResultMessage mHandoffRequestResultMessage;
        private TaskStackBroadcastMessage mTaskStackBroadcastMessage;
        private UniversalClipboardClipTransferStartMessage
                mUniversalClipboardClipTransferStartMessage;
        private UniversalClipboardClipTransferChunkMessage
                mUniversalClipboardClipTransferChunkMessage;
        private UniversalClipboardClipChangedMessage mUniversalClipboardClipChangedMessage;

        public Builder setHandoffRequestMessage(
                @NonNull HandoffRequestMessage handoffRequestMessage) {
            mHandoffRequestMessage = handoffRequestMessage;
            mHandoffRequestResultMessage = null;
            mTaskStackBroadcastMessage = null;
            mUniversalClipboardClipTransferStartMessage = null;
            mUniversalClipboardClipTransferChunkMessage = null;
            mUniversalClipboardClipChangedMessage = null;
            return this;
        }

        public Builder setHandoffRequestResultMessage(
                @NonNull HandoffRequestResultMessage handoffRequestResultMessage) {
            mHandoffRequestMessage = null;
            mHandoffRequestResultMessage = handoffRequestResultMessage;
            mTaskStackBroadcastMessage = null;
            mUniversalClipboardClipTransferStartMessage = null;
            mUniversalClipboardClipTransferChunkMessage = null;
            mUniversalClipboardClipChangedMessage = null;
            return this;
        }

        public Builder setTaskStackBroadcastMessage(
                @NonNull TaskStackBroadcastMessage taskStackBroadcastMessage) {
            mHandoffRequestMessage = null;
            mHandoffRequestResultMessage = null;
            mTaskStackBroadcastMessage = taskStackBroadcastMessage;
            mUniversalClipboardClipTransferStartMessage = null;
            mUniversalClipboardClipTransferChunkMessage = null;
            mUniversalClipboardClipChangedMessage = null;
            return this;
        }

        public Builder setUniversalClipboardClipTransferStartMessage(
                @NonNull
                        UniversalClipboardClipTransferStartMessage
                                universalClipboardClipTransferStartMessage) {
            mHandoffRequestMessage = null;
            mHandoffRequestResultMessage = null;
            mTaskStackBroadcastMessage = null;
            mUniversalClipboardClipTransferStartMessage =
                    universalClipboardClipTransferStartMessage;
            mUniversalClipboardClipTransferChunkMessage = null;
            mUniversalClipboardClipChangedMessage = null;
            return this;
        }

        public Builder setUniversalClipboardClipTransferChunkMessage(
                @NonNull
                        UniversalClipboardClipTransferChunkMessage
                                universalClipboardClipTransferChunkMessage) {
            mHandoffRequestMessage = null;
            mHandoffRequestResultMessage = null;
            mTaskStackBroadcastMessage = null;
            mUniversalClipboardClipTransferStartMessage = null;
            mUniversalClipboardClipTransferChunkMessage =
                    universalClipboardClipTransferChunkMessage;
            mUniversalClipboardClipChangedMessage = null;
            return this;
        }

        public Builder setUniversalClipboardClipChangedMessage(
                @NonNull
                        UniversalClipboardClipChangedMessage universalClipboardClipChangedMessage) {
            mHandoffRequestMessage = null;
            mHandoffRequestResultMessage = null;
            mTaskStackBroadcastMessage = null;
            mUniversalClipboardClipTransferStartMessage = null;
            mUniversalClipboardClipTransferChunkMessage = null;
            mUniversalClipboardClipChangedMessage = universalClipboardClipChangedMessage;
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            switch (fieldNumber) {
                case (int) android.companion.TaskContinuityMessage.TASK_STACK_BROADCAST ->
                        setTaskStackBroadcastMessage(
                                new TaskStackBroadcastMessage.Builder()
                                        .readFromField(
                                                pis,
                                                android.companion.TaskContinuityMessage
                                                        .TASK_STACK_BROADCAST)
                                        .build());
                case (int) android.companion.TaskContinuityMessage.HANDOFF_REQUEST ->
                        setHandoffRequestMessage(
                                new HandoffRequestMessage.Builder()
                                        .readFromField(
                                                pis,
                                                android.companion.TaskContinuityMessage
                                                        .HANDOFF_REQUEST)
                                        .build());
                case (int) android.companion.TaskContinuityMessage.HANDOFF_REQUEST_RESULT ->
                        setHandoffRequestResultMessage(
                                new HandoffRequestResultMessage.Builder()
                                        .readFromField(
                                                pis,
                                                android.companion.TaskContinuityMessage
                                                        .HANDOFF_REQUEST_RESULT)
                                        .build());
                case (int)
                                android.companion.TaskContinuityMessage
                                        .UNIVERSAL_CLIPBOARD_CLIP_TRANSFER_START ->
                        setUniversalClipboardClipTransferStartMessage(
                                new UniversalClipboardClipTransferStartMessage.Builder()
                                        .readFromField(
                                                pis,
                                                android.companion.TaskContinuityMessage
                                                        .UNIVERSAL_CLIPBOARD_CLIP_TRANSFER_START)
                                        .build());
                case (int)
                                android.companion.TaskContinuityMessage
                                        .UNIVERSAL_CLIPBOARD_CLIP_TRANSFER_CHUNK ->
                        setUniversalClipboardClipTransferChunkMessage(
                                new UniversalClipboardClipTransferChunkMessage.Builder()
                                        .readFromField(
                                                pis,
                                                android.companion.TaskContinuityMessage
                                                        .UNIVERSAL_CLIPBOARD_CLIP_TRANSFER_CHUNK)
                                        .build());
                case (int)
                                android.companion.TaskContinuityMessage
                                        .UNIVERSAL_CLIPBOARD_CLIP_CHANGED ->
                        setUniversalClipboardClipChangedMessage(
                                new UniversalClipboardClipChangedMessage.Builder()
                                        .readFromField(
                                                pis,
                                                android.companion.TaskContinuityMessage
                                                        .UNIVERSAL_CLIPBOARD_CLIP_CHANGED)
                                        .build());
            }
        }

        @Override
        public TaskContinuityMessage build() {
            return new TaskContinuityMessage(
                    mTaskStackBroadcastMessage,
                    mHandoffRequestMessage,
                    mHandoffRequestResultMessage,
                    mUniversalClipboardClipTransferStartMessage,
                    mUniversalClipboardClipTransferChunkMessage,
                    mUniversalClipboardClipChangedMessage);
        }
    }
}
