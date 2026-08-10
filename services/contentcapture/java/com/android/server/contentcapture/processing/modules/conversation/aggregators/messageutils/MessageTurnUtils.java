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

import android.text.TextUtils;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;

/**
 * Common static helper methods for working with MessageTurn objects.
 */
public final class MessageTurnUtils {

    private static final double HALF_SCREEN_THRESHOLD = 0.3;

    private MessageTurnUtils() {}

    /**
     * Checks if two MessageTurns are equivalent for alignment purposes.
     */
    static boolean messageTurnEquivalent(MessageTurn a, MessageTurn b) {
        if (a == null || b == null) {
            return false;
        }
        return a.text().value().equals(b.text().value())
                && a.contactName().value().equals(b.contactName().value())
                && a.isSent() == b.isSent();
    }

    /**
     * Checks if the text node within a MessageTurn has valid text.
     */
    static boolean textNodeHasText(MessageTurn turn) {
        return MessageTurn.textNodeIsPresent(turn)
                && !TextUtils.isEmpty(turn.text().value())
                && !turn.text().value().equals("UNKNOWN");
    }

    /**
     * Gets the normalized bottom coordinate of a message, with a default.
     */
    static double getNormalizedBottomCoordinate(MessageTurn message) {
        return message
                .normalizedBottomCoordinate()
                .map(Float::doubleValue)
                .orElse(HALF_SCREEN_THRESHOLD);
    }

    /**
     * Gets the normalized top coordinate of a message, with a default.
     */
    static double getNormalizedTopCoordinate(MessageTurn message) {
        return message.normalizedTopCoordinate()
                .map(Float::doubleValue)
                .orElse(HALF_SCREEN_THRESHOLD);
    }
}
