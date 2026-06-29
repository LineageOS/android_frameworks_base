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
package android.view.contentcapture;

import android.annotation.Hide;
import android.annotation.Nullable;
import android.graphics.Rect;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.view.autofill.AutofillId;

import com.android.internal.annotations.VisibleForTesting;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

/**
 * Shared memory buffer manager for UI text, bounds, and hierarchy data,
 * used by both the producer and consumer.
 *
 * <p><b>Memory Architecture: Shared vs Heap</b></p>
 * <ul>
 *   <li><b>Shared Memory:</b> The actual node payloads (bounds, flags, physical parent/child
 *   offsets, text pointers) and lookup tables (NodeOffsetList) are written directly into a
 *   {@link ByteBuffer} mapped via shared memory. This is what the consumer reads. It is completely
 *   lock-free for the consumer.</li>
 *   <li><b>Java Heap:</b> To maintain fast tree modifications without constantly scanning the
 *   shared memory, the producer maintains lookup maps on the heap: {@code mNodeMap}
 *   (AutofillId -> physical offset), {@code mTextNodes}, {@code mChangedNodes}, and
 *   {@code mRootNodes}. These heap structures are never sent to the consumer and are only used
 *   internally to build and update the shared memory buffers.</li>
 * </ul>
 *
 * <p><b>NodeOffsetList Abstraction</b></p>
 * To communicate variable-length lists of nodes (e.g., all text-bearing nodes, changed nodes, and
 * root nodes) to the consumer efficiently without contiguous memory reallocation, we use a custom
 * linked-list abstraction called the {@code NodeOffsetList}.
 * <ul>
 *   <li>The buffer allocates fixed-size chunks (e.g., 512 bytes).</li>
 *   <li>Each chunk has a header: a pointer to the {@code NEXT} chunk, and a local {@code COUNT} of
 *   items in this chunk.</li>
 *   <li>Items are appended to the tail chunk. When a chunk hits its capacity, a new chunk is
 *   allocated, linked to the tail, and appending continues. This provides dynamic arrays within a
 *   bump-allocator memory model.</li>
 * </ul>
 *
 * <p><b>Tree Hierarchy & Parent Updates</b></p>
 * <p>Because View hierarchies update frequently, parent-child relations need careful handling.
 * We distinguish between two scenarios:</p>
 * <ul>
 *   <li>{@link #removeNode}: Calls {@code unlinkNode()}, which physically destroys a node, splices
 *   it out of its parent's sibling chain, and completely orphans all of its children (pushing them
 *   to the root level).</li>
 *   <li>{@code updateParent()}: When a node changes bounds or is re-parented, we only want
 *   to splice it out of its <i>previous</i> parent. We use {@code detachFromParent()}, which leaves
 *   the node's own children intact so the subtree is not destroyed.</li>
 * </ul>
 */
@VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
@Hide
public final class ContentCaptureSingleBuffer {
    private static final String TAG = "CCSingleBuffer";
    private static final boolean DEBUG = false;

    final ByteBuffer mBuffer;
    final long mNativeAddress;

    // Producer only maps
    private final AutofillIdOffsetMap mNodeMap;
    private final SparseBooleanArray mTextNodes;
    private final SparseArray<AutofillId> mChangedNodes;
    private final SparseBooleanArray mRootNodes;
    private final Rect mTempRect = new Rect();

    @VisibleForTesting
    public ContentCaptureSingleBufferMemoryManager mMemoryManager;

    static final int OFF_SELF_ID = 0;
    static final int OFF_SELF_ID_VIRTUAL_ID = 0;
    static final int OFF_SELF_ID_VIEW_ID = 8;
    static final int OFF_SELF_ID_SESSION_ID = 12;

    static final int OFF_PARENT_OFFSET = 16;
    static final int OFF_FIRST_CHILD_OFFSET = 20;
    static final int OFF_NEXT_SIBLING_OFFSET = 24;
    static final int OFF_PREV_SIBLING_OFFSET = 28;
    static final int OFF_TEXT_PTR = 32;
    static final int OFF_CONTENT_DESCRIPTION_PTR = 36;

    static final int OFF_BOUNDS = 40;
    static final int OFF_BOUNDS_LEFT = OFF_BOUNDS + 0;
    static final int OFF_BOUNDS_TOP = OFF_BOUNDS + 4;
    static final int OFF_BOUNDS_RIGHT = OFF_BOUNDS + 8;
    static final int OFF_BOUNDS_BOTTOM = OFF_BOUNDS + 12;

    static final int OFF_FLAGS = 56;
    static final int OFF_ROLE = 60;

    static final int FLAG_SELF_IS_VIRTUAL_LONG = 0x40;
    public static final int FLAG_PLACEHOLDER = 0x100;

    static final int NODE_SIZE = 64;

    /**
     * Size of the reserved metadata header region (in bytes) at the start of
     * the memory arena. This region is used to store offset pointers to
     * various global structures like NodeOffsetLists.
     */
    static final int MISC_HEADER_SIZE = 16;

