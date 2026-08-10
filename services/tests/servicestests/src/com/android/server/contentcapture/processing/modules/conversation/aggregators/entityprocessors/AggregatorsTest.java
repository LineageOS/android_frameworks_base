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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.entityprocessors;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.Mockito.mock;

import android.content.Context;
import android.service.contentcapture.ConversationRule;

import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.VisualHierarchy;
import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Collections;
import java.util.Optional;

@RunWith(JUnit4.class)
public final class AggregatorsTest {

    @Test
    public void testSimpleAggregatorNotNull() {
        assertThat(Aggregators.SIMPLE).isNotNull();
    }

    @Test
    public void testSimpleAggregate_emptyElements_returnsEmptyOptional() {
        Context context = mock(Context.class);
        VisualHierarchy hierarchy = mock(VisualHierarchy.class);
        ContentCaptureProcessingSessionMetadata metadata =
                new ContentCaptureProcessingSessionMetadata(1, null);
        ConversationSessionState sessionState = ConversationSessionState.create(metadata, hierarchy, context);
        ConversationRule ruleSet = new ConversationRule.Builder().build();
        VisualNode node = mock(VisualNode.class);

        Optional<MessageTurn> turn = Aggregators.SIMPLE.aggregate(sessionState, 1, Collections.emptyMap(), ruleSet, node);
        assertThat(turn).isEmpty();
    }
}
