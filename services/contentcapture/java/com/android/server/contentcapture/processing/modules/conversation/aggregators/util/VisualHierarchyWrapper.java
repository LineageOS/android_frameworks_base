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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.util;

import static com.android.server.contentcapture.processing.modules.conversation.aggregators.util.GeometryUtils.normalizedBoundingBox;

import static java.lang.Math.min;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.graphics.RectF;
import android.service.contentcapture.conversation.ViewRule.ViewType;
import android.util.ArrayMap;
import android.util.Log;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.VisualHierarchy;
import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;

/**
 * Utility class for methods managing the {@link VisualHierarchy}. This class caches path-to-root
 * lookups.
 */
public class VisualHierarchyWrapper {
    private static final String TAG = "ccapiVisualHierWr";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private final VisualHierarchy mHierarchy;
    private final ArrayMap<AutofillId, ArrayList<VisualNode>> mParentCache = new ArrayMap<>();

    private VisualHierarchyWrapper(@NonNull final VisualHierarchy hierarchy) {
        this.mHierarchy = Objects.requireNonNull(hierarchy);
    }

    /**
     * Creates a utility wrapper for the supplied {@link VisualHierarchy}.
     *
     * @param hierarchy The visual hierarchy to wrap.
     * @return A new instance of VisualHierarchyWrapper.
     */
    public static @NonNull VisualHierarchyWrapper create(@NonNull final VisualHierarchy hierarchy) {
        return new VisualHierarchyWrapper(hierarchy);
    }

    /**
     * Produces a best attempt {@link MessageElement} from the given {@link VisualNode} with safe
     * defaults used wherever necessary to fill out the fields. This version does not include
     * content description.
     *
     * @param node The visual node to convert.
     * @param enableSortByIndex If true, index is populated using findIndex.
     * @param sessionState The active session state.
     * @return A new MessageElement representing the node.
     */
    public @NonNull MessageElement element(
            @NonNull final VisualNode node,
            final boolean enableSortByIndex,
            @NonNull final ConversationSessionState sessionState) {
        Objects.requireNonNull(node);
        Objects.requireNonNull(sessionState);
        final RectF boundingBox = normalizedBoundingBox(node, sessionState);
        final RectF safeBoundingBox = boundingBox != null ? boundingBox : new RectF();
        if (enableSortByIndex) {
            return MessageElement.create(
                    node,
                    VisualNodeExtractor.text(node).orElse(""),
                    safeBoundingBox,
                    findIndexAtDepth(node, 3));
        } else {
            return MessageElement.create(
                    node,
                    VisualNodeExtractor.text(node).orElse(""),
                    safeBoundingBox);
        }
    }

    /**
     * Produces a best attempt {@link MessageElement} from the given {@link VisualNode} with safe
     * defaults used wherever necessary to fill out the fields, including content description. If
     * the text is missing, uses the content description. If the content description is also
     * missing, uses an empty string.
     *
     * @param node The visual node to convert.
     * @param enableSortByIndex If true, index is populated using findIndex.
     * @param sessionState The active session state.
     * @return A new MessageElement representing the node.
     */
    public @NonNull MessageElement elementWithContentDescription(
            @NonNull final VisualNode node,
            final boolean enableSortByIndex,
            @NonNull final ConversationSessionState sessionState) {
        Objects.requireNonNull(node);
        Objects.requireNonNull(sessionState);
        final String text = VisualNodeExtractor.textOrContentDescription(node).orElse("");
        final RectF boundingBox = GeometryUtils.normalizedBoundingBox(node, sessionState);
        final RectF safeBoundingBox = boundingBox != null ? boundingBox : new RectF();
        if (enableSortByIndex) {
            return MessageElement.create(
                    node,
                    text,
                    safeBoundingBox,
                    findIndexAtDepth(node, 3));
        } else {
            return MessageElement.create(
                    node, text, safeBoundingBox);
        }
    }

