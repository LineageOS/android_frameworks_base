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

import android.content.ComponentName;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Collections;
import java.util.List;

@RunWith(JUnit4.class)
public final class MessageTurnDataTest {

    private CaptureState createCaptureState() {
        return new CaptureState.Builder()
                .setComponentName(new ComponentName("pkg", "cls"))
                .setVcSessionId("vc_session_id")
                .setTimestamp(java.time.Instant.now())
                .build();
    }

    @Test
    public void create_and_getters() {
        CaptureState state = createCaptureState();
        List<MessageTurn> turns = Collections.emptyList();
        MessageTurnData data =
                MessageTurnData.create(
                        MessageTurnData.STRATEGY_ZERO_STATE, state, turns, true, false);

        assertThat(data.strategyType()).isEqualTo(MessageTurnData.STRATEGY_ZERO_STATE);
        assertThat(data.state()).isEqualTo(state);
        assertThat(data.turns()).isEqualTo(turns);
        assertThat(data.hasNewMessage()).isTrue();
        assertThat(data.isScroll()).isFalse();
    }

    @Test
    public void testEqualsAndHashCode() {
        CaptureState state = createCaptureState();
        List<MessageTurn> turns = Collections.emptyList();

        MessageTurnData data1 =
                MessageTurnData.create(
                        MessageTurnData.STRATEGY_ZERO_STATE, state, turns, true, false);
        MessageTurnData data2 =
                MessageTurnData.create(
                        MessageTurnData.STRATEGY_ZERO_STATE, state, turns, true, false);
        MessageTurnData dataDiff =
                MessageTurnData.create(
                        MessageTurnData.MESSAGE_TURN_STRATEGY, state, turns, true, false);

        assertThat(data1.equals(data2)).isTrue();
        assertThat(data1.hashCode()).isEqualTo(data2.hashCode());
        assertThat(data1.equals(dataDiff)).isFalse();
        assertThat(data1.equals(null)).isFalse();
    }

    @Test
    public void testToString() {
        CaptureState state = createCaptureState();
        List<MessageTurn> turns = Collections.emptyList();
        MessageTurnData data =
                MessageTurnData.create(
                        MessageTurnData.STRATEGY_ZERO_STATE, state, turns, true, false);

        assertThat(data.toString()).contains("MessageTurnData");
    }
}
