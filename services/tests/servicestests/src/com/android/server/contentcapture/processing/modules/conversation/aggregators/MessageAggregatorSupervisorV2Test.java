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

import android.service.contentcapture.conversation.TextRule.TitleModifier;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.data.StrategyType;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.List;

@RunWith(JUnit4.class)
public final class MessageAggregatorSupervisorV2Test {

    @Test
    public void applyTitleModifier_emptyModifier_returnsUnmodifiedTitle() {
        MessageTurn turn = new MessageTurn.Builder()
                .setStrategyType(StrategyType.ZERO_STATE)
                .setConversationTitle(MessageElement.create("My Title"))
                .build();
        TitleModifier modifier = new TitleModifier(List.of());

        MessageTurn result = MessageAggregatorSupervisorV2.applyTitleModifier(turn, modifier);
        assertThat(result.conversationTitle().value()).isEqualTo("My Title");
    }

    @Test
    public void applyTitleModifier_matchingSuffix_modifiesTitle() {
        MessageTurn turn = new MessageTurn.Builder()
                .setStrategyType(StrategyType.ZERO_STATE)
                .setConversationTitle(MessageElement.create("My Title - Active Now"))
                .build();
        TitleModifier modifier = new TitleModifier(List.of(" - Active Now"));

        MessageTurn result = MessageAggregatorSupervisorV2.applyTitleModifier(turn, modifier);
        assertThat(result.conversationTitle().value()).isEqualTo("My Title");
    }
}
