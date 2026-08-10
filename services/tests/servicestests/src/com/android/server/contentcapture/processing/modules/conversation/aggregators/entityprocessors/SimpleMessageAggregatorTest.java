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

import android.content.Context;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.TextRule;
import android.service.contentcapture.conversation.TurnClusteringRule;
import android.service.contentcapture.conversation.ViewRule.ViewType;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.VisualHierarchy;
import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.VisualPropertySet;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.data.StrategyType;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RunWith(JUnit4.class)
public final class SimpleMessageAggregatorTest {

    private ConversationSessionState mSessionState;

    @Before
    public void setUp() {
        mSessionState =
                ConversationSessionState.create(
                        new ContentCaptureProcessingSessionMetadata(1, null),
                        null,
                        mock(Context.class));
    }

    @Test
    public void testAggregate_textAbsent_returnsEmpty() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_TITLE, MessageElement.create("Title"));

        SimpleMessageAggregator aggregator =
                new SimpleMessageAggregator(
                        mSessionState,
                        ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT,
                        elements,
                        null,
                        null);

        assertThat(aggregator.aggregate().isPresent()).isFalse();
    }

    @Test
    public void testAggregate_textPresent_returnsPopulatedMessageTurn() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(
                ViewType.VIEW_TYPE_RECEIVED_MESSAGE_TEXT,
                MessageElement.builder().setValue("hello world").setIndex(5).build());
        elements.put(ViewType.VIEW_TYPE_TITLE, MessageElement.create("Chat Room"));
        elements.put(ViewType.VIEW_TYPE_SUBTITLE, MessageElement.create("Sub"));
        elements.put(ViewType.VIEW_TYPE_CONTACT_NAME, MessageElement.create("Bob"));
        elements.put(ViewType.VIEW_TYPE_TIME, MessageElement.create("12:00 PM"));
        elements.put(ViewType.VIEW_TYPE_DATE, MessageElement.create("May 21"));

        SimpleMessageAggregator aggregator =
                new SimpleMessageAggregator(
                        mSessionState,
                        ViewType.VIEW_TYPE_RECEIVED_MESSAGE_TEXT,
                        elements,
                        null, // No ruleSet
                        null);

        Optional<MessageTurn> resultOpt = aggregator.aggregate();
        assertThat(resultOpt.isPresent()).isTrue();

        MessageTurn result = resultOpt.get();
        assertThat(result.text().value()).isEqualTo("hello world");
        assertThat(result.index()).isEqualTo(5);
        assertThat(result.conversationTitle().value()).isEqualTo("Chat Room");
        assertThat(result.subTitle().value()).isEqualTo("Sub");
        assertThat(result.contactName().value()).isEqualTo("Bob");
        assertThat(result.timestamp().value()).isEqualTo("12:00 PM");
        // parseDate returns UNKNOWN because ruleSet is null
        assertThat(result.date().value()).isEqualTo("UNKNOWN");
        assertThat(result.strategyType()).isEqualTo(StrategyType.DEFAULT);
        assertThat(result.messageDeletionRequested()).isFalse();
        assertThat(result.leftAlignment()).isEqualTo(Integer.MIN_VALUE);
        assertThat(result.rightAlignment()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    public void testAggregate_runsPreProcessing() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        // With split delimiter: text "Alice, hello world" -> text "hello world", contactName
        // "Alice"
        elements.put(
                ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT,
                MessageElement.create("Alice, hello world"));
        elements.put(ViewType.VIEW_TYPE_TITLE, MessageElement.create("Chat Room"));

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setContactNameDelimiter(",")
                                        .build())
                        .build();

        SimpleMessageAggregator aggregator =
                new SimpleMessageAggregator(
                        mSessionState,
                        ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT,
                        elements,
                        rule,
                        null);

        Optional<MessageTurn> resultOpt = aggregator.aggregate();
        assertThat(resultOpt.isPresent()).isTrue();

        MessageTurn result = resultOpt.get();
        assertThat(result.text().value()).isEqualTo("hello world");
        assertThat(result.contactName().value()).isEqualTo("Alice");
    }

    @Test
    public void testAggregate_setsCorrectSentStatus() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_SENT_MESSAGE_TEXT, MessageElement.create("hello"));

        SimpleMessageAggregator aggregator =
                new SimpleMessageAggregator(
                        mSessionState,
                        ViewType.VIEW_TYPE_SENT_MESSAGE_TEXT,
                        elements,
                        null,
                        null);

        Optional<MessageTurn> resultOpt = aggregator.aggregate();
        assertThat(resultOpt.isPresent()).isTrue();
        assertThat(resultOpt.get().isSent()).isTrue();
    }

    @Test
    public void testAggregate_checksDeletionRequest() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT, MessageElement.create("hello"));
        elements.put(
                ViewType.VIEW_TYPE_DELETION_REQUESTED,
                MessageElement.create("This message was deleted"));

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setDeletionPrefixes(List.of("This message was deleted"))
                                        .build())
                        .build();

        SimpleMessageAggregator aggregator =
                new SimpleMessageAggregator(
                        mSessionState,
                        ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT,
                        elements,
                        rule,
                        null);

        Optional<MessageTurn> resultOpt = aggregator.aggregate();
        assertThat(resultOpt.isPresent()).isTrue();
        assertThat(resultOpt.get().messageDeletionRequested()).isTrue();
    }

    @Test
    public void testAggregate_setsCorrectAlignment() {
        VisualNode node = mock(VisualNode.class);
        VisualNode parent = mock(VisualNode.class);
        VisualPropertySet props = mock(VisualPropertySet.class);
        AutofillId nodeId = new AutofillId(1);
        AutofillId parentId = new AutofillId(2);

        when(node.getAutofillId()).thenReturn(nodeId);
        when(node.getParentAutofillId()).thenReturn(parentId);
        when(parent.getAutofillId()).thenReturn(parentId);
        when(parent.getVisualPropertySet()).thenReturn(props);
        when(props.getLeft()).thenReturn(100);
        when(props.getWidth()).thenReturn(300);

        VisualHierarchy hierarchy = mock(VisualHierarchy.class);
        when(hierarchy.getNode(nodeId)).thenReturn(node);
        when(hierarchy.getNode(parentId)).thenReturn(parent);
        mSessionState.updateVisualHierarchy(hierarchy);

        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(1, MessageElement.builder().setValue("hello").setNode(node).build());

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTurnClusteringRule(
                                new TurnClusteringRule.Builder().setAncestorDepth(1).build())
                        .build();

        SimpleMessageAggregator aggregator =
                new SimpleMessageAggregator(mSessionState, 1, elements, rule, node);

        Optional<MessageTurn> resultOpt = aggregator.aggregate();
        assertThat(resultOpt.isPresent()).isTrue();

        MessageTurn result = resultOpt.get();
        assertThat(result.leftAlignment()).isEqualTo(100);
        assertThat(result.rightAlignment()).isEqualTo(400);
    }
}
