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

package com.android.server.contentcapture.processing.modules.conversation.state;

import static com.google.common.truth.Truth.assertThat;

import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageState;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Collections;

@RunWith(JUnit4.class)
public final class UIStateTest {

    @Test
    public void testConstructor_defaultValues() {
        UIState uiState = new UIState();
        assertThat(uiState.getInputBoxAutofillId()).isNull();
        assertThat(uiState.getInputBoxText()).isNull();
        assertThat(uiState.getZeroState()).isEqualTo(MessageState.EMPTY);
        assertThat(uiState.getKeyBoardState()).isFalse();
    }

    @Test
    public void testGettersSetters() {
        UIState uiState = new UIState();
        AutofillId autofillId = new AutofillId(123);
        String text = "input text";
        MessageState zeroState = MessageState.create(Collections.emptyList(), "session-id");

        uiState.setInputBoxAutofillId(autofillId);
        uiState.setInputBoxText(text);
        uiState.setZeroState(zeroState);
        uiState.setKeyBoardState(true);

        assertThat(uiState.getInputBoxAutofillId()).isEqualTo(autofillId);
        assertThat(uiState.getInputBoxText()).isEqualTo(text);
        assertThat(uiState.getZeroState()).isEqualTo(zeroState);
        assertThat(uiState.getKeyBoardState()).isTrue();
    }

    @Test
    public void testTaskLocusIdAndMessageStates() {
        UIState uiState = new UIState();
        uiState.setTaskLocusId("locus-123");
        assertThat(uiState.getTaskLocusId()).isEqualTo("locus-123");

        uiState.setMessageState(null);
        assertThat(uiState.getMessageState()).isEqualTo(MessageState.EMPTY);

        uiState.setLatestMessageState(null);
        assertThat(uiState.getLatestMessageState()).isEqualTo(MessageState.EMPTY);

        uiState.setZeroState(null);
        assertThat(uiState.getZeroState()).isEqualTo(MessageState.EMPTY);
    }

    @Test
    public void testEqualsHashCodeToString() {
        UIState s1 = new UIState();
        UIState s2 = new UIState();
        s1.setTaskLocusId("locus");
        s2.setTaskLocusId("locus");

        assertThat(s1).isEqualTo(s2);
        assertThat(s1.hashCode()).isEqualTo(s2.hashCode());
        assertThat(s1.toString()).contains("UIState");
        assertThat(s1).isNotEqualTo(null);
        assertThat(s1).isNotEqualTo("other");
    }
}