    static final int TEXT_NODE_OFFSET_LIST_HEAD = 0;
    static final int CHANGES_NODE_OFFSET_LIST_HEAD = 4;
    static final int ROOT_NODE_OFFSET_LIST_HEAD = 8;

    private static final int CHUNK_SIZE_BYTES = 512;
    private static final int CHUNK_HDR_NEXT = 0;
    private static final int CHUNK_HDR_COUNT = 4;
    private static final int CHUNK_HDR_SIZE = 8;

    public static final int CHANGE_INSERTED = 1;
    public static final int CHANGE_REMOVED = 2;
    public static final int CHANGE_BOUNDS = 4;
    public static final int CHANGE_TEXT = 8;
    public static final int CHANGE_CONTENT_DESCRIPTION = 16;
    public static final int CHANGE_ROLE = 32;

    /** Mask containing all transient change flags that should be cleared at the end of a frame. */
    private static final int TRANSIENT_FLAGS_MASK = CHANGE_INSERTED | CHANGE_REMOVED | CHANGE_BOUNDS
            | CHANGE_TEXT | CHANGE_CONTENT_DESCRIPTION | CHANGE_ROLE;

    /**
     * Whether there was any call up updateText or updateContentDescription in this frame. This is
     * an optimization flag for end of frame index generation.
     */
    private boolean mTextDirty = false;
    private boolean mRootDirty = false;

    /**
     * Creates a new frame buffer.
     *
     * @param buffer       The underlying shared memory buffer.
     * @param nodeMap      Map of AutofillIds to their offsets in the buffer (producer only).
     * @param textNodes    Set of node offsets that have text (producer only).
     * @param changedNodes Map of node offsets to AutofillIds that have changes (producer only).
     * @param rootNodes    Set of node offsets that are currently root nodes (producer only).
     * @param initialize   True to initialize the buffer state.
     */
    public ContentCaptureSingleBuffer(ByteBuffer buffer, long nativeAddress,
            AutofillIdOffsetMap nodeMap, SparseBooleanArray textNodes,
            SparseArray<AutofillId> changedNodes, SparseBooleanArray rootNodes,
            boolean initialize) {
        if (!buffer.isDirect()) {
            throw new IllegalArgumentException("Buffer must be direct.");
        }
        this.mBuffer = buffer.order(ByteOrder.nativeOrder());
        this.mNativeAddress = nativeAddress;
        this.mNodeMap = nodeMap;
        this.mTextNodes = textNodes;
        this.mChangedNodes = changedNodes;
        this.mRootNodes = rootNodes;

        if (initialize && nodeMap != null) {
            mMemoryManager = new ContentCaptureSingleBufferMemoryManager(
                    mBuffer, MISC_HEADER_SIZE, NODE_SIZE);
            mBuffer.putInt(getMiscHeaderOffset() + TEXT_NODE_OFFSET_LIST_HEAD, 0);
            mBuffer.putInt(getMiscHeaderOffset() + CHANGES_NODE_OFFSET_LIST_HEAD, 0);
            mBuffer.putInt(getMiscHeaderOffset() + ROOT_NODE_OFFSET_LIST_HEAD, 0);
        }
    }

    /**
     * @return The underlying shared memory buffer.
     */
    @VisibleForTesting
    public ByteBuffer getBuffer() {
        return mBuffer;
    }

    /**
     * @return The offset in the buffer where miscellaneous headers (like NodeOffsetList heads)
     *         start.
     */
    private int getMiscHeaderOffset() {
        return ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE;
    }

    /**
     * Returns the total amount of memory currently used in the shared buffer.
     */
    int getUsedSize() {
        return mBuffer.getInt(ContentCaptureSingleBufferMemoryManager.HEADER_ARENA_TOP);
    }

    /**
     * Prepares the buffer for a new frame by processing orphan nodes and clearing transient flags.
     */
    public void startFrame() {
        Objects.requireNonNull(mNodeMap, "Cannot mutate buffer in consumer mode");
        mTextDirty = false;
        mRootDirty = false;

        // Process changes from the previous frame
        for (int i = 0; i < mChangedNodes.size(); i++) {
            int nodeOffset = mChangedNodes.keyAt(i);
            int flags = mBuffer.getInt(nodeOffset + OFF_FLAGS);

            if ((flags & CHANGE_REMOVED) != 0) {
                // Explicitly removed nodes are cleared immediately after the frame
                mNodeMap.remove(mChangedNodes.valueAt(i));
                freeNode(nodeOffset);
            } else {
                // Naturalize the node: clear transient flags (INSERTED, TEXT, BOUNDS)
                // so they don't appear as new changes in the next frame.
                mBuffer.putInt(nodeOffset + OFF_FLAGS, flags & ~TRANSIENT_FLAGS_MASK);
            }
        }

        mChangedNodes.clear();
        commit();
    }

