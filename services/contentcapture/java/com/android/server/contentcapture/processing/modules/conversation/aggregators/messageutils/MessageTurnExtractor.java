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

import static java.util.stream.Collectors.toCollection;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;

import java.util.ArrayList;
import java.util.List;

/**
 * Methods for extracting subsets of MessageTurn lists based on criteria.
 */
public final class MessageTurnExtractor {

    private static final double HALF_SCREEN_THRESHOLD = 0.3;

    private MessageTurnExtractor() {}

    /**
     * Extracts turns that appear in the bottom half of the screen.
     */
    static ArrayList<MessageTurn> extractBottomTurns(List<MessageTurn> turns) {
        return turns.stream()
                .filter(turn -> MessageTurnUtils.getNormalizedBottomCoordinate(turn)
                        >= HALF_SCREEN_THRESHOLD)
                .sorted((t1, t2) -> MessageTurnComparators.compareRunningTurns(t1, t2, false))
                .collect(toCollection(ArrayList::new));
    }

    /**
     * Extracts turns that appear in the top half of the screen.
     */
    static ArrayList<MessageTurn> extractTopTurns(List<MessageTurn> turns) {
        return turns.stream()
                .filter(turn -> MessageTurnUtils.getNormalizedBottomCoordinate(turn)
                        < HALF_SCREEN_THRESHOLD)
                .sorted((t1, t2) -> MessageTurnComparators.compareRunningTurns(t1, t2, true))
                .collect(toCollection(ArrayList::new));
    }
}
