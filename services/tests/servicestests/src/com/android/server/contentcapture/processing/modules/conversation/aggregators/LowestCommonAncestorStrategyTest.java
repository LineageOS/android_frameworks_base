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

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.graphics.RectF;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.TurnClusteringRule;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.VisualHierarchy;
import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.data.StrategyType;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@RunWith(JUnit4.class)
public final class LowestCommonAncestorStrategyTest {

    private ConversationSessionState mSessionState;
    private VisualHierarchy mVisualHierarchy;
    private List<VisualNode> mAllNodes;
    private MessageAggregator mAggregator;
    private ConversationRule mRuleSet;
    private TurnClusteringRule mTurnClusteringRule;
    private LowestCommonAncestorStrategy mStrategy;

    @Before
    public void setUp() {
        mVisualHierarchy = mock(VisualHierarchy.class);
        mAllNodes = new ArrayList<>();
        when(mVisualHierarchy.getAllNodes()).thenAnswer(invocation -> mAllNodes);

        Context context = mock(Context.class);
        ContentCaptureProcessingSessionMetadata metadata =
                new ContentCaptureProcessingSessionMetadata(1, null);
        mSessionState = ConversationSessionState.create(metadata, mVisualHierarchy, context);

        mAggregator = mock(MessageAggregator.class);
        mTurnClusteringRule = new TurnClusteringRule.Builder().setSortingByLayoutIndexEnabled(false).build();
        mRuleSet = new ConversationRule.Builder().setTurnClusteringRule(mTurnClusteringRule).build();

        mStrategy = LowestCommonAncestorStrategy.create(1, Set.of(2), mAggregator, mRuleSet);
    }

    private VisualNode mockNodeWithAutofillId(int id, String text) {
        VisualNode node = mock(VisualNode.class);
        when(node.getAutofillId()).thenReturn(new AutofillId(id));
        when(node.getText()).thenReturn(text);
        mAllNodes.add(node);
        return node;
    }

    @Test
    public void onView_noSourceNodes_returnsEmpty() {
        List<MessageTurn> result = mStrategy.onView(mSessionState);

        assertThat(result).isEmpty();
    }

    @Test
    public void onView_withSourceNodes_aggregatesCorrectly() {
        VisualNode sourceNode = mockNodeWithAutofillId(1, "source");
        mSessionState.getNodeAttributeStore().updateNodeViewLabelData(sourceNode, 1, true);
        mSessionState.getNodeAttributeStore().updateNodeBoundingBox(sourceNode, new RectF(0, 0, 100, 100));

        VisualNode matchNode = mockNodeWithAutofillId(2, "match");
        mSessionState.getNodeAttributeStore().updateNodeViewLabelData(matchNode, 2, true);
        mSessionState.getNodeAttributeStore().updateNodeBoundingBox(matchNode, new RectF(0, 0, 100, 100));

        MessageTurn turn = new MessageTurn.Builder().setStrategyType(StrategyType.DEFAULT).build();
        when(mAggregator.aggregate(any(), anyInt(), any(), any(), any())).thenReturn(Optional.of(turn));

        List<MessageTurn> result = mStrategy.onView(mSessionState);

        assertThat(result).hasSize(1);
        assertThat(result.get(0)).isEqualTo(turn);
    }
}
