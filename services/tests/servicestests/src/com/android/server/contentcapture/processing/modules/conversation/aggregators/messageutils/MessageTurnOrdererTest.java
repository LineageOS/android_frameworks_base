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

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.data.StrategyType;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Collections;
import java.util.List;

@RunWith(JUnit4.class)
public final class MessageTurnOrdererTest {

    @Test
    public void testGetOrderedTurns_emptyCurrentTurns() {
        List<MessageTurn> existing = List.of(createMockMessageTurnWithCoords(0f, 0f));
        List<MessageTurn> result =
                MessageTurnOrderer.getOrderedTurns(
                        Collections.emptyList(), existing, false, false, 5);

        assertThat(result).isEqualTo(existing);
    }

    @Test
    public void testGetOrderedTurns_emptyExistingTurns() {
        MessageTurn t1 = createMockMessageTurnWithCoords(0.1f, 0.5f);
        MessageTurn t2 = createMockMessageTurnWithCoords(0.2f, 0.8f);

        List<MessageTurn> current = List.of(t2, t1);
        List<MessageTurn> result =
                MessageTurnOrderer.getOrderedTurns(
                        current, Collections.emptyList(), false, false, 5);

        assertThat(result).containsExactly(t1, t2).inOrder();
    }

    @Test
    public void testGetOrderedTurns_startsFromTop_fewMessages() {
        MessageTurn existingTurn = createMockMessageTurnWithCoords(0.1f, 0.2f);
        MessageTurn currentTurn = createMockMessageTurnWithCoords(0.3f, 0.5f);

        // fewMessagesThreshold = 5, existing.size() = 1 < 5
        // first current turn bottom (0.5) > last existing turn bottom (0.2)
        List<MessageTurn> result =
                MessageTurnOrderer.getOrderedTurns(
                        List.of(currentTurn), List.of(existingTurn), true, false, 5);

        assertThat(result).containsExactly(existingTurn, currentTurn).inOrder();
    }

    @Test
    public void testGetOrderedTurns_sortsByIndex() {
        MessageTurn t1 = createMockMessageTurnWithIndexAndCoords(5, 0.1f, 0.2f);
        MessageTurn t2 = createMockMessageTurnWithIndexAndCoords(10, 0.1f, 0.2f);

        List<MessageTurn> current = List.of(t1, t2);
        List<MessageTurn> result =
                MessageTurnOrderer.getOrderedTurns(
                        current, Collections.emptyList(), false, true, 5);

        // Should sort by index descending
        assertThat(result).containsExactly(t2, t1).inOrder();
    }

    private MessageTurn createMockMessageTurnWithCoords(float top, float bottom) {
        MessageElement textElement =
                MessageElement.create(
                        mock(VisualNode.class),
                        "text",
                        new android.graphics.RectF(0f, top, 0f, bottom));
        return new MessageTurn.Builder()
                .setText(textElement)
                .setStrategyType(StrategyType.DEFAULT)
                .build();
    }

    private MessageTurn createMockMessageTurnWithIndexAndCoords(
            int index, float top, float bottom) {
        MessageElement textElement =
                MessageElement.create(
                        mock(VisualNode.class),
                        "text",
                        new android.graphics.RectF(0f, top, 0f, bottom));
        return new MessageTurn.Builder()
                .setIndex(index)
                .setText(textElement)
                .setStrategyType(StrategyType.DEFAULT)
                .build();
    }
}
