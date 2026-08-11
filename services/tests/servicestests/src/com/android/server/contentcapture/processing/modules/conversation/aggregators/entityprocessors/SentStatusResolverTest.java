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

import static com.google.common.truth.Truth.assertThat;

import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.TextRule;
import android.service.contentcapture.conversation.ViewRule.ViewType;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.HashMap;
import java.util.Map;

@RunWith(JUnit4.class)
public final class SentStatusResolverTest {

    @Test
    public void testIsSentMessage_messageText_senderRepMatch_returnsTrue() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_CONTACT_NAME, MessageElement.create("Me"));

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(new TextRule.Builder().setSelfRepresentation("Me").build())
                        .build();

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT,
                                elements,
                                rule,
                                MessageElement.UNKNOWN))
                .isTrue();
    }

    @Test
    public void testIsSentMessage_messageText_senderRepMismatch_returnsFalse() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_CONTACT_NAME, MessageElement.create("Alice"));

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(new TextRule.Builder().setSelfRepresentation("Me").build())
                        .build();

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT,
                                elements,
                                rule,
                                MessageElement.UNKNOWN))
                .isFalse();
    }

    @Test
    public void testIsSentMessage_messageText_noSenderRep_contactNameNull_returnsTrue() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_CONTACT_NAME, null);
        MessageElement title = MessageElement.create("Alice");

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT, elements, null, title))
                .isTrue();
    }

    @Test
    public void testIsSentMessage_messageText_noSenderRep_titleUnknown_returnsTrue() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_CONTACT_NAME, MessageElement.create("Alice"));

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT,
                                elements,
                                null,
                                MessageElement.UNKNOWN))
                .isTrue();
    }

    @Test
    public void testIsSentMessage_messageText_noSenderRep_titleMismatch_returnsTrue() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_CONTACT_NAME, MessageElement.create("John"));
        MessageElement title = MessageElement.create("Alice");

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT, elements, null, title))
                .isTrue();
    }

    @Test
    public void testIsSentMessage_messageText_noSenderRep_titleMatch_returnsFalse() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_CONTACT_NAME, MessageElement.create("Alice"));
        MessageElement title = MessageElement.create("Alice");

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT, elements, null, title))
                .isFalse();
    }

    @Test
    public void testIsSentMessage_receiverQuotedText_emptyQuotedContactStr_returnsTrue() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_QUOTED_CONTACT_NAME, MessageElement.create("Alice"));

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(new TextRule.Builder().setQuotedSelfContactName(null).build())
                        .build();

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_RECEIVER_QUOTED_TEXT,
                                elements,
                                rule,
                                MessageElement.UNKNOWN))
                .isTrue();
    }

    @Test
    public void testIsSentMessage_receiverQuotedText_qContactNull_returnsFalse() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_QUOTED_CONTACT_NAME, null);

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setQuotedSelfContactName("Alice")
                                        .build())
                        .build();

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_RECEIVER_QUOTED_TEXT,
                                elements,
                                rule,
                                MessageElement.UNKNOWN))
                .isFalse();
    }

    @Test
    public void testIsSentMessage_receiverQuotedText_qContactMatch_returnsTrue() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_QUOTED_CONTACT_NAME, MessageElement.create("Alice"));

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setQuotedSelfContactName("Alice")
                                        .build())
                        .build();

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_RECEIVER_QUOTED_TEXT,
                                elements,
                                rule,
                                MessageElement.UNKNOWN))
                .isTrue();
    }

    @Test
    public void testIsSentMessage_receiverQuotedText_qContactMismatch_returnsFalse() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_QUOTED_CONTACT_NAME, MessageElement.create("John"));

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setQuotedSelfContactName("Alice")
                                        .build())
                        .build();

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_RECEIVER_QUOTED_TEXT,
                                elements,
                                rule,
                                MessageElement.UNKNOWN))
                .isFalse();
    }

    @Test
    public void testIsSentMessage_unsure_profileImagePresent_returnsFalse() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_PROFILE_IMAGE, MessageElement.create("img"));

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_UNSURE_SENT_RECEIVED_TEXT,
                                elements,
                                null,
                                MessageElement.UNKNOWN))
                .isFalse();
    }

    @Test
    public void testIsSentMessage_unsure_profileImageNull_statusPresent_returnsTrue() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_STATUS_TEXT, MessageElement.create("read"));

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_UNSURE_SENT_RECEIVED_TEXT,
                                elements,
                                null,
                                MessageElement.UNKNOWN))
                .isTrue();
    }

    @Test
    public void testIsSentMessage_unsure_profileImageNull_statusNull_returnsTrue() {
        Map<Integer, MessageElement> elements = new HashMap<>();

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_UNSURE_SENT_RECEIVED_TEXT,
                                elements,
                                null,
                                MessageElement.UNKNOWN))
                .isTrue();
    }

    @Test
    public void testIsSentMessage_senderQuotedText_emptyQuotedContactStr_returnsFalse() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_QUOTED_CONTACT_NAME, MessageElement.create("Alice"));

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(new TextRule.Builder().setQuotedSelfContactName(null).build())
                        .build();

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_SENDER_QUOTED_TEXT,
                                elements,
                                rule,
                                MessageElement.UNKNOWN))
                .isFalse();
    }

    @Test
    public void testIsSentMessage_senderQuotedText_qContactMatch_returnsFalse() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_QUOTED_CONTACT_NAME, MessageElement.create("Alice"));

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setQuotedSelfContactName("Alice")
                                        .build())
                        .build();

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_SENDER_QUOTED_TEXT,
                                elements,
                                rule,
                                MessageElement.UNKNOWN))
                .isFalse();
    }

    @Test
    public void testIsSentMessage_senderQuotedText_qContactMismatch_returnsTrue() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_QUOTED_CONTACT_NAME, MessageElement.create("John"));

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setQuotedSelfContactName("Alice")
                                        .build())
                        .build();

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_SENDER_QUOTED_TEXT,
                                elements,
                                rule,
                                MessageElement.UNKNOWN))
                .isTrue();
    }

    @Test
    public void testIsSentMessage_senderQuotedText_qContactNull_returnsTrue() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_QUOTED_CONTACT_NAME, null);

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setQuotedSelfContactName("Alice")
                                        .build())
                        .build();

        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_SENDER_QUOTED_TEXT,
                                elements,
                                rule,
                                MessageElement.UNKNOWN))
                .isTrue();
    }

    @Test
    public void testIsSentMessage_explicitSent_returnsTrue() {
        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_SENT_MESSAGE_TEXT,
                                new HashMap<>(),
                                null,
                                MessageElement.UNKNOWN))
                .isTrue();
    }

    @Test
    public void testIsSentMessage_explicitSentUrl_returnsFalse() {
        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_SUBTITLE,
                                new HashMap<>(),
                                null,
                                MessageElement.UNKNOWN))
                .isFalse();
    }

    @Test
    public void testIsSentMessage_defaultCase_returnsFalse() {
        assertThat(
                        SentStatusResolver.isSentMessage(
                                ViewType.VIEW_TYPE_RECEIVED_MESSAGE_TEXT,
                                new HashMap<>(),
                                null,
                                MessageElement.UNKNOWN))
                .isFalse();
    }
}
