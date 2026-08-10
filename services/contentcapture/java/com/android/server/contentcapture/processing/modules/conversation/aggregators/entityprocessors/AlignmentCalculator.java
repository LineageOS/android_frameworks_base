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

import android.annotation.Nullable;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.ViewRule.ViewType;
import android.util.Log;

import com.android.server.contentcapture.processing.VisualHierarchy;
import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.VisualPropertySet;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.entities.AlignedPair;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

/**
 * Calculates the horizontal alignment boundaries for a message element based on its parent nodes in
 * the VisualHierarchy.
 */
public class AlignmentCalculator {
    private static final String TAG = "AlignmentCalculator";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    /**
     * Calculates the horizontal alignment boundaries for a message element based on its parent
     * nodes in the VisualHierarchy.
     *
     * @param text The message element to align.
     * @param sessionState The data handler containing the current session state.
     * @param sourceKey The view type identifier for the message element.
     * @param ruleSet The conversation rule specifying the parent layout number.
     * @return An AlignedPair containing the left and right alignment boundary.
     */
    static AlignedPair<Integer> getAlignment(
            MessageElement text,
            ConversationSessionState sessionState,
            int sourceKey,
            @Nullable ConversationRule ruleSet) {
        if (ruleSet == null || ruleSet.getTurnClusteringRule().getAncestorDepth() == 0) {
            return AlignedPair.create(Integer.MIN_VALUE, Integer.MAX_VALUE);
        }
        int parentNumber = ruleSet.getTurnClusteringRule().getAncestorDepth();

        if (DEBUG) {
            Log.d(TAG, "[getAlignment] [Parent Number: " + parentNumber + "]");
        }

        if (sourceKey == ViewType.VIEW_TYPE_SENT_MESSAGE_TEXT
                || sourceKey == ViewType.VIEW_TYPE_RECEIVED_MESSAGE_TEXT) {
            if (text != null && text.node() != null && text.node().isPresent()) {
                VisualHierarchy visualHierarchy = sessionState.getVisualHierarchy();
                int level = 0;
                VisualNode node = visualHierarchy.getNode(text.node().get().getAutofillId());
                while (level < parentNumber && node != null) {
                    node = visualHierarchy.getNode(node.getParentAutofillId());
                    level++;
                }
                int left = Integer.MIN_VALUE;
                int right = Integer.MAX_VALUE;
                if (node != null) {
                    VisualPropertySet visualPropertySet = node.getVisualPropertySet();
                    if (visualPropertySet != null) {
                        left = visualPropertySet.getLeft();
                        right = visualPropertySet.getLeft() + visualPropertySet.getWidth();
                    }
                }
                if (DEBUG) {
                    Log.d(
                            TAG,
                            "[getAlignment][Alignment][Left: "
                                    + left
                                    + "][Right: "
                                    + right
                                    + "]");
                }
                return AlignedPair.create(left, right);
            }
        }
        return AlignedPair.create(Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

  /** Private constructor to prevent instantiation. */
    private AlignmentCalculator() {}
}