    /**
     * Finds the first {@link VisualNode} instance matching the type with the lowest traversal
     * distance.
     *
     * @param state The active session state.
     * @param candidate The reference node.
     * @param key The ViewType to search for.
     * @return The closest matched VisualNode, or null if none is found.
     */
    public @Nullable VisualNode findClosestMatch(
            @NonNull final ConversationSessionState state,
            @NonNull final VisualNode candidate,
              final int key) {
        Objects.requireNonNull(state);
        Objects.requireNonNull(candidate);

        if (key == ViewType.VIEW_TYPE_CONTACT_NAME) {
            return findClosestContactNode(state, candidate, key);
        }
        if (key == ViewType.VIEW_TYPE_TITLE && !state.getCollection(key).isEmpty()) {
            // In all apps so far, we have only 1 Title node, cannot be more than one. We cannot
            // generically apply distance check here because of b/180059047. Once that is resolved
            // on the framework side, we could refactor this class to be more generic and robust.
            // In some cases we receive more than one node marked as TYPE_TITLE where one of
            // them has null text, adding protection for those cases.
            final List<VisualNode> titleNodes =
                    state.getCollection(key).stream()
                            .filter(
                                    visualNode ->
                                            (visualNode != null && visualNode.getText() != null))
                            .toList();
            return titleNodes.isEmpty() ? state.getCollection(key).get(0) : titleNodes.get(0);
        }
        if (key == ViewType.VIEW_TYPE_DELETION_REQUESTED && !state.getCollection(key).isEmpty()) {
            return state.getCollection(key).get(0);
        }

        if (key == ViewType.VIEW_TYPE_STATUS_TEXT || key == ViewType.VIEW_TYPE_PROFILE_IMAGE) {
            for (final VisualNode node : state.getCollection(key)) {
                if (hasSharedAncestorAtDepth(node, candidate, 4)) {
                    return node;
                }
            }
            return null;
        }

        long minDistance = Long.MAX_VALUE;
        VisualNode match = null;
        final List<VisualNode> nodesForKey = state.getCollection(key);
        if (nodesForKey.isEmpty()) {
            if (DEBUG) {
                Log.d(TAG, "findClosestMatch: No nodes found for key: " + key);
            }
            return null;
        }
        for (final VisualNode node : nodesForKey) {
            final long totalDistance = calculateTraversalDistance(candidate, node);
            if (totalDistance < minDistance) {
                minDistance = totalDistance;
                match = node;
            }
        }
        if (DEBUG && match != null) {
            Log.d(
                    TAG,
                    "findClosestMatch: Found closest match for key "
                            + key
                            + " to node "
                            + candidate.getAutofillId()
                            + " is node "
                            + match.getAutofillId()
                            + " with distance "
                            + minDistance);
        } else if (DEBUG) {
            Log.d(
                    TAG,
                    "findClosestMatch: No match found for key "
                            + key
                            + " near node "
                            + candidate.getAutofillId());
        }
        return match;
    }

    /**
     * Checks whether the {@code candidate} node shares a common parent or ancestor with the {@code
     * key} node at a specific structural depth from the candidate. This determines if the candidate
     * is in the same logical grouping (e.g., the same message block) as the key node.
     *
     * @param key The reference node whose parentage is being checked.
     * @param candidate The node to verify against the key's parentage.
     * @param depth The exact number of levels to traverse up the candidate's ancestor path.
     * @return {@code true} if the ancestor at the specified depth matches the key's parent; {@code
     *     false} otherwise.
     */
    private boolean hasSharedAncestorAtDepth(
            @NonNull final VisualNode key, @NonNull final VisualNode candidate, int depth) {
        final AutofillId keyParentId = key.getParentAutofillId();
        if (keyParentId == null) {
            return false;
        }
        VisualNode candidateAncestorMatch = candidate;
        for (int walkUp = 0; walkUp < depth; walkUp++) {
            if (candidateAncestorMatch != null) {
                candidateAncestorMatch =
                        mHierarchy.getNode(candidateAncestorMatch.getParentAutofillId());
            }
        }
        return (candidateAncestorMatch != null
                && candidateAncestorMatch.getAutofillId() != null
                && candidateAncestorMatch.getAutofillId().equals(keyParentId));
    }

