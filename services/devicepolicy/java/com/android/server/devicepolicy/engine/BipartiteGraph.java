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

package com.android.server.devicepolicy.engine;

import android.annotation.NonNull;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * A generic dynamic bipartite graph.
 *
 * <p>Nodes on one side are of type L (Left), nodes on the other side are of type R (Right). Edges
 * are labeled with values of type V. Allows adding and removing nodes and edges, and querying
 * neighbors.
 *
 * <p>This API distinguishes between "Redundant Operations" and "Missing Prerequisites":
 *
 * <p>Redundant Operations are Idempotent: Removing a node/edge that does not exist, or adding a
 * node/edge that already exists, satisfies the caller's intent without changing the state. These
 * operations succeed silently (or return false) because the desired outcome is achieved even if the
 * caller had wrong assumptions before the call. The return value allows the caller to check it.
 *
 * <p>Missing Prerequisites throw Exceptions: Attempting to add, remove, or query edges involving
 * nodes that have not been explicitly added to the graph is treated as a logic error. It indicates
 * the caller is operating with an invalid or stale view of the graph's structure (its node domain).
 * Unlike redundant operations, we cannot fulfill the intent (e.g., adding an edge) without
 * violating graph invariants (edges must connect existing nodes) and cannot communicate this via
 * the return value.
 */
class BipartiteGraph<L, R, V> {
    // Invariant: mLeftNodes and mRightNodes should always encode the same set of edges.
    // Invariant: Innermost sets are never empty; if all destinations for value V are
    // removed, V itself is pruned from the map.
    // Note: Outer map keys (the nodes themselves) are NOT pruned upon edge removal because these
    // keys are the ground truth for which nodes are present in the graph.
    @NonNull private final Map<L, Map<V, Set<R>>> mLeftNodes = new HashMap<>();
    @NonNull private final Map<R, Map<V, Set<L>>> mRightNodes = new HashMap<>();

    /**
     * Adds the specified node to the left side of the graph if it is not already present. Returns
     * true if the node was successfully added, and false if the node already exists.
     *
     * <p>This operation is idempotent; adding a node that already exists does not change the graph
     * state.
     */
    public boolean addLeftNode(@NonNull L node) {
        return mLeftNodes.putIfAbsent(node, new HashMap<>()) == null;
    }

    /**
     * Removes the specified node from the left side of the graph and deletes all its associated
     * edges. Returns true if the node was successfully removed, and false if the node does not
     * exist.
     *
     * <p>This operation is idempotent; removing a node that does not exist does not change the
     * graph state.
     */
    public boolean removeLeftNode(@NonNull L node) {
        if (!containsLeftNode(node)) {
            return false;
        }
        removeNode(mLeftNodes, mRightNodes, node);
        return true;
    }

    /**
     * Adds the specified node to the right side of the graph if it is not already present. Returns
     * true if the node was successfully added, and false if the node already exists.
     *
     * <p>This operation is idempotent; adding a node that already exists does not change the graph
     * state.
     */
    public boolean addRightNode(@NonNull R node) {
        return mRightNodes.putIfAbsent(node, new HashMap<>()) == null;
    }

    /**
     * Removes the specified node from the right side of the graph and deletes all its associated
     * edges. Returns true if the node was successfully removed, and false if the node does not
     * exist.
     *
     * <p>This operation is idempotent; removing a node that does not exist does not change the
     * graph state.
     */
    public boolean removeRightNode(@NonNull R node) {
        if (!containsRightNode(node)) {
            return false;
        }
        removeNode(mRightNodes, mLeftNodes, node);
        return true;
    }

    /**
     * Adds an edge between the specified left and right nodes with the given value. Returns true if
     * the edge was successfully added, and false if the edge already exists.
     *
     * <p>This operation is idempotent; adding an edge that already exists does not change the graph
     * state.
     *
     * @throws IllegalArgumentException if either {@code left} or {@code right} node is not present
     *     in the graph.
     */
    public boolean addEdge(@NonNull L left, @NonNull V value, @NonNull R right) {
        requireNodePresent(mLeftNodes, "left", left);
        requireNodePresent(mRightNodes, "right", right);

        if (!mLeftNodes.get(left).computeIfAbsent(value, k -> new HashSet<>()).add(right)) {
            // Edge already present.
            return false;
        }
        mRightNodes.get(right).computeIfAbsent(value, k -> new HashSet<>()).add(left);
        return true;
    }

    /**
     * Removes the edge between the specified left and right nodes with the given value. Returns
     * true if the edge was successfully removed, and false if the edge does not exist.
     *
     * <p>This operation is idempotent; removing an edge that does not exist does not change the
     * graph state.
     *
     * @throws IllegalArgumentException if either {@code left} or {@code right} node is not present
     *     in the graph.
     */
    public boolean removeEdge(@NonNull L left, @NonNull V value, @NonNull R right) {
        requireNodePresent(mLeftNodes, "left", left);
        requireNodePresent(mRightNodes, "right", right);

        boolean removedLeft = removeHalfEdge(mLeftNodes, left, right, value);
        if (!removedLeft) {
            // Edge is not there to start with.
            return false;
        }

        removeHalfEdge(mRightNodes, right, left, value);

        return true;
    }

