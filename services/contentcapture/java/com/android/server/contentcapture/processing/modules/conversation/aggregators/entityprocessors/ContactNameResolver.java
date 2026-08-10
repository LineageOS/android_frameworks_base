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
import android.service.contentcapture.conversation.ScreenRule;
import android.service.contentcapture.conversation.ViewRule.ContentDescriptionRule;
import android.service.contentcapture.conversation.ViewRule.ViewType;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.VisualPropertySet;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Resolves the contact name associated with a message, potentially using content description or
 * falling back to other elements.
 */
class ContactNameResolver {

  /**
     * Resolves and returns the contact name associated with the message turn.
     *
     * @param sourceKey The view type identifier of the message text.
     * @param messageElements The map of extracted message elements in the turn.
     * @param sent Whether the message was sent by the user.
     * @param ruleSet The ruleset containing the conversation configuration.
     * @param message The text content of the message.
     * @param node The visual node corresponding to the contact name view.
     * @param preProcessedContactName Contact name resolved by the pre-processor, if any.
     * @return The resolved contact name MessageElement.
     */
    static MessageElement getContactNameElement(
            int sourceKey,
            Map<Integer, MessageElement> messageElements,
            boolean sent,
            @Nullable ConversationRule ruleSet,
            String message,
            @Nullable VisualNode node,
            MessageElement preProcessedContactName) {

        if (!preProcessedContactName.equals(MessageElement.UNKNOWN)) {
            return preProcessedContactName;
        }

        if (node != null && ruleSet != null) {
            Optional<MessageElement> fromContentDesc =
                    extractContactNameFromContentDescription(ruleSet, node, message);
            if (fromContentDesc.isPresent()) {
                return fromContentDesc.get();
            }
        }

        return getContactNameElementFallback(sourceKey, messageElements, sent, ruleSet);
    }

  /**
     * Extracts the contact name from the content description of the visual node.
     *
     * @param ruleSet The conversation rule containing configurations.
     * @param node The visual node containing the content description.
     * @param message The text content of the message.
     * @return An Optional containing the contact name MessageElement if resolved, else empty.
     */
    private static Optional<MessageElement> extractContactNameFromContentDescription(
            ConversationRule ruleSet, VisualNode node, String message) {
        Optional<ContentDescriptionRule> optionalContentDescRule =
                ruleSet.getScreenRule().getActivityMappingStrategies().stream()
                        .filter(
                                it ->
                                        it.getAppliedActivityType()
                                                == ScreenRule
                                                        .ACTIVITY_TYPE_CONVERSATION_VIEW)
                        .findFirst()
                        .flatMap(
                                activityRule ->
                                        activityRule.getViewRules().stream()
                                                .filter(
                                                        viewRule -> {
                                                            int type = viewRule.getViewType();
                                                            return type
                                                                    == ViewType
                                                                            .VIEW_TYPE_CONTACT_NAME;
                                                        })
                                                .findFirst())
                        .flatMap(
                                contactNameViewRule ->
                                        contactNameViewRule.getContentDescriptionRules()
                                                .stream()
                                                .filter(
                                                        rule -> {
                                                            String lang = rule.getLanguage();
                                                            return lang != null
                                                                    && lang.equals(
                                                                            Locale.getDefault()
                                                                                    .getLanguage());
                                                        })
                                                .findFirst());

        if (optionalContentDescRule.isPresent()) {
            VisualPropertySet visualPropertySet = node.getVisualPropertySet();
            if (visualPropertySet != null) {
                CharSequence contentDesc = visualPropertySet.getContentDescription();
                if (contentDesc != null) {
                    String extractTillEndWord =
                            optionalContentDescRule.get().getExtractionDelimiter();
                    String content = contentDesc.toString();
                    int messageStartIndex = content.lastIndexOf(message);
                    if (messageStartIndex > 0) {
                        String contactNamePlusExtra =
                                content.substring(0, messageStartIndex).trim();
                        int contactNameEndIndex =
                                contactNamePlusExtra.lastIndexOf(extractTillEndWord);
                        if (contactNameEndIndex > 0) {
                            return Optional.of(
                                    MessageElement.create(
                                            contactNamePlusExtra
                                                    .substring(0, contactNameEndIndex)
                                                    .trim()));
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Fallback method to get contact name if not resolved from pre-processor or content
     * description.
     *
     * @param sourceKey The view type identifier of the message text.
     * @param messageElements The map of extracted message elements.
     * @param sent Whether the message was sent by the user.
     * @param ruleSet The conversation rule containing configurations.
     * @return The fallback contact name MessageElement.
     */
    private static MessageElement getContactNameElementFallback(
            int sourceKey,
            Map<Integer, MessageElement> messageElements,
            boolean sent,
            @Nullable ConversationRule ruleSet) {
        if (sent && (ruleSet == null || !ruleSet.getTextRule().isContactNameSplittingEnabled())) {
            return MessageElement.create("User");
        }

        MessageElement contactName;

        if (sourceKey == ViewType.VIEW_TYPE_RECEIVER_QUOTED_TEXT) {
            contactName = messageElements.get(ViewType.VIEW_TYPE_QUOTED_CONTACT_NAME);
        } else {
            contactName = messageElements.get(ViewType.VIEW_TYPE_CONTACT_NAME);
        }

        if (contactName == null) {
            contactName = messageElements.get(ViewType.VIEW_TYPE_TITLE);
        }

        return contactName == null ? MessageElement.UNKNOWN : contactName;
    }

  /** Private constructor to prevent instantiation. */
    private ContactNameResolver() {}
}