    /**
     * Resolves the most appropriate contact name node for a given message candidate.
     *
     * <p>In scenarios like group chats, multiple contact names might exist at the same hierarchy
     * level. This method resolves contention by selecting the contact node that is positioned
     * geometrically above and closest to the candidate message node.
     *
     * <p>For individual chats, the Title will be used as a contact name and therefore only one node
     * to compare with.
     *
     * <p>In most supported layouts, the contact name is positioned above the text. However, in
     * cases where this is not true, the contact name is typically within the same subtree as the
     * text, so there is no contention of equal distance to multiple nodes.
     *
     * @param state The active session state containing collections of nodes.
     * @param candidate The message node for which a contact is being matched.
     * @param key The {@link ViewType.Type} identifier for contact nodes.
     * @return The best matched contact {@link VisualNode}, or {@code null} if no match is found.
     */
    private @Nullable VisualNode findClosestContactNode(
            @NonNull final ConversationSessionState state,
            @NonNull final VisualNode candidate,
             final int key) {
        long minDistance = Long.MAX_VALUE;
        VisualNode match = null;
        // Max Heap to find the node with the largest Bottom value.
        final PriorityQueue<VisualNode> heap =
                new PriorityQueue<>(
                        100,
                        Comparator.comparing(
                                (VisualNode arg) -> {
                                    final RectF box = normalizedBoundingBox(arg, state);
                                    return box != null ? box.bottom : Float.NEGATIVE_INFINITY;
                                },
                                (Float leftProperty, Float rightProperty) ->
                                        Float.compare(rightProperty, leftProperty)));

        final RectF candidateBox = normalizedBoundingBox(candidate, state);

        for (final VisualNode node : state.getCollection(key)) {
            final long totalDistance = calculateTraversalDistance(candidate, node);
            final RectF nodeBox = normalizedBoundingBox(node, state);
            final boolean isAboveCandidate =
                    nodeBox != null && candidateBox != null && nodeBox.bottom < candidateBox.bottom;
            if (totalDistance < minDistance) {
                match = node;
                minDistance = totalDistance;
            } else if (totalDistance == minDistance
                    && totalDistance != Long.MAX_VALUE
                    && isAboveCandidate) {
                // Only compare all the contact nodes that are equidistant from the candidate node
                heap.add(node);
            }
        }

        if (match != null) {
            final RectF matchBox = normalizedBoundingBox(match, state);
            if (matchBox != null && candidateBox != null && matchBox.bottom < candidateBox.bottom) {
                heap.add(match);
            }
            if (!heap.isEmpty()) {
                return heap.remove();
            }
        }
        return match;
    }

    /**
     * Returns the {@link VisualNode} and its ancestors all the way to the root node of the
     * hierarchy. The list is ordered from the given node up to the root.
     *
     * @param node The starting node.
     * @return An ArrayList of nodes representing the path to root.
     */
    public @NonNull ArrayList<VisualNode> pathToRoot(@NonNull final VisualNode node) {
        Objects.requireNonNull(node);
        final AutofillId nodeId = node.getAutofillId();
        if (mParentCache.containsKey(nodeId)) {
            return mParentCache.get(nodeId);
        }
        final ArrayList<VisualNode> path = new ArrayList<>();
        VisualNode currentNode = node;
        while (currentNode != null) {
            // Avoid infinite loops due to cycles.
            if (path.contains(currentNode)) {
                break;
            }
            path.add(currentNode);
            final AutofillId parentId = currentNode.getParentAutofillId();
            if (parentId != null) {
                currentNode = mHierarchy.getNode(parentId);
            } else {
                currentNode = null;
            }
        }
        mParentCache.put(nodeId, path);
        return path;
    }