    /**
     * Frees a node at a given offset.
     *
     * @param nodeOffset Start address of the node in the buffer.
     */
    private void freeNode(int nodeOffset) {
        int textPtr = mBuffer.getInt(nodeOffset + OFF_TEXT_PTR);
        int cdPtr = mBuffer.getInt(nodeOffset + OFF_CONTENT_DESCRIPTION_PTR);

        if (textPtr != 0) {
            mMemoryManager.free(textPtr);
        }

        if (cdPtr != 0) {
            mMemoryManager.free(cdPtr);
        }

        if (textPtr != 0 || cdPtr != 0) {
            mTextNodes.delete(nodeOffset);
            mTextDirty = true;
        }

        deleteRootNode(nodeOffset);
        mMemoryManager.free(nodeOffset);
    }

    /**
     * Retrieves the offset of the node with the specified {@link AutofillId} if it is in the active
     * map and has not been marked as removed in the current frame.
     *
     * @param id The {@link AutofillId} of the node.
     * @return The integer offset of the node, or -1 if the node is unknown or marked as removed.
     */
    private int getNodeOffsetIfNotRemoved(AutofillId id) {
        int offset = mNodeMap.get(id);
        if (offset != -1) {
            // Check whether it was marked for removal.
            int flags = mBuffer.getInt(offset + OFF_FLAGS);
            if ((flags & CHANGE_REMOVED) == 0) {
                return offset;
            }
        }
        return -1;
    }

    /**
     * Stitches a child node to a parent node by establishing parent/child pointers.
     *
     * <p>This updates the child's {@code OFF_PARENT_OFFSET} pointer to point to the parent,
     * and appends the child to the parent's sibling chain (either setting it as the parent's
     * first child or traversing to the end of the sibling list and appending it there).</p>
     *
     * @param parentOffset The offset of the parent node.
     * @param childOffset  The offset of the child node.
     */
    private void addChild(int parentOffset, int childOffset) {
        deleteRootNode(childOffset);
        mBuffer.putInt(childOffset + OFF_PARENT_OFFSET, parentOffset);
        mBuffer.putInt(childOffset + OFF_NEXT_SIBLING_OFFSET, 0);

        int firstChild = mBuffer.getInt(parentOffset + OFF_FIRST_CHILD_OFFSET);
        if (firstChild == 0) {
            mBuffer.putInt(parentOffset + OFF_FIRST_CHILD_OFFSET, childOffset);
            mBuffer.putInt(childOffset + OFF_PREV_SIBLING_OFFSET, childOffset);
        } else {
            int lastChild = mBuffer.getInt(firstChild + OFF_PREV_SIBLING_OFFSET);
            mBuffer.putInt(lastChild + OFF_NEXT_SIBLING_OFFSET, childOffset);
            mBuffer.putInt(childOffset + OFF_PREV_SIBLING_OFFSET, lastChild);
            mBuffer.putInt(firstChild + OFF_PREV_SIBLING_OFFSET, childOffset);
        }
    }

    /**
     * Detaches a node from its parent's child list/sibling chain, and isolates its children.
     *
     * <p>This method performs tree layout unlinking in three steps:</p>
     * <ol>
     *   <li>Removes this node from its parent's first child slot or traverses its parent's sibling
     *       chain to splice it out.</li>
     *   <li>Clears the parent pointer of all its direct children (setting their
     *       {@code OFF_PARENT_OFFSET} to 0).</li>
     *   <li>Clears its own parent, first child, and next sibling offsets.</li>
     * </ol>
     *
     * @param nodeOffset The offset of the node to unlink.
     */
    private void detachFromParent(int nodeOffset) {
        int parentOffset = mBuffer.getInt(nodeOffset + OFF_PARENT_OFFSET);
        int prevSibling = mBuffer.getInt(nodeOffset + OFF_PREV_SIBLING_OFFSET);
        int nextSibling = mBuffer.getInt(nodeOffset + OFF_NEXT_SIBLING_OFFSET);

        deleteRootNode(nodeOffset);

        if (parentOffset != 0) {
            int firstChild = mBuffer.getInt(parentOffset + OFF_FIRST_CHILD_OFFSET);
            if (firstChild == nodeOffset) {
                if (nextSibling == 0) {
                    mBuffer.putInt(parentOffset + OFF_FIRST_CHILD_OFFSET, 0);
                } else {
                    mBuffer.putInt(parentOffset + OFF_FIRST_CHILD_OFFSET, nextSibling);
                    mBuffer.putInt(nextSibling + OFF_PREV_SIBLING_OFFSET, prevSibling);
                }
            } else {
                mBuffer.putInt(prevSibling + OFF_NEXT_SIBLING_OFFSET, nextSibling);
                if (nextSibling != 0) {
                    mBuffer.putInt(nextSibling + OFF_PREV_SIBLING_OFFSET, prevSibling);
                } else {
                    mBuffer.putInt(firstChild + OFF_PREV_SIBLING_OFFSET, prevSibling);
                }
            }
        }

        mBuffer.putInt(nodeOffset + OFF_PARENT_OFFSET, 0);
        mBuffer.putInt(nodeOffset + OFF_NEXT_SIBLING_OFFSET, 0);
        mBuffer.putInt(nodeOffset + OFF_PREV_SIBLING_OFFSET, 0);
    }

