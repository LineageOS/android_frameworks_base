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

import android.service.contentcapture.conversation.TurnClusteringRule.ContentCheckStrategy;
import android.util.Log;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Handles merging of current and existing MessageTurns, identifying new and replaced turns.
 */
public final class MessageTurnMerger {
    private static final String TAG = "MessageTurnMerger";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);
    private static final boolean VERBOSE = Log.isLoggable(TAG, Log.VERBOSE);

    private MessageTurnMerger() {}

    /**
     * Merges current turns with existing turns, filters, and prepares for ordering.
     * This method now focuses on the merging logic and delegates ordering.
     */
    static List<MessageTurn> mergeMessageTurns(
            List<MessageTurn> currentTurns,
            List<MessageTurn> existingTurns,
            boolean needsPartialCheck,
            @ContentCheckStrategy int contentCheckStrategy,
            ConversationSessionState sessionState) {

        List<MessageTurn> updatedExistingTurns =
                existingTurns.stream()
                        .filter(existingTurn -> isPresentInHierarchy(sessionState, existingTurn))
                        .filter(
                                existingTurn -> {
                                    if (contentCheckStrategy
                                            == ContentCheckStrategy.MATCH_DEFAULT) {
                                        return isExistingTurnReplacedAndMarkReplacementAsNew(
                                                existingTurn,
                                                currentTurns,
                                                needsPartialCheck,
                                                sessionState);
                                    } else {
                                        return isExistingTurnReplacedAndMarkReplacementAsNew(
                                                existingTurn,
                                                currentTurns,
                                                contentCheckStrategy,
                                                sessionState);
                                    }
                                })
                        .map(
                                existingTurn ->
                                        currentTurns.stream()
                                                .filter(
                                                        currentTurn ->
                                                                currentTurn.equalsByAutofillId(
                                                                        existingTurn))
                                                .findAny()
                                                .orElse(existingTurn))
                        .collect(Collectors.toList());

        List<MessageTurn> newTurns =
                currentTurns.stream()
                        .filter(
                                newTurn -> {
                                    if (contentCheckStrategy
                                            == ContentCheckStrategy.MATCH_DEFAULT) {
                                        return isTrulyNewTurn(
                                                newTurn,
                                                updatedExistingTurns,
                                                needsPartialCheck,
                                                sessionState);
                                    } else {
                                        return isTrulyNewTurn(
                                                newTurn,
                                                updatedExistingTurns,
                                                contentCheckStrategy,
                                                sessionState);
                                    }
                                })
                        .collect(Collectors.toList());

        List<MessageTurn> combined = new ArrayList<>(updatedExistingTurns);
        combined.addAll(newTurns);
        return combined;
    }

    /**
     * Combines current and existing turns, filters, and orders them.
     */
    public static List<MessageTurn> mergeAndOrderMessageTurns(
            List<MessageTurn> currentTurns,
            List<MessageTurn> existingTurns,
            boolean needsPartialCheck,
            boolean startsFromTop,
            boolean sortsByIndex,
            @ContentCheckStrategy int contentCheckStrategy,
            int fewMessagesThreshold,
            ConversationSessionState sessionState) {
        List<MessageTurn> updatedExistingTurns =
                existingTurns.stream()
                        .filter(existingTurn -> isPresentInHierarchy(sessionState, existingTurn))
                        .filter(
                                existingTurn -> {
                                    if (contentCheckStrategy
                                            == ContentCheckStrategy.MATCH_DEFAULT) {
                                        return isExistingTurnReplacedAndMarkReplacementAsNew(
                                                existingTurn,
                                                currentTurns,
                                                needsPartialCheck,
                                                sessionState);
                                    } else {
                                        return isExistingTurnReplacedAndMarkReplacementAsNew(
                                                existingTurn,
                                                currentTurns,
                                                contentCheckStrategy,
                                                sessionState);
                                    }
                                })
                        .map(
                                existingTurn ->
                                        currentTurns.stream()
                                                .filter(
                                                        currentTurn ->
                                                                currentTurn.equalsByAutofillId(
                                                                        existingTurn))
                                                .findAny()
                                                .orElse(existingTurn))
                        .collect(Collectors.toList());

        List<MessageTurn> updatedCurrentTurns =
                currentTurns.stream()
                        .filter(
                                newTurn -> {
                                    if (contentCheckStrategy
                                            == ContentCheckStrategy.MATCH_DEFAULT) {
                                        return isTrulyNewTurn(
                                                newTurn,
                                                updatedExistingTurns,
                                                needsPartialCheck,
                                                sessionState);
                                    } else {
                                        return isTrulyNewTurn(
                                                newTurn,
                                                updatedExistingTurns,
                                                contentCheckStrategy,
                                                sessionState);
                                    }
                                })
                        .collect(Collectors.toList());

        return MessageTurnOrderer.getOrderedTurns(
                updatedCurrentTurns,
                updatedExistingTurns,
                startsFromTop,
                sortsByIndex,
                fewMessagesThreshold);
    }

    private static boolean isPresentInHierarchy(
            ConversationSessionState sessionState, MessageTurn existingTurn) {
        if (MessageTurn.textNodeIsPresent(existingTurn)) {
            AutofillId nodeId = existingTurn.text().node().get().getAutofillId();
            try {
                return (sessionState.getVisualHierarchy().getNode(nodeId)
                        != null);
            } catch (UnsupportedOperationException e) {
                if (DEBUG) {
                    Log.d(TAG,
                            "getNode not supported");
                }
            }
        }
        if (VERBOSE) {
            Log.v(TAG, "Text node is not present for current existingTurns");
        }
        return true;
    }

    @Deprecated
    private static boolean isExistingTurnReplacedAndMarkReplacementAsNew(
            MessageTurn existingTurn,
            List<MessageTurn> currentTurns,
            boolean needsPartialCheck,
            ConversationSessionState sessionState) {
        Optional<MessageTurn> replacementTurnOptional =
                currentTurns.stream()
                        .filter(
                                currentTurn ->
                                        existingTurn.equalsByAutofillId(currentTurn)
                                                && !existingTurn.equalsByContents(
                                                        currentTurn, needsPartialCheck))
                        .findAny();
        if (replacementTurnOptional.isPresent()
                && MessageTurnUtils.textNodeHasText(replacementTurnOptional.get())) {
            MessageTurn replacementTurn = replacementTurnOptional.get();
            replacementTurn
                    .text()
                    .node()
                    .ifPresent(
                            node -> {
                                if (sessionState.getNodeAttributeStore()
                                        .isViewTypeDataForNodeAvailable(node)) {
                                    int viewType =
                                             sessionState.getNodeAttributeStore()
                                                    .getNodeViewType(node);
                                    sessionState
                                            .getNodeAttributeStore()
                                            .updateNodeViewLabelData(node, viewType, true);
                                }
                            });
        }
        return replacementTurnOptional.isEmpty();
    }

    private static boolean isExistingTurnReplacedAndMarkReplacementAsNew(
            MessageTurn existingTurn,
            List<MessageTurn> currentTurns,
            @ContentCheckStrategy int contentCheckStrategy,
            ConversationSessionState sessionState) {
        Optional<MessageTurn> replacementTurnOptional =
                currentTurns.stream()
                        .filter(
                                currentTurn ->
                                        existingTurn.equalsByAutofillId(currentTurn)
                                                && !existingTurn.equalsByContents(
                                                        currentTurn, contentCheckStrategy))
                        .findAny();
        if (replacementTurnOptional.isPresent()
                && MessageTurnUtils.textNodeHasText(replacementTurnOptional.get())) {
            MessageTurn replacementTurn = replacementTurnOptional.get();
            replacementTurn
                    .text()
                    .node()
                    .ifPresent(
                            node -> {
                                if (sessionState.getNodeAttributeStore()
                                        .isViewTypeDataForNodeAvailable(node)) {
                                    int viewType =
                                             sessionState.getNodeAttributeStore()
                                                    .getNodeViewType(node);
                                    sessionState
                                            .getNodeAttributeStore()
                                            .updateNodeViewLabelData(node, viewType, true);
                                }
                            });
        }
        return replacementTurnOptional.isEmpty();
    }

    @Deprecated
    private static boolean isTrulyNewTurn(
            MessageTurn currentTurn,
            List<MessageTurn> existingTurns,
            boolean needsPartialCheck,
            ConversationSessionState sessionState) {
        if (!MessageTurn.textNodeIsPresent(currentTurn)) {
            return false;
        }
        VisualNode node = currentTurn.text().node().get();

        if (!sessionState.getNodeAttributeStore().isViewTypeDataForNodeAvailable(node)
                || !sessionState.getNodeAttributeStore().isNodeNew(node)) {
            return false;
        }

        if (existingTurns.stream()
                .anyMatch(
                        existingTurn ->
                                currentTurn.equalsByContentsAndAutofillId(
                                        existingTurn, needsPartialCheck))) {
            return false;
        }
        return true;
    }

    private static boolean isTrulyNewTurn(
            MessageTurn currentTurn,
            List<MessageTurn> existingTurns,
            @ContentCheckStrategy int contentCheckStrategy,
            ConversationSessionState sessionState) {
        if (!MessageTurn.textNodeIsPresent(currentTurn)) {
            return false;
        }
        VisualNode node = currentTurn.text().node().get();

        if (!sessionState.getNodeAttributeStore().isViewTypeDataForNodeAvailable(node)
                || !sessionState.getNodeAttributeStore().isNodeNew(node)) {
            return false;
        }

        if (existingTurns.stream()
                .anyMatch(
                        existingTurn ->
                                contentCheckStrategy
                                        == ContentCheckStrategy.MATCH_TEXT_IGNORE_CONTAINER
                                        ? currentTurn.equalsByContents(
                                                existingTurn, contentCheckStrategy)
                                        : currentTurn.equalsByContentsAndAutofillId(
                                                existingTurn, contentCheckStrategy))) {
            return false;
        }
        return true;
    }
}
