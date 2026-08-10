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

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.ScreenRule;
import android.service.contentcapture.conversation.ScreenRule.ActivityMappingStrategy;
import android.service.contentcapture.conversation.TextRule;
import android.service.contentcapture.conversation.ViewRule;
import android.service.contentcapture.conversation.ViewRule.ViewType;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.VisualPropertySet;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RunWith(JUnit4.class)
public final class ContactNameResolverTest {

    @Test
    public void testGetContactNameElement_preProcessedContactNameExists_returnsPreProcessed() {
        MessageElement preProcessed = MessageElement.create("Alice");
        MessageElement result =
                ContactNameResolver.getContactNameElement(
                        3, new HashMap<>(), true, null, "message", null, preProcessed);
        assertThat(result).isEqualTo(preProcessed);
    }

    @Test
    public void testGetContactNameElement_fromContentDesc_matchFound() {
        VisualNode node = mock(VisualNode.class);
        VisualPropertySet props = mock(VisualPropertySet.class);
        when(node.getVisualPropertySet()).thenReturn(props);
        when(props.getContentDescription()).thenReturn("Bob: is before hello");

        ViewRule.ContentDescriptionRule contentDescRule =
                new ViewRule.ContentDescriptionRule(
                        List.of(), Locale.getDefault().getLanguage(), "is before");

        ViewRule viewRule =
                new ViewRule.Builder()
                        .setViewType(ViewRule.ViewType.VIEW_TYPE_CONTACT_NAME)
                        .setContentDescriptionRules(List.of(contentDescRule))
                        .build();

        ActivityMappingStrategy activityRule =
                new ActivityMappingStrategy(
                        List.of("MainActivity"),
                        List.of(viewRule),
                        ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW);

        ConversationRule ruleSet =
                new ConversationRule.Builder()
                        .setScreenRule(new ScreenRule(List.of(activityRule)))
                        .build();

        MessageElement result =
                ContactNameResolver.getContactNameElement(
                        3, new HashMap<>(), false, ruleSet, "hello", node, MessageElement.UNKNOWN);

        assertThat(result.value()).isEqualTo("Bob:");
    }

    @Test
    public void testGetContactNameElement_fromContentDesc_noMatch_fallsBack() {
        VisualNode node = mock(VisualNode.class);
        VisualPropertySet props = mock(VisualPropertySet.class);
        when(node.getVisualPropertySet()).thenReturn(props);
        when(props.getContentDescription()).thenReturn("Bob: is before hello");

        ViewRule.ContentDescriptionRule contentDescRule =
                new ViewRule.ContentDescriptionRule(
                        List.of(), "non_existent_lang", "is before");

        ViewRule viewRule =
                new ViewRule.Builder()
                        .setViewType(ViewRule.ViewType.VIEW_TYPE_CONTACT_NAME)
                        .setContentDescriptionRules(List.of(contentDescRule))
                        .build();

        ActivityMappingStrategy activityRule =
                new ActivityMappingStrategy(
                        List.of("MainActivity"),
                        List.of(viewRule),
                        ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW);

        ConversationRule ruleSet =
                new ConversationRule.Builder()
                        .setScreenRule(new ScreenRule(List.of(activityRule)))
                        .build();

        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(4, MessageElement.create("FallbackContact"));

        MessageElement result =
                ContactNameResolver.getContactNameElement(
                        3, elements, false, ruleSet, "hello", node, MessageElement.UNKNOWN);

        assertThat(result.value()).isEqualTo("FallbackContact");
    }

    @Test
    public void testGetContactNameElement_fallsBack_sentMessage_noSenderNameRule_returnsUser() {
        ConversationRule ruleSet =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setContactNameDelimiter(null)
                                        .build())
                        .build();

        MessageElement result =
                ContactNameResolver.getContactNameElement(
                        3,
                        new HashMap<>(),
                        true, // is sent message
                        ruleSet,
                        "hello",
                        null,
                        MessageElement.UNKNOWN);

        assertThat(result.value()).isEqualTo("User");
    }

    @Test
    public void testGetContactNameElement_sentMessage_hasSenderName_returnsContact() {
        ConversationRule ruleSet =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setContactNameDelimiter(":")
                                        .build())
                        .build();

        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(4, MessageElement.create("ContactName"));

        MessageElement result =
                ContactNameResolver.getContactNameElement(
                        3,
                        elements,
                        true, // is sent message
                        ruleSet,
                        "hello",
                        null,
                        MessageElement.UNKNOWN);

        assertThat(result.value()).isEqualTo("ContactName");
    }

    @Test
    public void testGetContactNameElement_fallsBack_receiverQuotedText_returnsQuotedContactName() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(
                ViewType.VIEW_TYPE_QUOTED_CONTACT_NAME, MessageElement.create("QuotedContact"));
        elements.put(ViewType.VIEW_TYPE_CONTACT_NAME, MessageElement.create("ContactName"));

        MessageElement result =
                ContactNameResolver.getContactNameElement(
                        ViewType.VIEW_TYPE_RECEIVER_QUOTED_TEXT,
                        elements,
                        false,
                        null,
                        "hello",
                        null,
                        MessageElement.UNKNOWN);

        assertThat(result.value()).isEqualTo("QuotedContact");
    }

    @Test
    public void testGetContactNameElement_fallsBack_receivedMessage_returnsContactName() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(4, MessageElement.create("ContactName"));

        MessageElement result =
                ContactNameResolver.getContactNameElement(
                        3,
                        elements,
                        false, // received message
                        null,
                        "hello",
                        null,
                        MessageElement.UNKNOWN);

        assertThat(result.value()).isEqualTo("ContactName");
    }

    @Test
    public void testGetContactNameElement_fallsBack_allNull_returnsUnknown() {
        MessageElement result =
                ContactNameResolver.getContactNameElement(
                        3, new HashMap<>(), false, null, "hello", null, MessageElement.UNKNOWN);

        assertThat(result).isEqualTo(MessageElement.UNKNOWN);
    }
}