    /**
     * Fully unlinks a node from the hierarchy: removes it from its parent's sibling chain,
     * clears its parent pointer from all its children, and clears its own tree pointers.
     *
     * @param nodeOffset The offset of the node to unlink.
     */
    private void unlinkNode(int nodeOffset) {
        // 1. Detach from parent (removes from parent sibling chain and sets parent pointer to 0)
        detachFromParent(nodeOffset);

        // 2. Remove as parent from its own children (orphan them, making them roots)
        int child = mBuffer.getInt(nodeOffset + OFF_FIRST_CHILD_OFFSET);
        while (child != 0) {
            mBuffer.putInt(child + OFF_PARENT_OFFSET, 0);
            if ((mBuffer.getInt(child + OFF_FLAGS) & FLAG_PLACEHOLDER) == 0) {
                putRootNode(child);
            }
            int next = mBuffer.getInt(child + OFF_NEXT_SIBLING_OFFSET);
            mBuffer.putInt(child + OFF_PREV_SIBLING_OFFSET, 0);
            mBuffer.putInt(child + OFF_NEXT_SIBLING_OFFSET, 0);
            child = next;
        }

        // 3. Clear first child offset on the node itself
        mBuffer.putInt(nodeOffset + OFF_FIRST_CHILD_OFFSET, 0);
    }

    /**
     * Allocates a new node block in the shared memory arena and registers its key mapping,
     * or revives it if the node already exists but was marked as removed.
     *
     * <p>For a new node, this allocates the memory block, zeros out all data/pointer fields,
     * sets its flags to {@code CHANGE_INSERTED}, registers the ID-to-offset mapping, and
     * writes its {@link AutofillId} structure to the node's self ID slot.</p>
     *
     * @param id The {@link AutofillId} of the node to allocate.
     * @return The offset of the allocated or revived node.
     * @throws ContentCaptureOutOfMemory if the shared memory block is full.
     */
    private int allocateAndRegisterNode(AutofillId id) {
        int existingOffset = mNodeMap.get(id);
        if (existingOffset != -1) {
            int flags = mBuffer.getInt(existingOffset + OFF_FLAGS);
            if ((flags & CHANGE_REMOVED) != 0) {
                // Revive node
                flags &= ~CHANGE_REMOVED;
                mBuffer.putInt(existingOffset + OFF_FLAGS, flags);
                mChangedNodes.put(existingOffset, id);
            }
            return existingOffset;
        }

        int nodeOffset = mMemoryManager.allocateNode();
        if (nodeOffset == 0) {
            throw new ContentCaptureOutOfMemory("Failed to allocate node in shared memory");
        }

        // Zero out all fields first (to clean up old garbage/padding in the node block)
        mBuffer.putInt(nodeOffset + OFF_PARENT_OFFSET, 0);
        mBuffer.putInt(nodeOffset + OFF_FIRST_CHILD_OFFSET, 0);
        mBuffer.putInt(nodeOffset + OFF_NEXT_SIBLING_OFFSET, 0);
        mBuffer.putInt(nodeOffset + OFF_PREV_SIBLING_OFFSET, 0);
        mBuffer.putInt(nodeOffset + OFF_TEXT_PTR, 0);
        mBuffer.putInt(nodeOffset + OFF_CONTENT_DESCRIPTION_PTR, 0);
        mBuffer.putLong(nodeOffset + OFF_BOUNDS, 0L);
        mBuffer.putLong(nodeOffset + OFF_BOUNDS + 8, 0L);
        mBuffer.putInt(nodeOffset + OFF_ROLE, 0);

        mBuffer.putInt(nodeOffset + OFF_FLAGS, CHANGE_INSERTED);
        mNodeMap.put(id, nodeOffset);
        mChangedNodes.put(nodeOffset, id);

        writeAutofillId(mBuffer, nodeOffset, id);
        return nodeOffset;
    }

