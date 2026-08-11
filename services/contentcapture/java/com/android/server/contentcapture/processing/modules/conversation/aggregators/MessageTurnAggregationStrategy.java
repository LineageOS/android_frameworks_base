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

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import java.util.List;

/**
 * Abstraction for aggregation rules collapsing a graph of {@link VisualNode} instances into {@link
 * MessageTurn} instances containing the source node.
 */
public interface MessageTurnAggregationStrategy {

    /**
     * Processes the current view state to aggregate MessageTurns.
     *
     * @param sessionState Provides access to the current session state and node collections.
     * @return A list of MessageTurn instances aggregated from the current view.
     */
    List<MessageTurn> onView(ConversationSessionState sessionState);
}
