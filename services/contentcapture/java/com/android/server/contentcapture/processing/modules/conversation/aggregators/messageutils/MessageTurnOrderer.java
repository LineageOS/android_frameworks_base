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

import android.util.Log;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Handles the final ordering of MessageTurn lists.
 */
public final class MessageTurnOrderer {
    private static final String TAG = "MessageTurnOrderer";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private static final double HALF_SCREEN_THRESHOLD = 0.3;
    private static final double PARTITION_MESSAGE_THRESHOLD = 0.2;

    private MessageTurnOrderer() {}

    /**
     * Orders the current and existing turns based on screen position, timestamps, and indices.
     */
    static List<MessageTurn> getOrderedTurns(
            List<MessageTurn> currentTurns,
            List<MessageTurn> existingTurns,
            boolean startsFromTop,
            boolean sortsByIndex,
            int fewMessagesThreshold) {

        List<MessageTurn> mutableCurrentTurns = new ArrayList<>(currentTurns);

        if (sortsByIndex) {
            if (DEBUG) {
                for (MessageTurn turn : mutableCurrentTurns) {
                    Log.d(TAG, "before index: " + turn.index());
                }
            }
            mutableCurrentTurns.sort(MessageTurnComparators::compareTurnsByIndexDescending);
            if (DEBUG) {
                for (MessageTurn turn : mutableCurrentTurns) {
                    Log.d(TAG, "after index: " + turn.index());
                }
            }
        } else {
            mutableCurrentTurns.sort(MessageTurnComparators::compareTurns);
        }

        if (existingTurns.isEmpty()) {
            return Collections.unmodifiableList(mutableCurrentTurns);
        }
        if (mutableCurrentTurns.isEmpty()) {
            return existingTurns;
        }

        MessageTurn firstCurrentTurn = mutableCurrentTurns.get(0);
        MessageTurn lastExistingTurn = existingTurns.get(existingTurns.size() - 1);

        List<MessageTurn> finalList = new ArrayList<>();
        if (startsFromTop && existingTurns.size() < fewMessagesThreshold) {
            if (MessageTurnUtils.getNormalizedBottomCoordinate(firstCurrentTurn)
                    > MessageTurnUtils.getNormalizedBottomCoordinate(lastExistingTurn)) {
                finalList.addAll(existingTurns);
                finalList.addAll(mutableCurrentTurns);
                return Collections.unmodifiableList(finalList);
            }
        }

        List<Integer> partitionPos = new ArrayList<>(Arrays.asList(0));
        for (int i = 1; i < mutableCurrentTurns.size(); i++) {
            if (MessageTurnUtils.getNormalizedTopCoordinate(mutableCurrentTurns.get(i))
                    - MessageTurnUtils.getNormalizedBottomCoordinate(mutableCurrentTurns.get(i - 1))
                    > PARTITION_MESSAGE_THRESHOLD) {
                partitionPos.add(i);
            }
        }
        partitionPos.add(mutableCurrentTurns.size());
        if (DEBUG) {
            Log.d(TAG, "getOrderedTurns partitionPos: " + partitionPos);
        }

        List<MessageTurn> topList = new ArrayList<>();
        List<MessageTurn> bottomList = new ArrayList<>();
        for (int i = 1; i < partitionPos.size(); i++) {
            List<MessageTurn> currentTurnsPartition =
                    new ArrayList<>(mutableCurrentTurns.subList(
                            partitionPos.get(i - 1), partitionPos.get(i)));
            if (MessageTurnUtils.getNormalizedBottomCoordinate(currentTurnsPartition.get(0))
                    < HALF_SCREEN_THRESHOLD) {
                if (sortsByIndex) {
                    currentTurnsPartition.sort(
                            MessageTurnComparators::compareTurnsByIndexDescending);
                } else {
                    currentTurnsPartition.sort(MessageTurnComparators::compareTurnsByTimestamp);
                }
                topList.addAll(currentTurnsPartition);
            } else {
                if (sortsByIndex) {
                    currentTurnsPartition.sort(
                            MessageTurnComparators::compareTurnsByIndexAscending);
                } else {
                    currentTurnsPartition.sort(
                            MessageTurnComparators::compareTurnsByTimestampAscending);
                }
                bottomList.addAll(currentTurnsPartition);
            }
        }
        finalList.addAll(topList);
        finalList.addAll(existingTurns);
        finalList.addAll(bottomList);
        return Collections.unmodifiableList(finalList);
    }
}
