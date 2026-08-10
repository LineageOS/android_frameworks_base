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

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.ArrayList;
import java.util.List;

@RunWith(JUnit4.class)
public final class MessageTurnExtractorTest {

    @Test
    public void testExtractBottomTurns() {
        MessageTurn t1 = createMockMessageTurn(0.1f); // top half (< 0.3)
        MessageTurn t2 = createMockMessageTurn(0.4f); // bottom half (>= 0.3)
        MessageTurn t3 = createMockMessageTurn(0.8f); // bottom half (>= 0.3)

        List<MessageTurn> input = List.of(t3, t1, t2);
        ArrayList<MessageTurn> result = MessageTurnExtractor.extractBottomTurns(input);

        // The extracted bottom turns should be sorted by running order (bottom coord ascending)
        assertThat(result).containsExactly(t2, t3).inOrder();
    }

    @Test
    public void testExtractTopTurns() {
        MessageTurn t1 = createMockMessageTurn(0.1f); // top half (< 0.3)
        MessageTurn t2 = createMockMessageTurn(0.2f); // top half (< 0.3)
        MessageTurn t3 = createMockMessageTurn(0.8f); // bottom half (>= 0.3)

        List<MessageTurn> input = List.of(t2, t3, t1);
        ArrayList<MessageTurn> result = MessageTurnExtractor.extractTopTurns(input);

        // The extracted top turns should be sorted by running order
        assertThat(result).containsExactly(t1, t2).inOrder();
    }

    private MessageTurn createMockMessageTurn(float bottom) {
        MessageElement textElement =
                MessageElement.create(
                        mock(VisualNode.class),
                        "text",
                        new android.graphics.RectF(0f, 0f, 0f, bottom));
        return new MessageTurn.Builder()
                .setText(textElement)
                .setStrategyType(
                        com.android.server.contentcapture.processing.modules.conversation.data
                                .StrategyType.DEFAULT)
                .build();
    }
}
