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

package com.android.server.companion.datatransfer.continuity.handoff.messages;

import static com.android.internal.util.FrameworkStatsLog.TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNKNOWN;

import android.annotation.NonNull;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;


import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;

import java.io.IOException;
import java.util.Objects;

/** Deserialized version of the {@link TaskStackSubscriptionUpdateMessage} proto. */
public record TaskStackSubscriptionUpdateMessage(@NonNull SubscriptionType subscriptionType)
        implements TaskContinuityMessage.Data {

    public TaskStackSubscriptionUpdateMessage {
        Objects.requireNonNull(subscriptionType);
    }

    @Override
    public long getDataField() {
        return android.companion.TaskContinuityMessage.TASK_STACK_SUBSCRIPTION_UPDATE;
    }

    @Override
    public int getTypeForMetrics() {
        // TODO(b/534352097): Add a new metric to log this message type.
        return TASK_CONTINUITY_MESSAGE_SENT__MESSAGE_TYPE__TASK_CONTINUITY_MESSAGE_TYPE_UNKNOWN;
    }

    public static class Builder extends Proto.Builder<TaskStackSubscriptionUpdateMessage> {
        private SubscriptionType mSubscriptionType = SubscriptionType.NONE;

        @NonNull
        public Builder setSubscriptionType(@NonNull SubscriptionType subscriptionType) {
            this.mSubscriptionType = Objects.requireNonNull(subscriptionType);
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            Objects.requireNonNull(pis);
            switch (fieldNumber) {
                case (int) android.companion.TaskStackSubscriptionUpdateMessage.SUBSCRIPTION_TYPE ->
                        setSubscriptionType(
                                SubscriptionType.fromValue(
                                        pis.readInt(
                                                android.companion.TaskStackSubscriptionUpdateMessage
                                                        .SUBSCRIPTION_TYPE)));
            }
        }

        @Override
        public TaskStackSubscriptionUpdateMessage build() {
            return new TaskStackSubscriptionUpdateMessage(mSubscriptionType);
        }
    }

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos)
                .write(
                        android.companion.TaskStackSubscriptionUpdateMessage.SUBSCRIPTION_TYPE,
                        subscriptionType().getValue());
    }
}