    /**
     * Appears a node if it doesn't exist, and/or updates its properties if provided.
     * If the parent node does not exist, it is created as a placeholder node.
     *
     * @param id         The unique {@link AutofillId} of the node.
     * @param properties The optional properties to apply.
     */
    public void nodeAppearedOrChanged(AutofillId id,
            @Nullable ContentCaptureNodeProperties properties) {
        Objects.requireNonNull(mNodeMap, "Cannot mutate buffer in consumer mode");

        int nodeOffset = allocateAndRegisterNode(id);

        int flags = mBuffer.getInt(nodeOffset + OFF_FLAGS);
        if ((flags & FLAG_PLACEHOLDER) != 0) {
            // Clear placeholder flag
            flags &= ~FLAG_PLACEHOLDER;
            mBuffer.putInt(nodeOffset + OFF_FLAGS, flags);
        }

        if (properties != null) {
            if (properties.hasText()) {
                updateText(id, nodeOffset, properties.getText());
            }
            if (properties.hasContentDescription()) {
                updateContentDescription(id, nodeOffset,
                        properties.getContentDescription());
            }
            if (properties.hasBounds()) {
                properties.getBounds(mTempRect);
                updateBounds(id, nodeOffset,
                        mTempRect.left, mTempRect.top, mTempRect.right, mTempRect.bottom);
            }

            if (properties.hasParentId()) {
                AutofillId parentId = properties.getParentId();
                if (parentId == null || parentId.equals(AutofillId.NO_AUTOFILL_ID)) {
                    updateParent(nodeOffset, null);
                } else {
                    int parentOffset = getNodeOffsetIfNotRemoved(parentId);
                    boolean parentExists = parentOffset != -1;

                    if (!parentExists) {
                        parentOffset = allocateAndRegisterNode(parentId);
                        int pFlags = mBuffer.getInt(parentOffset + OFF_FLAGS);
                        pFlags |= FLAG_PLACEHOLDER;
                        mBuffer.putInt(parentOffset + OFF_FLAGS, pFlags);
                    }

                    updateParent(nodeOffset, parentId);
                }
            }
        }

        if (mBuffer.getInt(nodeOffset + OFF_PARENT_OFFSET) == 0) {
            putRootNode(nodeOffset);
        }
    }

    /**
     * Internal implementation of text update.
     *
     * @param id         The ID of the node.
     * @param nodeOffset The physical offset of the node.
     * @param text       The new text.
     */
    private void updateText(AutofillId id, int nodeOffset, CharSequence text) {
        updateStringProperty(id, nodeOffset, text, OFF_TEXT_PTR, CHANGE_TEXT,
                "Failed to allocate string for text in shared memory");
    }

    /**
     * Internal implementation of content description update.
     *
     * @param id                 The ID of the node.
     * @param nodeOffset         The physical offset of the node.
     * @param contentDescription The new content description.
     */
    private void updateContentDescription(AutofillId id, int nodeOffset,
            CharSequence contentDescription) {
        updateStringProperty(id, nodeOffset, contentDescription,
                OFF_CONTENT_DESCRIPTION_PTR, CHANGE_CONTENT_DESCRIPTION,
                "Failed to allocate string for content description in shared memory");
    }

    /**
     * Updates a string property of a node (like text or content description).
     *
     * @param id         The ID of the node.
     * @param nodeOffset The physical offset of the node.
     * @param text       The new string value.
     * @param ptrOffset  The offset within the node where the string pointer should be written.
     * @param changeFlag The flag indicating what property changed.
     * @param errorMsg   The message to throw if allocation fails.
     */
    private void updateStringProperty(AutofillId id, int nodeOffset, CharSequence text,
            int ptrOffset, int changeFlag, String errorMsg) {
        int oldPtr = mBuffer.getInt(nodeOffset + ptrOffset);
        int newPtr = 0;

        if (text != null && !text.isEmpty()) {
            int len = text.length();
            int sizeBytes = len * 2;
            newPtr = mMemoryManager.allocateString(sizeBytes);
            if (newPtr == 0) throw new ContentCaptureOutOfMemory(errorMsg);

            if (oldPtr != 0) mMemoryManager.free(oldPtr);
            ContentCaptureNativeHelpers.nativeWriteCharsToBuffer(
                    mNativeAddress, newPtr + 4, mBuffer.capacity(), text.toString(), len);
        } else if (oldPtr != 0) {
            mMemoryManager.free(oldPtr);
        }

        mBuffer.putInt(nodeOffset + ptrOffset, newPtr);

        int textPtr = mBuffer.getInt(nodeOffset + OFF_TEXT_PTR);
        int cdPtr = mBuffer.getInt(nodeOffset + OFF_CONTENT_DESCRIPTION_PTR);
        if (textPtr != 0 || cdPtr != 0) {
            mTextNodes.put(nodeOffset, true);
        } else {
            mTextNodes.delete(nodeOffset);
        }

        mTextDirty = true;
        mBuffer.putInt(nodeOffset + OFF_FLAGS, mBuffer.getInt(nodeOffset + OFF_FLAGS) | changeFlag);
        mChangedNodes.put(nodeOffset, id);
    }

    /**
     * Internal implementation of bounds update.
     *
     * @param id         The ID of the node.
     * @param nodeOffset The physical offset of the node.
     * @param l          Left bound.
     * @param t          Top bound.
     * @param r          Right bound.
     * @param b          Bottom bound.
     */
    private void updateBounds(AutofillId id, int nodeOffset, int l, int t, int r, int b) {
        mBuffer.putInt(nodeOffset + OFF_BOUNDS_LEFT, l);
        mBuffer.putInt(nodeOffset + OFF_BOUNDS_TOP, t);
        mBuffer.putInt(nodeOffset + OFF_BOUNDS_RIGHT, r);
        mBuffer.putInt(nodeOffset + OFF_BOUNDS_BOTTOM, b);

        int currentFlags = mBuffer.getInt(nodeOffset + OFF_FLAGS);
        mBuffer.putInt(nodeOffset + OFF_FLAGS, currentFlags | CHANGE_BOUNDS);
        mChangedNodes.put(nodeOffset, id);
    }

