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
package com.android.server.contentcapture.processing;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.util.ArrayMap;
import android.util.Slog;
import android.view.autofill.AutofillId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Queue;

/**
 * Mutable implementation of {@link VisualHierarchy} that allows for adding, updating, and removing
 * nodes.
 */
public final class MutableVisualHierarchy implements VisualHierarchy {
    private static final String TAG = "MutableVisualHierarchy";
    private static final int MAX_NODES = 20000;
    private final List<VisualNode> mRootNodes = new ArrayList<>();
    private final Map<AutofillId, MutableVisualNode> mNodes = new ArrayMap<>();

    @Override
    @NonNull
    public Collection<VisualNode> getRootNodes() {
        return Collections.unmodifiableCollection(mRootNodes);
    }

    @Override
    @NonNull
    public Collection<VisualNode> getAllNodes() {
        return Collections.unmodifiableCollection(mNodes.values());
    }

    @Override
    @Nullable
    public VisualNode getNode(@NonNull AutofillId id) {
        return mNodes.get(id);
    }

    /** Gets or creates a new visual node with the provided id. */
    @NonNull
    public MutableVisualNode createNode(
            @NonNull AutofillId id,
            @Nullable AutofillId parentId,
            @NonNull VisualPropertySet properties,
            @Nullable String text,
            long timestamp) {
        MutableVisualNode current = mNodes.remove(id);
        if (current == null && mNodes.size() >= MAX_NODES) {
            Slog.w(TAG, "Maximum node limit (" + MAX_NODES + ") reached. Discarding node: " + id);
            return new MutableVisualNode(id, parentId, properties);
        }
        if (current != null) {
            mRootNodes.remove(current);
            AutofillId previousParentId = current.getParentAutofillId();
            if (previousParentId != null) {
                MutableVisualNode previousParent = mNodes.get(previousParentId);
                if (previousParent != null) {
                    previousParent.removeChild(id);
                }
            }
        }
        MutableVisualNode node = new MutableVisualNode(id, parentId, properties);
        if (text != null) {
            node.setText(text, timestamp);
        }
        if (parentId == null) {
            mRootNodes.add(node);
        } else {
            MutableVisualNode parentNode = mNodes.get(parentId);
            if (parentNode != null) {
                int index = -1;
                if (properties.getExtras() != null) {
                    index =
                            properties
                                    .getExtras()
                                    .getInt(
                                        "android.view.ViewStructure.extra.EXTRA_VIEW_NODE_INDEX",
                                            -1);
                }
                parentNode.addChildAtIndex(id, index);
            } else {
                // The child node is added before its parent.
                // Add a placeholder for the parent to hold the child ids.
                MutableVisualNode childIdsHolder =
                        new MutableVisualNode(parentId, null, VisualPropertySet.UNKNOWN_PROPERTIES);
                childIdsHolder.addChild(id);
                mNodes.put(parentId, childIdsHolder);
                mRootNodes.add(childIdsHolder);
            }
        }
        mNodes.put(id, node);
        if (current != null) {
            for (AutofillId childId : current.getChildrenAutofillIds()) {
                node.addChild(childId);
            }
        }
        return node;
    }

    /** Removes a node and all its descendants from the tree. */
    @Nullable
    public MutableVisualNode removeNode(@NonNull AutofillId id) {
        MutableVisualNode current = mNodes.get(id);
        if (current == null) {
            return null;
        }
        AutofillId parentId = current.getParentAutofillId();
        if (parentId != null) {
            MutableVisualNode parentNode = mNodes.get(parentId);
            if (parentNode != null) {
                parentNode.removeChild(id);
            } else {
                Slog.w(TAG, "Parent node not found for node " + id + " with parent id " + parentId);
            }
        } else {
            mRootNodes.remove(current);
        }
        Queue<AutofillId> queue = new ArrayDeque<>();
        queue.offer(id);
        while (!queue.isEmpty()) {
            AutofillId removedId = queue.poll();
            MutableVisualNode removedNode = mNodes.remove(removedId);
            if (removedNode != null) {
                for (AutofillId child : removedNode.getChildrenAutofillIds()) {
                    queue.offer(child);
                }
            }
        }
        return current;
    }

    /** Updates the content (text) of a node. */
    @Nullable
    public MutableVisualNode applyContentUpdate(
            @NonNull AutofillId id, @Nullable String text, long timestamp) {
        MutableVisualNode node = mNodes.get(id);
        if (node == null) {
            return null;
        }
        node.setText(text, timestamp);
        return node;
    }
}
