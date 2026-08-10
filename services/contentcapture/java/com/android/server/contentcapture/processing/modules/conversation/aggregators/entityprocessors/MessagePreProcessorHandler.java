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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.entityprocessors;

import android.annotation.Nullable;
import android.service.contentcapture.ConversationRule;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;

import java.util.Optional;

/** Handles the application of message pre-processors. */
class MessagePreProcessorHandler {

    static class Result {
        private final MessageElement mText;
        private final Optional<Boolean> mOutgoingOverride;
        private final Optional<MessageElement> mContactNameOverride;

        Result(
                MessageElement text,
                Optional<Boolean> outgoingOverride,
                Optional<MessageElement> contactNameOverride) {
            this.mText = text;
            this.mOutgoingOverride = outgoingOverride;
            this.mContactNameOverride = contactNameOverride;
        }

        MessageElement getText() {
            return mText;
        }

        Optional<Boolean> getOutgoingOverride() {
            return mOutgoingOverride;
        }

        Optional<MessageElement> getContactNameOverride() {
            return mContactNameOverride;
        }
    }

    static Result apply(MessageElement text, @Nullable ConversationRule ruleSet) {
        if (text == null || ruleSet == null) {
            return new Result(text, Optional.empty(), Optional.empty());
        }

        // 1. Process Contact Name separately
        MessagePreProcessor.ContactSplitResult contactResult =
                MessagePreProcessor.processContactName(text, ruleSet);
        MessageElement currentText = contactResult.text;

        // 2. Process Sent Status separately
        MessagePreProcessor.StatusStripResult statusResult =
                MessagePreProcessor.processSentStatus(currentText, ruleSet);

        return new Result(
                statusResult.text,
                statusResult.outgoingOverride,
                contactResult.contactNameOverride);
    }

    private MessagePreProcessorHandler() {}
}
