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

import com.android.server.contentcapture.processing.modules.conversation.aggregators.MessageAggregator;

/** A collection of {@link MessageAggregator}s used in conversation processing. */
public final class Aggregators {

    /**
     * A simple message aggregator that delegates the aggregation logic to the
     * SimpleMessageAggregator class.
     */
    public static final MessageAggregator SIMPLE =
            (sessionState, sourceKey, messageElements, ruleSet, node) -> {
                SimpleMessageAggregator aggregator =
                        new SimpleMessageAggregator(
                                sessionState, sourceKey, messageElements, ruleSet, node);
                return aggregator.aggregate();
            };

    private Aggregators() {}
}