    /**
     * Internal implementation of parent update.
     *
     * @param nodeOffset The physical offset of the node.
     * @param parentId   The new parent ID.
     */
    private void updateParent(int nodeOffset, @Nullable AutofillId parentId) {
        int targetParentOffset = 0;
        if (parentId != null) {
            targetParentOffset = getNodeOffsetIfNotRemoved(parentId);
            if (targetParentOffset == -1) {
                targetParentOffset = 0;
            }
        }

        int currentParentOffset = mBuffer.getInt(nodeOffset + OFF_PARENT_OFFSET);

        if (currentParentOffset == targetParentOffset) {
            if (targetParentOffset == 0
                    && (mBuffer.getInt(nodeOffset + OFF_FLAGS) & FLAG_PLACEHOLDER) == 0) {
                putRootNode(nodeOffset);
            }
            return;
        }

        detachFromParent(nodeOffset);

        if (targetParentOffset != 0) {
            addChild(targetParentOffset, nodeOffset);
        } else if ((mBuffer.getInt(nodeOffset + OFF_FLAGS) & FLAG_PLACEHOLDER) == 0) {
            putRootNode(nodeOffset);
        }
    }

    /**
     * Marks a node for removal from the buffer. If the node doesn't exist, or is already marked for
     * removal, this function returns false.
     *
     * @param id The ID of the node to remove.
     * @return true if the node was successfully marked for removal.
     */
    public boolean removeNode(AutofillId id) {
        Objects.requireNonNull(mNodeMap, "Cannot mutate buffer in consumer mode");
        // not using getOffsetIfNotRemoved because flags will be evaluated anyway.
        int nodeOffset = mNodeMap.get(id);
        if (nodeOffset == -1) return false;

        // Check ChangeMap
        int currentFlags = mBuffer.getInt(nodeOffset + OFF_FLAGS);
        if ((currentFlags & CHANGE_REMOVED) != 0) {
            return false; // Already removed in this frame
        }

        unlinkNode(nodeOffset);

        if ((currentFlags & CHANGE_INSERTED) != 0) {
            // was inserted in this frame, we should fully remove it so it doesn't show as either
            // inserted or removed.
            freeNode(nodeOffset);
            mNodeMap.remove(id);
            mChangedNodes.remove(nodeOffset);
            return true;
        }

        mBuffer.putInt(nodeOffset + OFF_FLAGS, currentFlags | CHANGE_REMOVED);
        mChangedNodes.put(nodeOffset, id);

        return true;
    }


    /**
     * Flushes the state of the frame into chunked offset lists in the buffer, creating
     * lookup tables for text nodes, root nodes, and transient changed nodes. This allows
     * the consumer to fast-path its queries without needing to traverse the entire node tree.
     */
    public void generateLookupTables() {
        // Write text nodes index list
        if (mTextDirty) {
            flushOffsetList(getMiscHeaderOffset() + TEXT_NODE_OFFSET_LIST_HEAD, mTextNodes);
        }

        // Write root nodes index list
        if (mRootDirty) {
            flushOffsetList(getMiscHeaderOffset() + ROOT_NODE_OFFSET_LIST_HEAD, mRootNodes);
        }

        // Write changed nodes index list
        int changesHeadOffset = getMiscHeaderOffset() + CHANGES_NODE_OFFSET_LIST_HEAD;
        resetChunkList(changesHeadOffset);
        int tail = mBuffer.getInt(changesHeadOffset);
        int activeCount = 0;
        for (int i = 0; i < mChangedNodes.size(); i++) {
            int nodeOffset = mChangedNodes.keyAt(i);
            int flags = mBuffer.getInt(nodeOffset + OFF_FLAGS);
            if (flags == 0) continue;

            tail = addToNodeOffsetList(changesHeadOffset, tail, activeCount, nodeOffset);
            activeCount++;
        }
        if (tail != 0) {
            int entriesPerChunk = (CHUNK_SIZE_BYTES - CHUNK_HDR_SIZE) / 4;
            // Calculate how many elements were written to the last (tail) chunk.
            int rem = activeCount % entriesPerChunk;
            // If the remainder is 0 and we've written elements, it means the last chunk was
            // fully populated to its capacity. Otherwise, it holds the remainder.
            int count = (rem == 0 && activeCount > 0) ? entriesPerChunk : rem;
            mBuffer.putInt(tail + CHUNK_HDR_COUNT, count);
        }
    }

