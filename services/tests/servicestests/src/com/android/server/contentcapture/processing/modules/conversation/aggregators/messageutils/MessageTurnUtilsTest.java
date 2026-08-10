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

import android.graphics.RectF;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.data.StrategyType;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class MessageTurnUtilsTest {

    @Test
    public void testMessageTurnEquivalent_nullValues() {
        assertThat(MessageTurnUtils.messageTurnEquivalent(null, null)).isFalse();
        MessageTurn turn = createMockMessageTurn("hello", "Bob", true);
        assertThat(MessageTurnUtils.messageTurnEquivalent(turn, null)).isFalse();
        assertThat(MessageTurnUtils.messageTurnEquivalent(null, turn)).isFalse();
    }

    @Test
    public void testMessageTurnEquivalent_equivalentTurns() {
        MessageTurn turn1 = createMockMessageTurn("hello", "Bob", true);
        MessageTurn turn2 = createMockMessageTurn("hello", "Bob", true);
        assertThat(MessageTurnUtils.messageTurnEquivalent(turn1, turn2)).isTrue();
    }

    @Test
    public void testMessageTurnEquivalent_differentValues() {
        MessageTurn turn1 = createMockMessageTurn("hello", "Bob", true);
        MessageTurn turn2 = createMockMessageTurn("hello world", "Bob", true);
        MessageTurn turn3 = createMockMessageTurn("hello", "Alice", true);
        MessageTurn turn4 = createMockMessageTurn("hello", "Bob", false);

        assertThat(MessageTurnUtils.messageTurnEquivalent(turn1, turn2)).isFalse();
        assertThat(MessageTurnUtils.messageTurnEquivalent(turn1, turn3)).isFalse();
        assertThat(MessageTurnUtils.messageTurnEquivalent(turn1, turn4)).isFalse();
    }

    @Test
    public void testTextNodeHasText() {
        MessageTurn emptyTurn =
                new MessageTurn.Builder().setStrategyType(StrategyType.DEFAULT).build();
        assertThat(MessageTurnUtils.textNodeHasText(emptyTurn)).isFalse();

        MessageTurn unknownTurn = createMockMessageTurn("UNKNOWN", "Bob", true);
        assertThat(MessageTurnUtils.textNodeHasText(unknownTurn)).isFalse();

        MessageTurn validTurn = createMockMessageTurn("hello", "Bob", true);
        assertThat(MessageTurnUtils.textNodeHasText(validTurn)).isTrue();
    }

    @Test
    public void testGetNormalizedBottomCoordinate() {
        MessageTurn turnWithNoCoords = createMockMessageTurn("hello", "Bob", true);
        assertThat(MessageTurnUtils.getNormalizedBottomCoordinate(turnWithNoCoords))
                .isEqualTo((double) 0.3f);

        MessageElement textElement =
                MessageElement.create(mock(VisualNode.class), "test", new RectF(0, 0, 0, 0.8f));
        MessageTurn turnWithCoords =
                new MessageTurn.Builder()
                        .setText(textElement)
                        .setStrategyType(StrategyType.DEFAULT)
                        .build();
        assertThat(MessageTurnUtils.getNormalizedBottomCoordinate(turnWithCoords))
                .isEqualTo((double) 0.8f);
    }

    @Test
    public void testGetNormalizedTopCoordinate() {
        MessageTurn turnWithNoCoords = createMockMessageTurn("hello", "Bob", true);
        assertThat(MessageTurnUtils.getNormalizedTopCoordinate(turnWithNoCoords))
                .isEqualTo((double) 0.3f);

        MessageElement textElement =
                MessageElement.create(mock(VisualNode.class), "test", new RectF(0, 0.1f, 0, 0));
        MessageTurn turnWithCoords =
                new MessageTurn.Builder()
                        .setText(textElement)
                        .setStrategyType(StrategyType.DEFAULT)
                        .build();
        assertThat(MessageTurnUtils.getNormalizedTopCoordinate(turnWithCoords))
                .isEqualTo((double) 0.1f);
    }

    private MessageTurn createMockMessageTurn(String text, String contactName, boolean isSent) {
        VisualNode mockNode = mock(VisualNode.class);
        MessageElement textElement =
                MessageElement.create(mockNode, text, new RectF(0, 0.3f, 0, 0.3f));
        MessageElement contactElement = MessageElement.create(contactName);
        return new MessageTurn.Builder()
                .setText(textElement)
                .setContactName(contactElement)
                .setIsSent(isSent)
                .setStrategyType(StrategyType.DEFAULT)
                .build();
    }
}
