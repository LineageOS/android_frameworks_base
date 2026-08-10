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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.messageutils;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.graphics.RectF;
import android.service.contentcapture.conversation.TurnClusteringRule.ContentCheckStrategy;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.VisualHierarchy;
import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;
import com.android.server.contentcapture.processing.modules.conversation.state.NodeAttributeStore;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Collections;
import java.util.List;

@RunWith(JUnit4.class)
public final class MessageTurnMergerTest {

    private ConversationSessionState mSessionState;
    private VisualHierarchy mHierarchy;
    private NodeAttributeStore mNodeAttributeStore;

    @Before
    public void setUp() {
        mHierarchy = mock(VisualHierarchy.class);
        mSessionState =
                ConversationSessionState.create(
                        new ContentCaptureProcessingSessionMetadata(1, null),
                        mHierarchy,
                        mock(Context.class));
        mNodeAttributeStore = mSessionState.getNodeAttributeStore();
    }

    private MessageTurn createMockMessageTurn(AutofillId id, String text) {
        VisualNode node = mock(VisualNode.class);
        if (id != null) {
            when(node.getAutofillId()).thenReturn(id);
        }
        MessageElement textElement =
                MessageElement.create(node, text != null ? text : "text", new RectF());
        return new MessageTurn.Builder()
                .setText(textElement)
                .setContactName(MessageElement.create("contact"))
                .setTimestamp(MessageElement.create("time"))
                .setStrategyType(
                        com.android.server.contentcapture.processing.modules.conversation.data
                                .StrategyType.DEFAULT)
                .build();
    }

    @Test
    public void testMergeMessageTurns_emptyCurrentTurns() {
        List<MessageTurn> existing = List.of(createMockMessageTurn(null, null));
        List<MessageTurn> result =
                MessageTurnMerger.mergeMessageTurns(
                        Collections.emptyList(),
                        existing,
                        false,
                        ContentCheckStrategy.MATCH_EXACT,
                        mSessionState);

        // Since existing turn is not present in the mocked hierarchy, it should get filtered out
        assertThat(result).isEmpty();
    }

    @Test
    public void testMergeMessageTurns_existingTurnPresentAndNotReplaced() {
        AutofillId id = new AutofillId(1);
        MessageTurn existingTurn = createMockMessageTurn(id, "text");
        when(mHierarchy.getNode(id)).thenReturn(existingTurn.text().node().get());

        List<MessageTurn> existing = List.of(existingTurn);
        List<MessageTurn> result =
                MessageTurnMerger.mergeMessageTurns(
                        existing,
                        existing,
                        false,
                        ContentCheckStrategy.MATCH_EXACT,
                        mSessionState);

        assertThat(result).containsExactly(existingTurn);
    }

    @Test
    public void testMergeMessageTurns_isTrulyNewTurn() {
        AutofillId id = new AutofillId(1);
        MessageTurn newTurn = createMockMessageTurn(id, "new text");

        mNodeAttributeStore.updateNodeViewLabelData(newTurn.text().node().get(), 3, true);

        List<MessageTurn> result =
                MessageTurnMerger.mergeMessageTurns(
                        List.of(newTurn),
                        Collections.emptyList(),
                        false,
                        ContentCheckStrategy.MATCH_EXACT,
                        mSessionState);

        assertThat(result).containsExactly(newTurn);
    }

    @Test
    public void testMergeMessageTurns_matchDefaultStrategy() {
        AutofillId id = new AutofillId(1);
        MessageTurn newTurn = createMockMessageTurn(id, "new text default");
        mNodeAttributeStore.updateNodeViewLabelData(newTurn.text().node().get(), 3, true);

        List<MessageTurn> result =
                MessageTurnMerger.mergeMessageTurns(
                        List.of(newTurn),
                        Collections.emptyList(),
                        false,
                        ContentCheckStrategy.MATCH_DEFAULT,
                        mSessionState);

        assertThat(result).containsExactly(newTurn);
    }

    @Test
    public void testMergeAndOrderMessageTurns() {
        AutofillId id = new AutofillId(1);
        MessageTurn newTurn = createMockMessageTurn(id, "text order");
        mNodeAttributeStore.updateNodeViewLabelData(newTurn.text().node().get(), 3, true);

        List<MessageTurn> result =
                MessageTurnMerger.mergeAndOrderMessageTurns(
                        List.of(newTurn),
                        Collections.emptyList(),
                        false,
                        true,
                        false,
                        ContentCheckStrategy.MATCH_TEXT_IGNORE_CONTAINER,
                        3,
                        mSessionState);

        assertThat(result).containsExactly(newTurn);
    }
}