    /**
     * Retrieves a node by its ID from the underlying VisualHierarchy.
     *
     * @param nodeId The ID of the node to retrieve.
     * @return The VisualNode, or null if not found.
     */
    public @Nullable VisualNode getNode(@Nullable final AutofillId nodeId) {
        if (nodeId == null) {
            return null;
        }
        return mHierarchy.getNode(nodeId);
    }

    /**
     * Calculates the graph traversal distance between two nodes in the visual hierarchy.
     *
     * <p>The distance is computed as the sum of the distances from each node to their lowest common
     * ancestor.
     *
     * @param one The first node.
     * @param two The second node.
     * @return The total number of edges between the two nodes, or {@link Long#MAX_VALUE} if they do
     *     not share a common ancestor.
     */
    private long calculateTraversalDistance(
            @NonNull final VisualNode one, @NonNull final VisualNode two) {
        final ArrayList<VisualNode> oneParentage = pathToRoot(one);
        final ArrayList<VisualNode> twoParentage = pathToRoot(two);
        final Optional<VisualNode> parent = findLowestCommonAncestor(oneParentage, twoParentage);
        return parent.map(
                        visualNode ->
                                (long) oneParentage.indexOf(visualNode)
                                        + twoParentage.indexOf(visualNode))
                .orElse(Long.MAX_VALUE);
    }

    /**
     * Finds the lowest common ancestor (LCA) between two nodes given their paths to the root.
     *
     * <p>This method uses a binary search over the paths, taking advantage of the fact that the
     * paths converge at the root and remain identical up to the LCA.
     *
     * @param oneParentage The path from the first node to the root.
     * @param twoParentage The path from the second node to the root.
     * @return An {@link Optional} containing the lowest common ancestor node, or empty if no common
     *     ancestor exists.
     */
    private @NonNull Optional<VisualNode> findLowestCommonAncestor(
            @NonNull final ArrayList<VisualNode> oneParentage,
            @NonNull final ArrayList<VisualNode> twoParentage) {
        // The parentage is a path from the node itself to the root node. The first element is the
        // node, and the last element is the root node.
        final int oneParentageSize = oneParentage.size();
        final int twoParentageSize = twoParentage.size();
        int start = 1;
        int mid;
        int end = min(oneParentageSize, twoParentageSize);
        int lastMatch = 0;

        // Use binary search to find the lowest common ancestor.
        while (start <= end) {
            mid = start + (end - start + 1) / 2;
            if (Objects.equals(
                    oneParentage.get(oneParentageSize - mid),
                    twoParentage.get(twoParentageSize - mid))) {
                lastMatch = mid;
                start = mid + 1;
            } else {
                end = mid - 1;
            }
        }

        if (lastMatch == 0) {
            return Optional.empty();
        }
        return Optional.of(oneParentage.get(oneParentageSize - lastMatch));
    }

    /**
     * Determines the child index of the node's ancestor at a specified structural depth.
     *
     * <p>This is used to establish the sequence index of a message element within a broader list by
     * traversing up the hierarchy for a specified number of levels, then finding the index of the
     * child node within its parent at that level.
     *
     * @param node The starting visual node.
     * @param depth The number of levels to traverse upwards to find the container.
     * @return The child index within the ancestor at the specified depth, or -1 if the hierarchy is
     *     not deep enough.
     */
    private int findIndexAtDepth(@NonNull final VisualNode node, int depth) {
        Objects.requireNonNull(node);
        if (depth < 1) {
            return -1;
        }
        VisualNode childInContainer = node;
        VisualNode container = mHierarchy.getNode(node.getParentAutofillId());

        for (int i = 1; i < depth; i++) {
            if (container == null) {
                return -1;
            }
            childInContainer = container;
            container = mHierarchy.getNode(container.getParentAutofillId());
        }

        if (container == null) {
            return -1;
        }

        return container.getChildrenAutofillIds().indexOf(childInContainer.getAutofillId());
    }
}
