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

import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;

import java.util.Optional;

/**
 * Static comparator methods for sorting lists of MessageTurn objects.
 */
public final class MessageTurnComparators {

    static final int MINIMUM_TIMESTAMP_DIFF_MILLIS = 3;

    private MessageTurnComparators() {}

    /**
     * Compares turns based on timestamp and fallback to screen position.
     * Used for sorting turns that are actively being updated on screen.
     */
    static int compareRunningTurns(
            MessageTurn t1, MessageTurn t2, boolean reverseTimestampOrder) {
        boolean hasNode1 = t1.text().node().isPresent();
        boolean hasNode2 = t2.text().node().isPresent();
        if (hasNode1 && hasNode2) {
            long t1Timestamp = t1.text().node().get().getLastUpdateTimestampMillis();
            long t2Timestamp = t2.text().node().get().getLastUpdateTimestampMillis();
            int timeCompare = Long.compare(t1Timestamp, t2Timestamp);
            if (timeCompare != 0) {
                return reverseTimestampOrder ? -timeCompare : timeCompare;
            }
            return compareTurns(t1, t2);
        }
        if (hasNode1 != hasNode2) {
            return Boolean.compare(hasNode2, hasNode1);
        }
        return compareTurns(t1, t2);
    }

    /**
     * Compares turns by timestamp in ascending order, falling back to screen position.
     */
    static int compareTurnsByTimestampAscending(MessageTurn t1, MessageTurn t2) {
        boolean hasNode1 = t1.text().node().isPresent();
        boolean hasNode2 = t2.text().node().isPresent();
        if (hasNode1 && hasNode2) {
            long t1Timestamp = t1.text().node().get().getLastUpdateTimestampMillis();
            long t2Timestamp = t2.text().node().get().getLastUpdateTimestampMillis();
            int timeCompare = Long.compare(t1Timestamp, t2Timestamp);
            return timeCompare != 0 ? timeCompare : compareTurns(t1, t2);
        }
        if (hasNode1 != hasNode2) {
            return Boolean.compare(hasNode2, hasNode1);
        }
        return compareTurns(t1, t2);
    }

    /**
     * Compares turns by timestamp in descending order, falling back to screen position.
     */
    static int compareTurnsByTimestamp(MessageTurn t1, MessageTurn t2) {
        boolean hasNode1 = t1.text().node().isPresent();
        boolean hasNode2 = t2.text().node().isPresent();
        if (hasNode1 && hasNode2) {
            long t1Timestamp = t1.text().node().get().getLastUpdateTimestampMillis();
            long t2Timestamp = t2.text().node().get().getLastUpdateTimestampMillis();
            int timeCompare = Long.compare(t2Timestamp, t1Timestamp); // Descending
            return timeCompare != 0 ? timeCompare : compareTurns(t1, t2);
        }
        if (hasNode1 != hasNode2) {
            return Boolean.compare(hasNode2, hasNode1);
        }
        return compareTurns(t1, t2);
    }

    /**
     * Compares turns by index in descending order, falling back to screen position.
     */
    static int compareTurnsByIndexDescending(MessageTurn t1, MessageTurn t2) {
        int t1Index = t1.index();
        int t2Index = t2.index();
        int indexCompare = Integer.compare(t2Index, t1Index); // Descending
        return indexCompare != 0 ? indexCompare : compareTurns(t1, t2);
    }

    /**
     * Compares turns by index in ascending order, falling back to screen position.
     */
    static int compareTurnsByIndexAscending(MessageTurn t1, MessageTurn t2) {
        int t1Index = t1.index();
        int t2Index = t2.index();
        int indexCompare = Integer.compare(t1Index, t2Index); // Ascending
        return indexCompare != 0 ? indexCompare : compareTurns(t1, t2);
    }

    /**
     * Compares turns primarily by their bottom screen coordinate.
     */
    static int compareTurns(MessageTurn t1, MessageTurn t2) {
        Optional<Float> t1Bottom = t1.normalizedBottomCoordinate();
        Optional<Float> t2Bottom = t2.normalizedBottomCoordinate();
        if (t1Bottom.isPresent() && t2Bottom.isPresent()) {
            return Float.compare(t1Bottom.get(), t2Bottom.get());
        }
        // Handle cases where one or both might be missing, prioritizing present values.
        return Boolean.compare(t2Bottom.isPresent(), t1Bottom.isPresent());
    }
}