    /**
     * Flushes a set of node offsets into a custom chunked linked list in shared memory.
     *
     * @param headOffset The physical offset pointing to the first chunk of the list.
     * @param nodes      The set of node offsets to write into the list.
     */
    private void flushOffsetList(int headOffset, SparseBooleanArray nodes) {
        resetChunkList(headOffset);
        int tail = mBuffer.getInt(headOffset);
        final int entriesPerChunk = (CHUNK_SIZE_BYTES - CHUNK_HDR_SIZE) / 4;
        int activeCount = 0;

        for (int i = 0; i < nodes.size(); i++) {
            int nodeOffset = nodes.keyAt(i);
            tail = addToNodeOffsetList(headOffset, tail, activeCount, nodeOffset);
            activeCount++;
        }

        if (tail != 0) {
            // Calculate how many elements were written to the last (tail) chunk.
            int rem = activeCount % entriesPerChunk;
            // If the remainder is 0 and we've written elements, it means the last chunk was
            // fully populated to its capacity. Otherwise, it holds the remainder.
            int count = (rem == 0 && activeCount > 0) ? entriesPerChunk : rem;
            mBuffer.putInt(tail + CHUNK_HDR_COUNT, count);
        }
    }

    /**
     * Appends an item to a custom chunked linked list ("NodeOffsetList") in shared memory.
     *
     * To support dynamically sized lists (e.g. text nodes, changed nodes) without expensive
     * continuous memory re-allocations, we store lists as a linked list of fixed-size chunks.
     * Each chunk contains a header and an array of items.
     *
     * When appending an item:
     * 1. If the list is empty (`tailOffset == 0`), a new chunk is allocated.
     * 2. If the current chunk is full (i.e. `indexInChunk` is a multiple of `entriesPerChunk`),
     *    we move to the next chunk. If the next chunk doesn't exist, we allocate it. If it
     *    already exists (because we reuse chunks frame-over-frame), we simply reset its count.
     * 3. We compute the physical address of the item slot using `stride`, and write the data.
     *
     * @param headOffset Physical offset pointing to the first chunk of the list.
     * @param tailOffset Physical offset of the current chunk we are writing to.
     * @param itemIndex  The logical index of the item being inserted into the list.
     * @return The physical offset of the chunk we wrote to (which becomes the new `tailOffset`).
     */
    private int addToNodeOffsetList(
            int headOffset, int tailOffset, int itemIndex, int value) {
        int tail = tailOffset;
        int entriesPerChunk = (CHUNK_SIZE_BYTES - CHUNK_HDR_SIZE) / 4;
        int indexInChunk = itemIndex % entriesPerChunk;

        if (tail == 0) {
            tail = mMemoryManager.allocateBlob(CHUNK_SIZE_BYTES);
            if (tail == 0) {
                throw new ContentCaptureOutOfMemory("Failed to allocate chunk");
            }
            mBuffer.putInt(headOffset, tail);
            mBuffer.putInt(tail + CHUNK_HDR_NEXT, 0);
            mBuffer.putInt(tail + CHUNK_HDR_COUNT, 0);
        } else if (itemIndex > 0 && indexInChunk == 0) {
            mBuffer.putInt(tail + CHUNK_HDR_COUNT, entriesPerChunk);
            int nextChunk = mBuffer.getInt(tail + CHUNK_HDR_NEXT);
            if (nextChunk == 0) {
                nextChunk = mMemoryManager.allocateBlob(CHUNK_SIZE_BYTES);
                if (nextChunk == 0) {
                    throw new ContentCaptureOutOfMemory("Failed to allocate new chunk");
                }
                mBuffer.putInt(nextChunk + CHUNK_HDR_NEXT, 0);
                mBuffer.putInt(nextChunk + CHUNK_HDR_COUNT, 0);
                mBuffer.putInt(tail + CHUNK_HDR_NEXT, nextChunk);
            } else {
                mBuffer.putInt(nextChunk + CHUNK_HDR_COUNT, 0);
            }
            tail = nextChunk;
        }

        int entryOffset = tail + CHUNK_HDR_SIZE + (indexInChunk * 4);
        mBuffer.putInt(entryOffset, value);
        return tail;
    }

    /**
     * Resets a node offset list by setting the count of all its chunks to 0.
     *
     * @param headOffset Physical offset pointing to the first chunk of the list.
     */
    private void resetChunkList(int headOffset) {
        int head = mBuffer.getInt(headOffset);
        if (head == 0) return;

        int next = head;
        while (next != 0) {
            mBuffer.putInt(next + CHUNK_HDR_COUNT, 0);
            next = mBuffer.getInt(next + CHUNK_HDR_NEXT);
        }
    }

