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

import static java.util.stream.Collectors.toCollection;

import android.os.Trace;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.ViewRule.ViewType;
import android.util.Log;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.util.VisualHierarchyWrapper;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Strategy for aggregating {@link MessageTurn} instances from a {@link VisualNode} and the current
 * state, based on finding the lowest common ancestor of related nodes.
 */
public class LowestCommonAncestorStrategy implements MessageTurnAggregationStrategy {
    private static final String TAG = "LCAStrategy";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private final int mSourceKey;
    private final Set<Integer> mKeys;
    private final MessageAggregator mAggregator;
    private final ConversationRule mRuleSet;

    private LowestCommonAncestorStrategy(
            int sourceKey,
            Set<Integer> keys,
            MessageAggregator aggregator,
            ConversationRule ruleSet) {
        this.mSourceKey = sourceKey;
        this.mKeys = keys;
        this.mAggregator = aggregator;
        this.mRuleSet = ruleSet;
        if (DEBUG) {
            Log.d(
                    TAG,
                    "LowestCommonAncestorStrategy created with sourceKey: "
                            + sourceKey
                            + ", keys: "
                            + keys);
        }
    }

    /**
     * Creates a strategy configured to depend on the supplied {@link ViewType} keys and constructed
     * using the given aggregation function. Note the source {@link VisualNode} for the algorithm
     * must match the {@link ViewType} sourceKey.
     *
     * @param sourceKey The primary ViewType.Type to start the aggregation from.
     * @param keys Other ViewType.Type keys to look for in relation to the sourceKey node.
     * @param aggregator The aggregator function to combine MessageElements into a MessageTurn.
     * @param ruleSet The RuleSet to use for configuration.
     */
    public static LowestCommonAncestorStrategy create(
            int sourceKey,
            Set<Integer> keys,
            MessageAggregator aggregator,
            ConversationRule ruleSet) {
        if (DEBUG) {
            Log.d(TAG, "create: sourceKey=" + sourceKey + ", keys=" + keys);
        }
        return new LowestCommonAncestorStrategy(sourceKey, keys, aggregator, ruleSet);
    }

    private static MessageElement createMessageElement(
            VisualHierarchyWrapper wrapper,
            VisualNode node,
            boolean enableSortByIndex,
            boolean enableLabelWithAncestorRules,
            ConversationSessionState sessionState) {
        if (DEBUG) {
            Log.d(
                    TAG,
                    "createMessageElement: Node "
                            + node.getAutofillId()
                            + ", enableLabelWithAncestorRules="
                            + enableLabelWithAncestorRules);
        }
        if (enableLabelWithAncestorRules) {
            return wrapper.elementWithContentDescription(node, enableSortByIndex, sessionState);
        } else {
            return wrapper.element(node, enableSortByIndex, sessionState);
        }
    }

    @Override
    public List<MessageTurn> onView(ConversationSessionState sessionState) {
        Trace.beginSection("LCAS.onView");
        if (DEBUG) {
            Log.d(TAG, "onView: Starting aggregation for sourceKey: " + mSourceKey);
        }
        VisualHierarchyWrapper wrapper = sessionState.getVisualHierarchyWrapper();
        List<VisualNode> sourceNodes = sessionState.getCollection(mSourceKey);

        if (sourceNodes == null || sourceNodes.isEmpty()) {
            if (DEBUG) {
                Log.d(TAG, "onView: No nodes found for sourceKey: " + mSourceKey);
            }
            Trace.endSection();
            return List.of();
        }

        if (DEBUG) {
            Log.d(
                    TAG,
                    "onView: Found " + sourceNodes.size() + " source nodes for type " + mSourceKey);
        }

        List<MessageTurn> results =
                sourceNodes.stream()
                        .map(
                                n -> {
                                    if (DEBUG) {
                                        Log.d(
                                                TAG,
                                                "onView: Processing source node: "
                                                        + n.getAutofillId());
                                    }
                                    return messageFromSourceNode(
                                            n, sessionState, mSourceKey, wrapper);
                                })
                        .filter(Optional::isPresent)
                        .map(Optional::get)
                        .distinct()
                        .collect(toCollection(ArrayList::new));

        if (DEBUG) {
            Log.d(TAG, "onView: Aggregated " + results.size() + " unique MessageTurns.");
            for (int i = 0; i < results.size(); i++) {
                Log.d(TAG, "onView: Result " + i + ": " + results.get(i));
            }
        }
        Trace.endSection();
        return List.copyOf(results);
    }

