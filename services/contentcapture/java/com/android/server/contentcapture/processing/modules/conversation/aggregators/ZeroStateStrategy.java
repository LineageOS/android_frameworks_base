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

package com.android.server.contentcapture.processing.modules.conversation.aggregators;

import static java.util.stream.Collectors.toCollection;

import android.service.contentcapture.conversation.ViewRule.ViewType;
import android.util.Log;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.data.StrategyType;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Strategy for aggregating {@link MessageTurn} instances from a {@link VisualNode} and the current
 * state. This strategy is typically used for the "zero state" of a conversation, often before any
 * messages are sent or received.
 */
public class ZeroStateStrategy implements MessageTurnAggregationStrategy {
    private static final String TAG = "ZeroStateStrategy";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private final boolean mTitleOnly;

    /** Creates a strategy configured to create turns from Title and Contact only. */
    public static ZeroStateStrategy create(boolean titleOnly) {
        return new ZeroStateStrategy(titleOnly);
    }

    private ZeroStateStrategy(boolean titleOnly) {
        this.mTitleOnly = titleOnly;
    }

    @Override
    public List<MessageTurn> onView(ConversationSessionState sessionState) {
        List<VisualNode> conversationStatus =
                sessionState.getCollection(ViewType.VIEW_TYPE_CONVERSATION_STATUS);
        if (conversationStatus != null
                && !conversationStatus.isEmpty()
                && conversationStatus.get(0) != null) {
            String status = conversationStatus.get(0).getText();
            if (status != null && status.startsWith("tap here for group info")) {
                if (DEBUG) {
                    Log.d(TAG, "onView: Ignoring due to group info status.");
                }
                return new ArrayList<>();
            }
        }

        MessageElement title = getTitle(sessionState);
        if (title.equals(MessageElement.UNKNOWN)
                || title.value().equals("TITLE")
                || title.value().equals("TYPE_TITLE")) {
            if (DEBUG) {
                Log.d(TAG, "onView: Empty Title");
            }
            return new ArrayList<>();
        }

        List<MessageElement> contactNames = getContacts(sessionState);
        if (contactNames.isEmpty() && mTitleOnly) {
            if (DEBUG) {
                Log.d(TAG, "onView: No contacts found, using Title as Contact (titleOnly=true).");
            }
            List<MessageTurn> result = new ArrayList<>();
            result.add(
                    MessageTurn.create(
                            /* title= */ title,
                            /* subTitle= */ MessageElement.UNKNOWN,
                            /* text= */ MessageElement.UNKNOWN,
                            /* contactName= */ title,
                            /* timestamp= */ MessageElement.UNKNOWN,
                            /* isSent= */ false,
                            StrategyType.ZERO_STATE,
                            /* messageDeletionRequested= */ false,
                            /* leftAlignment= */ Integer.MIN_VALUE,
                            /* rightAlignment= */ Integer.MAX_VALUE));
            return result;
        }

        if (DEBUG) {
            Log.d(TAG, "onView: Found " + contactNames.size() + " contacts.");
        }

        return contactNames.stream()
                .map(
                        contact ->
                                MessageTurn.create(
                                        /* title= */ title,
                                        /* subTitle= */ MessageElement.UNKNOWN,
                                        /* text= */ MessageElement.UNKNOWN,
                                        /* contactName= */ contact,
                                        /* timestamp= */ MessageElement.UNKNOWN,
                                        /* isSent= */ false,
                                        StrategyType.ZERO_STATE,
                                        /* messageDeletionRequested= */ false,
                                        /* leftAlignment= */ Integer.MIN_VALUE,
                                        /* rightAlignment= */ Integer.MAX_VALUE,
                                        /* index= */ -1,
                                        /* date= */ MessageElement.UNKNOWN))
                .collect(toCollection(ArrayList::new));
    }

    private MessageElement getTitle(ConversationSessionState sessionState) {
        List<VisualNode> titleNodes = sessionState.getCollection(ViewType.VIEW_TYPE_TITLE);
        if (!titleNodes.isEmpty() && titleNodes.get(0) != null) {
            String titleStr = titleNodes.get(0).getText();
            if (titleStr != null && !titleStr.trim().isEmpty()) {
                return MessageElement.create(titleStr);
            }
        }
        return MessageElement.create("TITLE");
    }

    private List<MessageElement> getContacts(ConversationSessionState sessionState) {
        List<VisualNode> contactNodes = sessionState.getCollection(ViewType.VIEW_TYPE_CONTACT_NAME);
        if (contactNodes.isEmpty()) {
            return new ArrayList<>();
        }
        return contactNodes.stream()
                .map(
                        contact -> {
                            if (contact == null) {
                                return MessageElement.create("CONTACT");
                            }
                            String contactStr = contact.getText();
                            return MessageElement.create(
                                    Objects.requireNonNullElse(contactStr, "CONTACT"));
                        })
                .collect(toCollection(ArrayList::new));
    }
}
