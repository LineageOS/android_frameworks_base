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

package com.android.server.contentcapture.processing.modules.conversation.state;

import android.annotation.Nullable;
import android.graphics.RectF;
import android.util.Log;
import android.view.autofill.AutofillId;

import com.android.internal.annotations.GuardedBy;
import com.android.server.contentcapture.processing.VisualNode;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Handler for node-specific attribute data. This class provides synchronized methods to interact
 * with data associated with VisualNode objects, stored by node ID. This class is thread-safe.
 */
public final class NodeAttributeStore {
    private static final String TAG = "ccapiNodeAttributeStore";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private final ReentrantReadWriteLock mLock = new ReentrantReadWriteLock();

    @GuardedBy("mLock")
    private final Map<AutofillId, NodeAttributes> mNodeDataMap = new HashMap<>();

    public NodeAttributeStore() {}

  /**
     * Updates the bounding box for the given node. If the resulting NodeAttributes is empty, it's
     * removed.
     */
    public void updateNodeBoundingBox(VisualNode node, @Nullable RectF boundingBox) {
        Objects.requireNonNull(node);
        mLock.writeLock().lock();
        try {
            AutofillId nodeId = node.getAutofillId();
            NodeAttributes nodeAttributes = mNodeDataMap.get(nodeId);

            if (nodeAttributes == null) {
                if (boundingBox != null) {
                    nodeAttributes = new NodeAttributes(boundingBox, null);
                    mNodeDataMap.put(nodeId, nodeAttributes);
                    if (DEBUG) {
                        Log.d(TAG, "updateNodeBoundingBox: New entry for node " + nodeId);
                    }
                }
            } else {
                nodeAttributes.setBoundingBox(boundingBox);
                if (nodeAttributes.isEmpty()) {
                    mNodeDataMap.remove(nodeId);
                    if (DEBUG) {
                        Log.d(TAG, "updateNodeBoundingBox: Removed empty entry for node " + nodeId);
                    }
                } else {
                    if (DEBUG) {
                        Log.d(TAG, "updateNodeBoundingBox: Updated entry for node " + nodeId);
                    }
                }
            }
        } finally {
            mLock.writeLock().unlock();
        }
    }

  /**
     * Updates the view label data for the given node. If the resulting NodeAttributes is
     * empty, it's removed.
     */
    public void updateNodeViewLabelData(VisualNode node, int viewType, boolean isNew) {
        Objects.requireNonNull(node);
        mLock.writeLock().lock();
        try {
            AutofillId nodeId = node.getAutofillId();
            NodeAttributes nodeAttributes = mNodeDataMap.get(nodeId);
            NodeAttributes.ViewLabelData newViewLabelData =
                    new NodeAttributes.ViewLabelData(viewType, isNew);

            if (nodeAttributes == null) {
                nodeAttributes = new NodeAttributes(null, newViewLabelData);
                mNodeDataMap.put(nodeId, nodeAttributes);
                if (DEBUG) {
                    Log.d(TAG, "updateNodeViewLabelData: New entry for node " + nodeId);
                }
            } else {
                nodeAttributes.setViewLabelData(newViewLabelData);
                // nodeAttributes.isEmpty() should not be true here since we just set non-null
                // ViewLabelData
                if (DEBUG) {
                    Log.d(TAG, "updateNodeViewLabelData: Updated entry for node " + nodeId);
                }
            }
        } finally {
            mLock.writeLock().unlock();
        }
    }

  /** Clears all node data. */
    public void clear() {
        mLock.writeLock().lock();
        try {
            if (DEBUG) {
                Log.d(TAG, "clear: Clearing all node data.");
            }
            mNodeDataMap.clear();
        } finally {
            mLock.writeLock().unlock();
        }
    }

  /** Checks if any ViewLabelData is associated with the node. */
    public boolean isViewTypeDataForNodeAvailable(VisualNode node) {
        Objects.requireNonNull(node);
        mLock.readLock().lock();
        try {
            NodeAttributes nodeAttributes = mNodeDataMap.get(node.getAutofillId());
            return nodeAttributes != null && nodeAttributes.viewLabelData() != null;
        } finally {
            mLock.readLock().unlock();
        }
    }

  /** Returns the ViewType for the node, or TYPE_UNKNOWN if not available. */
    public int getNodeViewType(VisualNode node) {
        Objects.requireNonNull(node);
        mLock.readLock().lock();
        try {
            NodeAttributes nodeAttributes = mNodeDataMap.get(node.getAutofillId());
            if (nodeAttributes != null) {
                NodeAttributes.ViewLabelData viewLabelData = nodeAttributes.viewLabelData();
                if (viewLabelData != null) {
                    return viewLabelData.viewType();
                }
            }
            return 0;
        } finally {
            mLock.readLock().unlock();
        }
    }

  /** Checks if the node is marked as new. */
    public boolean isNodeNew(VisualNode node) {
        Objects.requireNonNull(node);
        mLock.readLock().lock();
        try {
            NodeAttributes nodeAttributes = mNodeDataMap.get(node.getAutofillId());
            if (nodeAttributes != null) {
                NodeAttributes.ViewLabelData viewLabelData = nodeAttributes.viewLabelData();
                if (viewLabelData != null) {
                    return viewLabelData.isNew();
                }
            }
            return false;
        } finally {
            mLock.readLock().unlock();
        }
    }

  /** Returns the bounding box for the node, or null if not set. */
    @Nullable
    public RectF getNodeBoundingBox(VisualNode node) {
        Objects.requireNonNull(node);
        mLock.readLock().lock();
        try {
            NodeAttributes nodeAttributes = mNodeDataMap.get(node.getAutofillId());
            return nodeAttributes != null ? nodeAttributes.boundingBox() : null;
        } finally {
            mLock.readLock().unlock();
        }
    }

  /** Clears all data associated with the given node. */
    public void clearNodeData(VisualNode node) {
        Objects.requireNonNull(node);
        mLock.writeLock().lock();
        try {
            if (DEBUG) {
                Log.d(TAG, "clearNodeData: Clearing data for node " + node.getAutofillId());
            }
            mNodeDataMap.remove(node.getAutofillId());
        } finally {
            mLock.writeLock().unlock();
        }
    }
}
