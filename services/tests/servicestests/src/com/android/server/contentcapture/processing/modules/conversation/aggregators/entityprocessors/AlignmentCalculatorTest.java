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
import android.service.contentcapture.conversation.TurnClusteringRule;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.VisualHierarchy;
import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.VisualPropertySet;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.entities.AlignedPair;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class AlignmentCalculatorTest {

    private ConversationSessionState createSessionState(VisualHierarchy hierarchy) {
        return ConversationSessionState.create(
                new ContentCaptureProcessingSessionMetadata(1, null),
                hierarchy,
                mock(Context.class));
    }

    @Test
    public void testGetAlignment_calculatesCorrectly() {
        VisualNode node = mock(VisualNode.class);
        VisualNode parent = mock(VisualNode.class);
        VisualPropertySet props = mock(VisualPropertySet.class);
        AutofillId nodeId = new AutofillId(1);
        AutofillId parentId = new AutofillId(2);

        when(node.getAutofillId()).thenReturn(nodeId);
        when(node.getParentAutofillId()).thenReturn(parentId);
        when(parent.getAutofillId()).thenReturn(parentId);
        when(parent.getVisualPropertySet()).thenReturn(props);
        when(props.getLeft()).thenReturn(50);
        when(props.getWidth()).thenReturn(200);

        VisualHierarchy hierarchy = mock(VisualHierarchy.class);
        when(hierarchy.getNode(nodeId)).thenReturn(node);
        when(hierarchy.getNode(parentId)).thenReturn(parent);

        ConversationSessionState sessionState = createSessionState(hierarchy);

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTurnClusteringRule(
                                new TurnClusteringRule.Builder().setAncestorDepth(1).build())
                        .build();
        MessageElement text = MessageElement.builder().setValue("hello").setNode(node).build();

        AlignedPair<Integer> alignment =
                AlignmentCalculator.getAlignment(text, sessionState, 1, rule);

        assertThat(alignment.getLeft().get()).isEqualTo(50);
        assertThat(alignment.getRight().get()).isEqualTo(250);
    }

    @Test
    public void testGetAlignment_noRuleSet_returnsDefaults() {
        AlignedPair<Integer> alignment = AlignmentCalculator.getAlignment(null, null, 1, null);
        assertThat(alignment.getLeft().get()).isEqualTo(Integer.MIN_VALUE);
        assertThat(alignment.getRight().get()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    public void testGetAlignment_parentNumberZero_returnsDefaults() {
        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTurnClusteringRule(
                                new TurnClusteringRule.Builder().setAncestorDepth(0).build())
                        .build();
        AlignedPair<Integer> alignment = AlignmentCalculator.getAlignment(null, null, 1, rule);
        assertThat(alignment.getLeft().get()).isEqualTo(Integer.MIN_VALUE);
        assertThat(alignment.getRight().get()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    public void testGetAlignment_sourceKeyNotSentOrReceived_returnsDefaults() {
        VisualNode node = mock(VisualNode.class);
        ConversationSessionState sessionState = createSessionState(null);
        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTurnClusteringRule(
                                new TurnClusteringRule.Builder().setAncestorDepth(1).build())
                        .build();
        MessageElement text = MessageElement.builder().setValue("hello").setNode(node).build();

        AlignedPair<Integer> alignment =
                AlignmentCalculator.getAlignment(text, sessionState, 3, rule);
        assertThat(alignment.getLeft().get()).isEqualTo(Integer.MIN_VALUE);
        assertThat(alignment.getRight().get()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    public void testGetAlignment_nullText_returnsDefaults() {
        ConversationSessionState sessionState = createSessionState(null);
        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTurnClusteringRule(
                                new TurnClusteringRule.Builder().setAncestorDepth(1).build())
                        .build();

        AlignedPair<Integer> alignment =
                AlignmentCalculator.getAlignment(null, sessionState, 1, rule);
        assertThat(alignment.getLeft().get()).isEqualTo(Integer.MIN_VALUE);
        assertThat(alignment.getRight().get()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    public void testGetAlignment_textWithNullNode_returnsDefaults() {
        ConversationSessionState sessionState = createSessionState(null);
        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTurnClusteringRule(
                                new TurnClusteringRule.Builder().setAncestorDepth(1).build())
                        .build();
        MessageElement text = MessageElement.builder().setValue("hello").build();

        AlignedPair<Integer> alignment =
                AlignmentCalculator.getAlignment(text, sessionState, 1, rule);
        assertThat(alignment.getLeft().get()).isEqualTo(Integer.MIN_VALUE);
        assertThat(alignment.getRight().get()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    public void testGetAlignment_nodeNotFoundInHierarchy_returnsDefaults() {
        VisualNode node = mock(VisualNode.class);
        AutofillId nodeId = new AutofillId(1);
        when(node.getAutofillId()).thenReturn(nodeId);

        VisualHierarchy hierarchy = mock(VisualHierarchy.class);
        when(hierarchy.getNode(nodeId)).thenReturn(null); // Node not found

        ConversationSessionState sessionState = createSessionState(hierarchy);

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTurnClusteringRule(
                                new TurnClusteringRule.Builder().setAncestorDepth(1).build())
                        .build();
        MessageElement text = MessageElement.builder().setValue("hello").setNode(node).build();

        AlignedPair<Integer> alignment =
                AlignmentCalculator.getAlignment(text, sessionState, 1, rule);
        assertThat(alignment.getLeft().get()).isEqualTo(Integer.MIN_VALUE);
        assertThat(alignment.getRight().get()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    public void testGetAlignment_visualPropertySetNull_returnsDefaults() {
        VisualNode node = mock(VisualNode.class);
        VisualNode parent = mock(VisualNode.class);
        AutofillId nodeId = new AutofillId(1);
        AutofillId parentId = new AutofillId(2);

        when(node.getAutofillId()).thenReturn(nodeId);
        when(node.getParentAutofillId()).thenReturn(parentId);
        when(parent.getAutofillId()).thenReturn(parentId);
        when(parent.getVisualPropertySet()).thenReturn(null); // Property set null

        VisualHierarchy hierarchy = mock(VisualHierarchy.class);
        when(hierarchy.getNode(nodeId)).thenReturn(node);
        when(hierarchy.getNode(parentId)).thenReturn(parent);

        ConversationSessionState sessionState = createSessionState(hierarchy);

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTurnClusteringRule(
                                new TurnClusteringRule.Builder().setAncestorDepth(1).build())
                        .build();
        MessageElement text = MessageElement.builder().setValue("hello").setNode(node).build();

        AlignedPair<Integer> alignment =
                AlignmentCalculator.getAlignment(text, sessionState, 1, rule);
        assertThat(alignment.getLeft().get()).isEqualTo(Integer.MIN_VALUE);
        assertThat(alignment.getRight().get()).isEqualTo(Integer.MAX_VALUE);
    }
}
