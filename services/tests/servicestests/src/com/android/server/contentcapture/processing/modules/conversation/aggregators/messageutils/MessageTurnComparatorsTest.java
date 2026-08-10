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

import android.graphics.RectF;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.data.StrategyType;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class MessageTurnComparatorsTest {

    @Test
    public void testCompareTurns_bottomCoordinates() {
        MessageTurn t1 = createMockMessageTurnWithCoords(0.1f, 0.5f);
        MessageTurn t2 = createMockMessageTurnWithCoords(0.2f, 0.8f);

        // t1 bottom (0.5) < t2 bottom (0.8)
        assertThat(MessageTurnComparators.compareTurns(t1, t2)).isLessThan(0);
        assertThat(MessageTurnComparators.compareTurns(t2, t1)).isGreaterThan(0);
        assertThat(MessageTurnComparators.compareTurns(t1, t1)).isEqualTo(0);
    }

    @Test
    public void testCompareTurns_missingCoordinates() {
        MessageTurn t1 = createMockMessageTurnWithCoords(0.1f, 0.5f);
        MessageTurn t2 = createMockMessageTurnWithoutCoords();

        // present coordinates should be prioritized (come first, so less than)
        assertThat(MessageTurnComparators.compareTurns(t1, t2)).isLessThan(0);
        assertThat(MessageTurnComparators.compareTurns(t2, t1)).isGreaterThan(0);
    }

    @Test
    public void testCompareTurnsByIndexAscending() {
        MessageTurn t1 = createMockMessageTurnWithIndex(5);
        MessageTurn t2 = createMockMessageTurnWithIndex(10);

        assertThat(MessageTurnComparators.compareTurnsByIndexAscending(t1, t2)).isLessThan(0);
        assertThat(MessageTurnComparators.compareTurnsByIndexAscending(t2, t1)).isGreaterThan(0);
        assertThat(MessageTurnComparators.compareTurnsByIndexAscending(t1, t1)).isEqualTo(0);
    }

    @Test
    public void testCompareTurnsByIndexDescending() {
        MessageTurn t1 = createMockMessageTurnWithIndex(5);
        MessageTurn t2 = createMockMessageTurnWithIndex(10);

        assertThat(MessageTurnComparators.compareTurnsByIndexDescending(t1, t2)).isGreaterThan(0);
        assertThat(MessageTurnComparators.compareTurnsByIndexDescending(t2, t1)).isLessThan(0);
        assertThat(MessageTurnComparators.compareTurnsByIndexDescending(t1, t1)).isEqualTo(0);
    }

    @Test
    public void testCompareTurnsByTimestampAscending() {
        MessageTurn t1 = createMockMessageTurnWithTimestamp(1000L);
        MessageTurn t2 = createMockMessageTurnWithTimestamp(2000L);

        assertThat(MessageTurnComparators.compareTurnsByTimestampAscending(t1, t2)).isLessThan(0);
        assertThat(MessageTurnComparators.compareTurnsByTimestampAscending(t2, t1))
                .isGreaterThan(0);
        assertThat(MessageTurnComparators.compareTurnsByTimestampAscending(t1, t1)).isEqualTo(0);
    }

    @Test
    public void testCompareTurnsByTimestampDescending() {
        MessageTurn t1 = createMockMessageTurnWithTimestamp(1000L);
        MessageTurn t2 = createMockMessageTurnWithTimestamp(2000L);

        assertThat(MessageTurnComparators.compareTurnsByTimestamp(t1, t2)).isGreaterThan(0);
        assertThat(MessageTurnComparators.compareTurnsByTimestamp(t2, t1)).isLessThan(0);
        assertThat(MessageTurnComparators.compareTurnsByTimestamp(t1, t1)).isEqualTo(0);
    }

    @Test
    public void testCompareRunningTurns_reverseTimestampOrder() {
        MessageTurn t1 = createMockMessageTurnWithTimestamp(1000L);
        MessageTurn t2 = createMockMessageTurnWithTimestamp(2000L);

        // Under normal order (diff >= 3ms)
        assertThat(MessageTurnComparators.compareRunningTurns(t1, t2, false)).isLessThan(0);

        // Under reverse timestamp order
        assertThat(MessageTurnComparators.compareRunningTurns(t1, t2, true)).isGreaterThan(0);
    }

    @Test
    public void testCompareRunningTurns_closeTimestampsFallbackToPosition() {
        MessageTurn t1 = createMockMessageTurnWithTimestampAndCoords(1000L, 0.1f, 0.5f);
        // 2ms difference (close)
        MessageTurn t2 = createMockMessageTurnWithTimestampAndCoords(1002L, 0.2f, 0.8f);

        // Since 2ms < 3ms, it falls back to compareTurns (bottom coordinate comparison)
        assertThat(MessageTurnComparators.compareRunningTurns(t1, t2, false)).isLessThan(0);
    }

    private MessageTurn createMockMessageTurnWithCoords(float top, float bottom) {
        MessageElement textElement =
                MessageElement.create(
                        mock(VisualNode.class), "text", new RectF(0f, top, 0f, bottom));
        return new MessageTurn.Builder()
                .setText(textElement)
                .setStrategyType(StrategyType.DEFAULT)
                .build();
    }

    private MessageTurn createMockMessageTurnWithoutCoords() {
        return new MessageTurn.Builder().setStrategyType(StrategyType.DEFAULT).build();
    }

    private MessageTurn createMockMessageTurnWithIndex(int index) {
        return new MessageTurn.Builder()
                .setIndex(index)
                .setStrategyType(StrategyType.DEFAULT)
                .build();
    }

    private MessageTurn createMockMessageTurnWithTimestamp(long timestampMillis) {
        VisualNode node = mock(VisualNode.class);
        when(node.getLastUpdateTimestampMillis()).thenReturn(timestampMillis);
        MessageElement element = MessageElement.create(node, "text", new RectF());
        return new MessageTurn.Builder()
                .setText(element)
                .setStrategyType(StrategyType.DEFAULT)
                .build();
    }

    private MessageTurn createMockMessageTurnWithTimestampAndCoords(
            long timestampMillis, float top, float bottom) {
        VisualNode node = mock(VisualNode.class);
        when(node.getLastUpdateTimestampMillis()).thenReturn(timestampMillis);
        MessageElement element =
                MessageElement.create(node, "text", new RectF(0f, top, 0f, bottom));
        return new MessageTurn.Builder()
                .setText(element)
                .setStrategyType(StrategyType.DEFAULT)
                .build();
    }
}
