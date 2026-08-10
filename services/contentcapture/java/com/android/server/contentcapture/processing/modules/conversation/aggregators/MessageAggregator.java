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

import android.service.contentcapture.ConversationRule;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import java.util.Map;
import java.util.Optional;

/**
 * Functional interface for aggregating MessageElements into a {@link MessageTurn} from the given
 * grouped message elements.
 */
@FunctionalInterface
public interface MessageAggregator {
    /**
     * Aggregates message elements into a single MessageTurn.
     *
     * @param sessionState Helper for accessing pipeline state.
     * @param sourceKey The primary ViewType.Type that triggered this aggregation.
     * @param messageElements A map of found MessageElements, keyed by their ViewType.
     * @param ruleSet The RuleSet applicable to the current package.
     * @param node The source VisualNode from which aggregation started.
     * @return An Optional containing the aggregated MessageTurn, or Optional.empty() if aggregation
     *     failed or is not applicable.
     */
    Optional<MessageTurn> aggregate(
            ConversationSessionState sessionState,
            int sourceKey,
            Map<Integer, MessageElement> messageElements,
            ConversationRule ruleSet,
            VisualNode node);
}