    /**
     * Returns an unmodifiable set of left nodes that are connected to the specified right node with
     * the given edge value. Returns an empty set if there are no such connections.
     *
     * @throws IllegalArgumentException if the {@code right} node is not present in the graph.
     */
    @NonNull
    public Set<L> getLeftNodes(@NonNull R right, @NonNull V value) {
        requireNodePresent(mRightNodes, "right", right);
        return Collections.unmodifiableSet(
                mRightNodes.get(right).getOrDefault(value, Collections.emptySet()));
    }

    /**
     * Returns an unmodifiable set of right nodes that are connected to the specified left node with
     * the given edge value. Returns an empty set if there are no such connections.
     *
     * @throws IllegalArgumentException if the {@code left} node is not present in the graph.
     */
    @NonNull
    public Set<R> getRightNodes(@NonNull L left, @NonNull V value) {
        requireNodePresent(mLeftNodes, "left", left);
        return Collections.unmodifiableSet(
                mLeftNodes.get(left).getOrDefault(value, Collections.emptySet()));
    }

    /**
     * Returns an unmodifiable set of all edge values originating from the specified left node.
     *
     * @throws IllegalArgumentException if the {@code left} node is not present in the graph.
     */
    @NonNull
    public Set<V> getLeftEdgeValues(@NonNull L left) {
        requireNodePresent(mLeftNodes, "left", left);
        return Collections.unmodifiableSet(mLeftNodes.get(left).keySet());
    }

    /**
     * Returns an unmodifiable set of all edge values terminating at the specified right node.
     *
     * @throws IllegalArgumentException if the {@code right} node is not present in the graph.
     */
    @NonNull
    public Set<V> getRightEdgeValues(@NonNull R right) {
        requireNodePresent(mRightNodes, "right", right);
        return Collections.unmodifiableSet(mRightNodes.get(right).keySet());
    }

    /** Returns an unmodifiable set of all left nodes currently in the graph. */
    @NonNull
    public Set<L> getLeftNodes() {
        return Collections.unmodifiableSet(mLeftNodes.keySet());
    }

    /** Returns an unmodifiable set of all right nodes currently in the graph. */
    @NonNull
    public Set<R> getRightNodes() {
        return Collections.unmodifiableSet(mRightNodes.keySet());
    }

    /**
     * Returns true if the specified node exists on the left side of the graph, and false otherwise.
     */
    public boolean containsLeftNode(@NonNull L node) {
        return mLeftNodes.containsKey(node);
    }

    /**
     * Returns true if the specified node exists on the right side of the graph, and false
     * otherwise.
     */
    public boolean containsRightNode(@NonNull R node) {
        return mRightNodes.containsKey(node);
    }

    /** Throws {@link IllegalArgumentException} if the specified node is not present in the map. */
    private static void requireNodePresent(
            @NonNull Map<?, ?> map, @NonNull String side, @NonNull Object node) {
        if (!map.containsKey(node)) {
            throw new IllegalArgumentException("Unknown " + side + " node: " + node);
        }
    }

    /**
     * Removes a directed connection from {@code from} to {@code to} with the given value. Prunes
     * empty inner collections to avoid empty inner maps keys. Returns true if removed.
     */
    private static <A, B, V> boolean removeHalfEdge(
            @NonNull Map<A, Map<V, Set<B>>> map, @NonNull A from, @NonNull B to, @NonNull V value) {
        // Get the inner map of edges for the 'from' node.
        var toNodesMap = map.get(from);
        if (toNodesMap == null) {
            return false;
        }
        // Get the set of 'to' nodes for the given edge value.
        var toNodes = toNodesMap.get(value);
        if (toNodes == null) {
            return false;
        }
        // Remove the 'to' node from the set.
        boolean removed = toNodes.remove(to);
        // If the set is empty, prune the edge value from the inner map.
        if (toNodes.isEmpty()) {
            toNodesMap.remove(value);
        }
        return removed;
    }

    /**
     * Removes {@code node} from {@code fromMap} and cleanly removes all its associated connections
     * from {@code toMap}.
     */
    private static <A, B, V> void removeNode(
            @NonNull Map<A, Map<V, Set<B>>> fromMap,
            @NonNull Map<B, Map<V, Set<A>>> toMap,
            @NonNull A node) {
        // Get all edges originating from this node.
        var edges = fromMap.get(node);
        if (edges != null) {
            // For each edge value and set of connected nodes remove reverse connections.
            edges.forEach(
                    (val, linkedNodes) -> {
                        linkedNodes.forEach(
                                linkedNode -> {
                                    removeHalfEdge(toMap, linkedNode, node, val);
                                });
                    });
        }
        // Finally, remove the node itself from the map.
        fromMap.remove(node);
    }
}
