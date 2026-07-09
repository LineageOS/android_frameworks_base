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

import static com.android.internal.util.FrameworkStatsLog.TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNKNOWN;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestResultMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.TaskStackBroadcastMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipChangedMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestResponseMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferChunkMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferStartMessage;
import java.io.IOException;
import java.util.Map;
import java.util.function.Supplier;

/** Represents the "TaskContinuityMessage" proto */
public record TaskContinuityMessage(@Nullable Data data) implements Proto {

    /** Interface representing the content of a TaskContinuityMessage. */
    public interface Data extends Proto {
        long getDataField();

        int getTypeForMetrics();
    }

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        if (data == null) {
            return;
        }
        Proto.writeField(pos, data.getDataField(), data);
    }

    public int getTypeForMetrics() {
        if (data == null) {
            return TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNKNOWN;
        }
        return data.getTypeForMetrics();
    }

    static final Map<Long, Supplier<? extends Proto.Builder<? extends Data>>> DATA_BUILDERS =
            Map.of(
                    android.companion.TaskContinuityMessage.TASK_STACK_BROADCAST,
                    TaskStackBroadcastMessage.Builder::new,
                    android.companion.TaskContinuityMessage.HANDOFF_REQUEST,
                    HandoffRequestMessage.Builder::new,
                    android.companion.TaskContinuityMessage.HANDOFF_REQUEST_RESULT,
                    HandoffRequestResultMessage.Builder::new,
                    android.companion.TaskContinuityMessage.UNIVERSAL_CLIPBOARD_CLIP_TRANSFER_START,
                    UniversalClipboardClipTransferStartMessage.Builder::new,
                    android.companion.TaskContinuityMessage.UNIVERSAL_CLIPBOARD_CLIP_TRANSFER_CHUNK,
                    UniversalClipboardClipTransferChunkMessage.Builder::new,
                    android.companion.TaskContinuityMessage.UNIVERSAL_CLIPBOARD_CLIP_CHANGED,
                    UniversalClipboardClipChangedMessage.Builder::new,
                    android.companion.TaskContinuityMessage
                            .UNIVERSAL_CLIPBOARD_CLIP_ITEM_REQUEST_RESPONSE,
                    UniversalClipboardClipItemRequestResponseMessage.Builder::new,
                    android.companion.TaskContinuityMessage.UNIVERSAL_CLIPBOARD_CLIP_ITEM_REQUEST,
                    UniversalClipboardClipItemRequestMessage.Builder::new);

    public static class Builder extends Proto.Builder<TaskContinuityMessage> {
        private Data mData;

        public Builder setData(@Nullable Data data) {
            mData = data;
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            for (Map.Entry<Long, Supplier<? extends Proto.Builder<? extends Data>>> entry :
                    DATA_BUILDERS.entrySet()) {
                long descriptor = entry.getKey();
                if ((int) descriptor == fieldNumber) {
                    setData(entry.getValue().get().readFromField(pis, descriptor).build());
                    return;
                }
            }
        }

        @Override
        public TaskContinuityMessage build() {
            return new TaskContinuityMessage(mData);
        }
    }
}