    /**
     * Serializes an {@link AutofillId} into the provided buffer for a specific node.
     *
     * @param buffer     The buffer to write to.
     * @param nodeOffset The start offset of the node containing the ID.
     * @param id         The AutofillId to serialize.
     */
    public static void writeAutofillId(ByteBuffer buffer, int nodeOffset, AutofillId id) {
        int flagsOffset = nodeOffset + OFF_FLAGS;
        int flags = buffer.getInt(flagsOffset);

        if (id == null) {
            buffer.putLong(nodeOffset + OFF_SELF_ID, 0L);
            buffer.putLong(nodeOffset + OFF_SELF_ID + 8, 0L);
            // Clear the flag bit
            flags &= ~FLAG_SELF_IS_VIRTUAL_LONG;
        } else {
            buffer.putInt(nodeOffset + OFF_SELF_ID_VIEW_ID, id.getViewId());
            long virtualId;
            boolean isLong = false;

            if (id.isVirtualLong()) {
                virtualId = id.getVirtualChildLongId();
                isLong = true;
            } else if (id.isVirtualInt()) {
                virtualId = ((long) id.getVirtualChildIntId()) & 0xFFFFFFFFL;
            } else {
                virtualId = -1L; // Non-virtual
            }

            buffer.putLong(nodeOffset + OFF_SELF_ID_VIRTUAL_ID, virtualId);
            buffer.putInt(nodeOffset + OFF_SELF_ID_SESSION_ID, id.getSessionId());

            // Update the flag bit to distinguish Int vs Long when reading back small values
            if (isLong) {
                flags |= FLAG_SELF_IS_VIRTUAL_LONG;
            } else {
                flags &= ~FLAG_SELF_IS_VIRTUAL_LONG;
            }
        }
        buffer.putInt(flagsOffset, flags);
    }

    /**
     * Deserializes an {@link AutofillId} from the provided buffer for a specific node.
     *
     * @param buffer     The buffer to read from.
     * @param nodeOffset The start offset of the node containing the ID.
     * @return The deserialized AutofillId, or null if none was stored.
     */
    public static AutofillId readAutofillId(ByteBuffer buffer, int nodeOffset) {

        int flags = buffer.getInt(nodeOffset + OFF_FLAGS);
        boolean isLong = (flags & FLAG_SELF_IS_VIRTUAL_LONG) != 0;

        int viewId = buffer.getInt(nodeOffset + OFF_SELF_ID_VIEW_ID);
        long virtualId = buffer.getLong(nodeOffset + OFF_SELF_ID_VIRTUAL_ID);
        int sessionId = buffer.getInt(nodeOffset + OFF_SELF_ID_SESSION_ID);

        if (viewId == 0 && virtualId == 0 && sessionId == 0) return null;

        if (virtualId == -1L) {
            AutofillId id = new AutofillId(viewId);
            if (sessionId != 0) id.setSessionId(sessionId);
            return id;
        } else {
            if (isLong) {
                return new AutofillId(new AutofillId(viewId), virtualId, sessionId);
            } else {
                return new AutofillId(new AutofillId(viewId), (int) virtualId, sessionId);
            }
        }
    }

    /**
     * Commits the current state of the buffer (persists arena top).
     */
    public void commit() {
        if (mMemoryManager != null) mMemoryManager.commit();
    }

    /**
     * Copies the heap state and data from another buffer section.
     *
     * @param source The source buffer section to copy from.
     */
    public void copyStateFrom(ContentCaptureSingleBuffer source) {
        ContentCaptureNativeHelpers.memcpy(mNativeAddress, mBuffer.capacity(),
                source.mNativeAddress, source.mBuffer.capacity(), source.getUsedSize());

        if (mMemoryManager != null && source.mMemoryManager != null) {
            mMemoryManager.copyHeapStateFrom(source.mMemoryManager);
        }
    }

    /**
     * Moves the buffer state to a new ByteBuffer slice.
     *
     * @param newBufferSlice   The new buffer slice.
     * @param newNativeAddress The native address of the new buffer.
     * @return A new ContentCaptureSingleBuffer instance.
     */
    public ContentCaptureSingleBuffer moveTo(ByteBuffer newBufferSlice, long newNativeAddress) {
        ContentCaptureSingleBuffer newBuffer = new ContentCaptureSingleBuffer(
                newBufferSlice, newNativeAddress, mNodeMap, mTextNodes, mChangedNodes, mRootNodes,
                false);

        if (this.mMemoryManager != null) {
            newBuffer.mMemoryManager = this.mMemoryManager.moveTo(newBufferSlice);
        } else {
            ContentCaptureNativeHelpers.memcpy(newNativeAddress, newBufferSlice.capacity(),
                    mNativeAddress, mBuffer.capacity(), getUsedSize());
        }
        newBuffer.mTextDirty = this.mTextDirty;
        newBuffer.mRootDirty = this.mRootDirty;
        return newBuffer;
    }

    private void putRootNode(int nodeOffset) {
        if (!mRootNodes.get(nodeOffset)) {
            mRootNodes.put(nodeOffset, true);
            mRootDirty = true;
        }
    }

    private void deleteRootNode(int nodeOffset) {
        if (mRootNodes.get(nodeOffset)) {
            mRootNodes.delete(nodeOffset);
            mRootDirty = true;
        }
    }

    @Hide
    public static final class ContentCaptureOutOfMemory extends RuntimeException {
        /**
         * @param message The exception message.
         */
        public ContentCaptureOutOfMemory(String message) {
            super(message);
        }
    }
}