    private Map<Integer, MessageElement> collectClosestMessageElements(
            ConversationSessionState sessionState,
            int viewType,
            VisualNode node,
            VisualHierarchyWrapper wrapper) {
        if (DEBUG) {
            Log.d(
                    TAG,
                    "collectClosestMessageElements: Start for node "
                            + node.getAutofillId()
                            + ", viewType "
                            + viewType);
        }
        Map<Integer, MessageElement> elements = new HashMap<>();

        boolean enableSortByIndex =
                mRuleSet.getTurnClusteringRule().isSortingByLayoutIndexEnabled();
        boolean enableLabelWithAncestorRules = true;
        if (DEBUG) {
            Log.d(
                    TAG,
                    "collectClosestMessageElements: enableSortByIndex="
                            + enableSortByIndex
                            + ", enableLabelWithAncestorRules="
                            + enableLabelWithAncestorRules);
        }

        MessageElement sourceElement =
                createMessageElement(
                        wrapper,
                        node,
                        enableSortByIndex,
                        enableLabelWithAncestorRules,
                        sessionState);
        elements.put(viewType, sourceElement);
        if (DEBUG) {
            Log.d(
                    TAG,
                    "collectClosestMessageElements: Added source element for "
                            + viewType
                            + ": "
                            + sourceElement);
        }

        for (int key : mKeys) {
            if (DEBUG) {
                Log.d(
                        TAG,
                        "collectClosestMessageElements: Searching for closest match for key: "
                                + key);
            }
            VisualNode match = wrapper.findClosestMatch(sessionState, node, key);
            if (match != null) {
                MessageElement matchedElement =
                        createMessageElement(
                                wrapper,
                                match,
                                enableSortByIndex,
                                enableLabelWithAncestorRules,
                                sessionState);
                elements.put(key, matchedElement);
                if (DEBUG) {
                    Log.d(
                            TAG,
                            "collectClosestMessageElements: Found closest match for key "
                                    + key
                                    + ": node "
                                    + match.getAutofillId()
                                    + ", element: "
                                    + matchedElement);
                }
            } else {
                if (DEBUG) {
                    Log.d(TAG, "collectClosestMessageElements: No closest match for key " + key);
                }
            }
        }

        if (DEBUG) {
            Log.d(
                    TAG,
                    "collectClosestMessageElements: Finished. Found "
                            + elements.size()
                            + " elements.");
        }
        return Map.copyOf(elements);
    }

    private Optional<MessageTurn> messageFromSourceNode(
            VisualNode node,
            ConversationSessionState sessionState,
            int viewType,
            VisualHierarchyWrapper wrapper) {
        if (DEBUG) {
            Log.d(
                    TAG,
                    "messageFromSourceNode: Processing node "
                            + node.getAutofillId()
                            + " for type "
                            + viewType);
        }
        Map<Integer, MessageElement> messageElements =
                collectClosestMessageElements(sessionState, viewType, node, wrapper);

        if (DEBUG) {
            Log.d(
                    TAG,
                    "messageFromSourceNode: Collected "
                            + messageElements.size()
                            + " elements. Calling aggregator.");
        }
        Optional<MessageTurn> turn =
                mAggregator.aggregate(sessionState, viewType, messageElements, mRuleSet, node);
        if (DEBUG) {
            if (turn.isPresent()) {
                Log.d(TAG, "messageFromSourceNode: Aggregator returned MessageTurn: " + turn.get());
            } else {
                Log.d(TAG, "messageFromSourceNode: Aggregator returned empty Optional.");
            }
        }
        return turn;
    }
}
