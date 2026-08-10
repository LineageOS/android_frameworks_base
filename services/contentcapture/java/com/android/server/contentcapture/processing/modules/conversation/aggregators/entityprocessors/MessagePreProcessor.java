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

import android.annotation.NonNull;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;

import java.util.Objects;
import java.util.Optional;

/** Interface for preprocessing message elements before further conversation analysis. */
public interface MessagePreProcessor {

  /**
     * Analyzes and potentially transforms a MessageElement.
     *
     * @param text The input MessageElement.
     * @return A PreProcessResult containing the (potentially modified) MessageElement and any
     *     overrides for properties like message direction or contact name.
     */
    PreProcessResult preProcess(MessageElement text);

  /** Result container for contact name splitting operations. */
    final class ContactSplitResult {
        @NonNull public final MessageElement text;
        @NonNull public final Optional<MessageElement> contactNameOverride;

        public ContactSplitResult(
                @NonNull MessageElement text,
                @NonNull Optional<MessageElement> contactNameOverride) {
            this.text = Objects.requireNonNull(text);
            this.contactNameOverride =
                    contactNameOverride == null ? Optional.empty() : contactNameOverride;
        }
    }

  /** Result container for sent/received status processing operations. */
    final class StatusStripResult {
        @android.annotation.NonNull public final MessageElement text;
        @android.annotation.NonNull public final java.util.Optional<Boolean> outgoingOverride;

        public StatusStripResult(
                @android.annotation.NonNull MessageElement text,
                @android.annotation.NonNull java.util.Optional<Boolean> outgoingOverride) {
            this.text = java.util.Objects.requireNonNull(text);
            this.outgoingOverride =
                    outgoingOverride == null ? java.util.Optional.empty() : outgoingOverride;
        }
    }

    // =========================================================================
    // SEPARATE METHOD 1: Contact Name Processing & Splitting
    // =========================================================================
  /**
     * Processes text to split Contact Name from Message Text Body using
     * ruleSet.getContactNameDelimiter().
     */
    @android.annotation.NonNull
    static ContactSplitResult processContactName(
            @android.annotation.Nullable MessageElement text,
            @android.annotation.Nullable android.service.contentcapture.ConversationRule ruleSet) {
        if (text == null || text.value() == null || ruleSet == null) {
            return new ContactSplitResult(text, java.util.Optional.empty());
        }

        String content = text.value().trim();
        String delimiter = ruleSet.getTextRule().getContactNameDelimiter();

        if (delimiter != null && !delimiter.isEmpty()) {
            int delimiterIndex = content.indexOf(delimiter);
            if (delimiterIndex > 0) {
                String contactName = content.substring(0, delimiterIndex).trim();
                String messageBody = content.substring(delimiterIndex + delimiter.length()).trim();

                if (!contactName.isEmpty() && !messageBody.isEmpty()) {
                    return new ContactSplitResult(
                            text.updateValue(messageBody),
                            java.util.Optional.of(MessageElement.create(contactName)));
                }
            }
        }
        return new ContactSplitResult(text, java.util.Optional.empty());
    }

    // =========================================================================
    // SEPARATE METHOD 2: Sent/Received Status Processing & Trimming
    // =========================================================================
  /**
     * Processes text to strip status suffixes ("Sent", "Sending", "Received") & determine outgoing
     * direction.
     */
    @android.annotation.NonNull
    static StatusStripResult processSentStatus(
            @android.annotation.Nullable MessageElement text,
            @android.annotation.Nullable android.service.contentcapture.ConversationRule ruleSet) {
        if (text == null || text.value() == null || ruleSet == null) {
            return new StatusStripResult(text, java.util.Optional.empty());
        }

        String content = text.value().trim();
        int sentIndex = Math.max(content.lastIndexOf("Sent"), content.lastIndexOf("Sending"));
        int receivedIndex = content.lastIndexOf("Received");
        int cutIndex = Math.max(sentIndex, receivedIndex);

        if (cutIndex > 0) {
            boolean isOutgoing = sentIndex > receivedIndex;
            String trimmedText = content.substring(0, cutIndex).trim();
            return new StatusStripResult(
                    text.updateValue(trimmedText), java.util.Optional.of(isOutgoing));
        }

        return new StatusStripResult(text, java.util.Optional.empty());
    }

  /**
     * Holds the result of a pre-processing operation, including the resulting text and optional
     * overrides for message attributes.
     */
    final class PreProcessResult {
        public final MessageElement text;
        public final Optional<Boolean> outgoingOverride;
        public final Optional<MessageElement> contactNameOverride;

    /**
         * Full constructor.
         *
         * @param text The processed MessageElement.
         * @param outgoingOverride Optional override for the message direction (true if outgoing).
         * @param contactNameOverride Optional override for the contact name.
         */
        public PreProcessResult(
                MessageElement text,
                Optional<Boolean> outgoingOverride,
                Optional<MessageElement> contactNameOverride) {
            this.text = Objects.requireNonNull(text);
            this.outgoingOverride = outgoingOverride == null ? Optional.empty() : outgoingOverride;
            this.contactNameOverride =
                    contactNameOverride == null ? Optional.empty() : contactNameOverride;
        }

    /**
         * Constructor with text and outgoingOverride.
         *
         * @param text The processed MessageElement.
         * @param outgoingOverride Optional override for the message direction.
         */
        public PreProcessResult(MessageElement text, Optional<Boolean> outgoingOverride) {
            this(text, outgoingOverride, Optional.empty());
        }

    /**
         * Constructor with only text, assuming no overrides.
         *
         * @param text The processed MessageElement.
         */
        public PreProcessResult(MessageElement text) {
            this(text, Optional.empty(), Optional.empty());
        }

        @Override
        public String toString() {
            return "PreProcessResult{"
                    + "outgoingOverride="
                    + outgoingOverride
                    + '}';
        }
    }
}
