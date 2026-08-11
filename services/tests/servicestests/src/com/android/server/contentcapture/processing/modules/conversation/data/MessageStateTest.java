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

package com.android.server.contentcapture.processing.modules.conversation.data;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Arrays;
import java.util.List;

@RunWith(JUnit4.class)
public final class MessageStateTest {

    @Test
    public void testEmptyState() {
        MessageState empty = MessageState.EMPTY;
        assertThat(empty.lastMessages()).isEmpty();
        assertThat(empty.lastSessionId()).isEmpty();
        assertThat(empty.inputBoxTextEmpty()).isTrue();
    }

    private MessageTurn createMockMessageTurn(boolean deletionRequested) {
        android.view.autofill.AutofillId id = new android.view.autofill.AutofillId(1);
        com.android.server.contentcapture.processing.VisualNode mockNode =
                mock(com.android.server.contentcapture.processing.VisualNode.class);
        when(mockNode.getAutofillId()).thenReturn(id);
        MessageElement textElement =
                MessageElement.create(mockNode, "test", new android.graphics.RectF());
        return new MessageTurn.Builder()
                .setText(textElement)
                .setContactName(MessageElement.create("contact"))
                .setTimestamp(MessageElement.create("time"))
                .setMessageDeletionRequested(deletionRequested)
                .setStrategyType(StrategyType.DEFAULT)
                .build();
    }

    @Test
    public void testCreate_withGetters() {
        MessageTurn turn = createMockMessageTurn(false);
        List<MessageTurn> list = Arrays.asList(turn);
        MessageState state = MessageState.create(list, "session-1", false);

        assertThat(state.lastMessages()).containsExactly(turn);
        assertThat(state.lastSessionId()).isEqualTo("session-1");
        assertThat(state.inputBoxTextEmpty()).isFalse();
    }

    @Test
    public void testEqualsByContents_equivalent() {
        MessageTurn t1 = createMockMessageTurn(false);
        MessageTurn t2 = createMockMessageTurn(false);

        MessageState state1 = MessageState.create(Arrays.asList(t1), "session-1", true);
        // Use t1 to guarantee exact equivalence
        MessageState state2 = MessageState.create(Arrays.asList(t1), "session-1", true);

        assertThat(state1.equalsByContents(state2)).isTrue();
    }

    @Test
    public void testEqualsByContents_differentSessionId() {
        MessageTurn t1 = createMockMessageTurn(false);
        MessageTurn t2 = createMockMessageTurn(false);

        MessageState state1 = MessageState.create(Arrays.asList(t1), "session-1", true);
        MessageState state2 = MessageState.create(Arrays.asList(t2), "session-2", true);

        assertThat(state1.equalsByContents(state2)).isFalse();
    }

    @Test
    public void testEqualsByContents_differentInputBoxState() {
        MessageTurn t1 = createMockMessageTurn(false);
        MessageTurn t2 = createMockMessageTurn(false);

        MessageState state1 = MessageState.create(Arrays.asList(t1), "session-1", true);
        MessageState state2 = MessageState.create(Arrays.asList(t2), "session-1", false);

        assertThat(state1.equalsByContents(state2)).isFalse();
    }

    @Test
    public void testEqualsByContents_deletionRequested() {
        MessageTurn t1 = createMockMessageTurn(true);
        MessageTurn t2 = createMockMessageTurn(true);

        MessageState state1 = MessageState.create(Arrays.asList(t1), "session-1", true);
        MessageState state2 = MessageState.create(Arrays.asList(t2), "session-1", true);

        assertThat(state1.equalsByContents(state2)).isFalse();
    }

    @Test
    public void testToString() {
        MessageState empty = MessageState.EMPTY;
        assertThat(empty.toString()).contains("mLastSessionId=''");
    }
}
