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

import static android.view.contentcapture.flags.Flags.FLAG_CCAPI_NEXT_ENABLED;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.annotation.TestApi;
import android.graphics.Rect;
import android.view.autofill.AutofillId;

import com.android.internal.annotations.VisibleForTesting;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.nio.ByteBuffer;

/**
 * A captured frame of the Content Capture node tree.
 *
 * <p>This class provides structured, low-latency access to the node hierarchy and changes
 * recorded within a frame. It serves as the container for traversing the frame's nodes using
 * {@link Cursor}.
 *
 * <p>Depending on how a {@code ContentCaptureFrame} is backed, it exists in one of two classes:
 * <ul>
 *   <li>{@link SharedContentCaptureFrame}: Backed by shared memory double-buffer, holds a system
 *       read lock. Must be closed to release resources and prevent skipped frames.</li>
 *   <li>{@link LocalContentCaptureFrame}: A standalone, lock-free local copy backed by a direct
 *       {@link ByteBuffer} in the service process.</li>
 * </ul>
 *
 * <p><b>Thread Safety:</b>
 * <ul>
 *   <li>Instances of this class and their associated {@link Cursor}s are
 *       <b>not thread-safe</b>. They must be used entirely on the single thread that created them.
 *   </li>
 * </ul>
 */
@FlaggedApi(FLAG_CCAPI_NEXT_ENABLED)
@SystemApi
public abstract class ContentCaptureFrame {

    /**
     * The internal single-buffer wrapper around the direct memory space.
     */
    final ContentCaptureSingleBuffer mSingleBuffer;

    /**
     * The cached frame version.
     */
    final int mVersion;

    /**
     * Hidden constructor to prevent subclassing.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    @Hide
    public ContentCaptureFrame(@NonNull ContentCaptureSingleBuffer singleBuffer, int version) {
        this.mSingleBuffer = singleBuffer;
        this.mVersion = version;
    }

    /**
     * Returns the generation version of the data being read.
     * This version is cached upon opening the window and is guaranteed not to change
     * during the lifecycle of this frame.
     *
     * @return the generation version.
     */
    public final int getVersion() {
        return mVersion;
    }

    /**
     * Retrieves the total number of items within the Root Node List.
     *
     * <p>The Root Node List contains physical offsets pointing to nodes that have no parent.
     * These represent the entry points of the view hierarchies captured in this frame (for
     * example, the main activity window, a status bar window, or a dialog window).
     *
     * <p>These offsets can be used with a {@link Cursor} to initiate a
     * hierarchical tree traversal, starting from each root node.
     *
     * @return the number of root nodes in this frame.
     */
    public int getRootNodeListSize() {
        checkIsActive();
        return getCountFromNodeOffsetList(
                mSingleBuffer.getMiscHeaderOffset()
                        + ContentCaptureSingleBuffer.ROOT_NODE_OFFSET_LIST_HEAD);
    }

    /**
     * Retrieves the physical buffer offset pointing to the root node at the specified index.
     *
     * @param index the index of the root node item to retrieve.
     * @return the physical buffer offset.
     * @see #getRootNodeListSize()
     */
    public int getRootNodeListItemOffset(int index) {
        checkIsActive();
        return getOffsetFromNodeOffsetList(
                mSingleBuffer.getMiscHeaderOffset()
                        + ContentCaptureSingleBuffer.ROOT_NODE_OFFSET_LIST_HEAD, index);
    }

    /**
     * Retrieves the total number of items within the Text Node List.
     *
     * <p>The Text Node List acts as a flat pre-computed index containing offsets of all nodes
     * that contain text content. This allows the consumer to iterate directly over text nodes
     * (e.g. for translation or screen reading) without traversing non-text parent containers.
     *
     * @return the number of text nodes in this frame.
     */
    public int getTextNodeListSize() {
        checkIsActive();
        return getCountFromNodeOffsetList(
                mSingleBuffer.getMiscHeaderOffset()
                        + ContentCaptureSingleBuffer.TEXT_NODE_OFFSET_LIST_HEAD);
    }

    /**
     * Retrieves the physical node offset pointing to the text node at the specified index.
     *
     * @param index the index of the text node item to retrieve.
     * @return the physical buffer offset.
     * @see #getTextNodeListSize()
     */
    public int getTextNodeListItemOffset(int index) {
        checkIsActive();
        return getOffsetFromNodeOffsetList(
                mSingleBuffer.getMiscHeaderOffset()
                        + ContentCaptureSingleBuffer.TEXT_NODE_OFFSET_LIST_HEAD, index);
    }

    /**
     * Retrieves the total number of items within the Changed Node List.
     *
     * <p>The Changed Node List acts as a flat pre-computed index containing offsets of all nodes
     * that had state changes in this frame (for example: appeared, disappeared, or had bounds/text
     * updates) relative to the prior frame. This allows fast incremental UI updates.
     *
     * @return the number of changed nodes in this frame.
     */
    public int getChangedNodeListSize() {
        checkIsActive();
        return getCountFromNodeOffsetList(
                mSingleBuffer.getMiscHeaderOffset()
                        + ContentCaptureSingleBuffer.CHANGES_NODE_OFFSET_LIST_HEAD);
    }

    /**
     * Retrieves the physical node offset pointing to the changed node at the specified index.
     *
     * @param index the index of the changed node item to retrieve.
     * @return the physical buffer offset.
     * @see #getChangedNodeListSize()
     */
    public int getChangedNodeListItemOffset(int index) {
        checkIsActive();
        return getOffsetFromNodeOffsetList(
                mSingleBuffer.getMiscHeaderOffset()
                        + ContentCaptureSingleBuffer.CHANGES_NODE_OFFSET_LIST_HEAD, index);
    }

    private int getOffsetFromNodeOffsetList(int headOffset, int index) {
        ByteBuffer buf = mSingleBuffer.getBuffer();
        int slow = buf.getInt(headOffset);
        if (slow == 0) return 0;
        checkChunkOffsetIsValid(buf, slow);

        int fast = slow;
        int currentIndex = 0;
        while (fast != 0) {
            int count = buf.getInt(fast + 4);
            checkNodeOffsetListCountIsValid(buf, fast, count);
            if (index < currentIndex + count) {
                int relativeIndex = index - currentIndex;
                int entryOffset = fast + 8 + (relativeIndex * 4);
                int nodeOffset = buf.getInt(entryOffset);
                if (nodeOffset != 0) {
                    checkNodeOffsetIsValid(buf, nodeOffset);
                }
                return nodeOffset;
            }
            currentIndex += count;

            // Move fast by two steps
            fast = buf.getInt(fast);
            if (fast == 0) break;
            checkChunkOffsetIsValid(buf, fast);

            fast = buf.getInt(fast);
            if (fast != 0) {
                checkChunkOffsetIsValid(buf, fast);
            }

            // Move slow by one step
            slow = buf.getInt(slow);

            if (slow == fast) {
                throw new IllegalArgumentException("NodeOffsetList cycle detected");
            }
        }
        return 0;
    }

    private int getCountFromNodeOffsetList(int headOffset) {
        ByteBuffer buf = mSingleBuffer.getBuffer();
        int slow = buf.getInt(headOffset);
        if (slow == 0) return 0;
        checkChunkOffsetIsValid(buf, slow);

        int fast = slow;
        int total = 0;
        while (fast != 0) {
            int count = buf.getInt(fast + 4);
            checkNodeOffsetListCountIsValid(buf, fast, count);
            total += count;

            // Move fast by two steps
            fast = buf.getInt(fast);
            if (fast == 0) break;
            checkChunkOffsetIsValid(buf, fast);

            fast = buf.getInt(fast);
            if (fast != 0) {
                checkChunkOffsetIsValid(buf, fast);
            }

            // Move slow by one step
            slow = buf.getInt(slow);

            if (slow == fast) {
                throw new IllegalArgumentException("NodeOffsetList cycle detected");
            }
        }
        return total;
    }

    /**
     * Validates that the number of node offset entries in a NodeOffsetList chunk is valid and
     * fits within the backing shared memory buffer.
     *
     * <p>In shared memory, a NodeOffsetList chunk is laid out as follows:
     * <ul>
     *   <li>Bytes 0..3 (4 bytes): pointer to the next chunk in the linked list.</li>
     *   <li>Bytes 4..7 (4 bytes): {@code count}, the number of node offset entries in this
     *       chunk.</li>
     *   <li>Bytes 8.. (4 bytes per entry): array of {@code count} node offset integers.</li>
     * </ul>
     *
     * <p>Therefore:
     * <ul>
     *   <li>{@code chunkOffset + 8} is the start of the node offset entries array (skipping the
     *       8-byte header consisting of the 4-byte next pointer and 4-byte count).</li>
     *   <li>{@code (long) count * 4} is the byte length of the {@code count} entries (each entry
     *       is a 4-byte int). A {@code long} multiplication is used to prevent integer overflow
     *       if an untrusted buffer contains a maliciously large {@code count}.</li>
     * </ul>
     */
    private static void checkNodeOffsetListCountIsValid(ByteBuffer buf, int chunkOffset,
            int count) {
        if (count < 0 || chunkOffset + 8 + ((long) count * 4) > buf.capacity()) {
            throw new IllegalArgumentException("Invalid NodeOffsetList count: " + count
                    + " at chunk offset " + chunkOffset);
        }
    }

    private static void checkChunkOffsetIsValid(ByteBuffer buf, int payloadOffset) {
        int arenaStart = ContentCaptureSingleBufferMemoryManager.getArenaStart(buf);
        int arenaTop = buf.getInt(0);

        if (payloadOffset < arenaStart + 4 || payloadOffset >= arenaTop) {
            throw new IllegalArgumentException("Chunk offset out of bounds: " + payloadOffset
                    + " (arenaStart=" + arenaStart + ", arenaTop=" + arenaTop + ")");
        }

        if ((payloadOffset & 7) != 0) {
            throw new IllegalArgumentException(
                    "Chunk offset is not 8-byte aligned: " + payloadOffset);
        }

        int packedMetadata = buf.getInt(payloadOffset - 4);
        boolean isFree = (packedMetadata & 0x80000000) != 0;
        if (isFree) {
            throw new IllegalArgumentException(
                    "Chunk offset points to a free block: " + payloadOffset);
        }

        int type = (packedMetadata >>> 29) & 0x03;
        if (type != ContentCaptureSingleBufferMemoryManager.BLOCK_TYPE_BLOB) {
            throw new IllegalArgumentException(
                    "Chunk offset does not point to a BLOB block (type=" + type
                    + "): " + payloadOffset);
        }
    }

    private static void checkNodeOffsetIsValid(ByteBuffer buf, int payloadOffset) {
        int arenaStart = ContentCaptureSingleBufferMemoryManager.getArenaStart(buf);
        int arenaTop = buf.getInt(0);

        if (payloadOffset < arenaStart + 4 || payloadOffset >= arenaTop) {
            throw new IllegalArgumentException("Node offset out of bounds: " + payloadOffset
                    + " (arenaStart=" + arenaStart + ", arenaTop=" + arenaTop + ")");
        }

        if ((payloadOffset & 7) != 0) {
            throw new IllegalArgumentException(
                    "Node offset is not 8-byte aligned: " + payloadOffset);
        }

        int packedMetadata = buf.getInt(payloadOffset - 4);
        boolean isFree = (packedMetadata & 0x80000000) != 0;
        if (isFree) {
            throw new IllegalArgumentException(
                    "Node offset points to a free block: " + payloadOffset);
        }

        int type = (packedMetadata >>> 29) & 0x03;
        if (type != ContentCaptureSingleBufferMemoryManager.BLOCK_TYPE_NODE) {
            throw new IllegalArgumentException(
                    "Node offset does not point to a NODE block (type=" + type
                    + "): " + payloadOffset);
        }
    }

    /**
     * Creates a cursor positioned at the specified offset.
     *
     * @param offset the physical offset in the buffer to position the cursor at.
     * @return a new {@link Cursor} positioned at the specified offset.
     * @throws IllegalArgumentException if the offset is invalid, out of bounds, or misaligned.
     */
    @NonNull
    public Cursor createCursor(int offset) {
        checkIsActive();
        return new Cursor(this, mSingleBuffer, offset);
    }


    /**
     * Helper to return the internal single buffer wrapper.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    @NonNull
    @Hide
    public final ContentCaptureSingleBuffer getSingleBuffer() {
        return mSingleBuffer;
    }

    /**
     * Returns whether this frame is currently active and can be traversed or read from.
     *
     * <p>Note that calling this method is ideally not necessary in typical consumer workflows.
     * A {@link SharedContentCaptureFrame} should never be retained or accessed outside the scope
     * of the callback where it is provided, and a {@link LocalContentCaptureFrame} always
     * returns {@code true}.
     *
     * <p>The active state of a frame determines if its underlying buffer is valid for reading.
     * Accessing offsets, creating cursors, or reading from a cursor or sequence associated
     * with an inactive frame will throw an {@link IllegalStateException}.
     *
     * <p><b>Subclass Behavior:</b>
     * <ul>
     *   <li>{@link SharedContentCaptureFrame}: Delivered by the system during the callback, it is
     *       active until it is closed (either explicitly by the caller, or automatically when the
     *       callback returns), which releases the system read lock.</li>
     *   <li>{@link LocalContentCaptureFrame}: A standalone heap copy of a frame that does not
     *       hold any system double-buffer read locks. It remains active forever.</li>
     * </ul>
     *
     * @return true if the frame is active and readable, false if it has been closed.
     */
    @Hide
    public abstract boolean isActive();

    /**
     * Returns the capacity of the buffer backing this frame in bytes.
     *
     * @return the byte count capacity.
     */
    @TestApi
    public final int getByteCount() {
        return mSingleBuffer.getBuffer().capacity();
    }

    /**
     * Abstract package-private validation check to allow subclass custom behaviors.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    @Hide
    public abstract void checkIsActive();

    /**
     * A lightweight cursor for traversing the captured node hierarchy within a
     * {@link ContentCaptureFrame}.
     *
     * <p><b>Lifecycle and Buffer Validity:</b>
     * <ul>
     *   <li>This cursor reads node data directly from the parent frame's memory buffer. Accessing
     *       properties or navigating with this cursor requires the parent frame to be in an
     *       active state. Calling navigation or property-reading methods on this cursor after the
     *       parent frame becomes inactive will throw an {@link IllegalStateException}. Calling
     *       {@link #isValid()} after the frame is inactive safely returns {@code false}.</li>
     *   <li>The lifecycle of the backing buffer depends on the concrete
     *       {@link ContentCaptureFrame} subclass:
     *       <ul>
     *         <li>For {@link SharedContentCaptureFrame}, the buffer remains active until the
     *             frame is closed (which releases the shared system read lock). Once closed,
     *             this cursor becomes permanently inactive.</li>
     *         <li>For {@link LocalContentCaptureFrame}, the backing buffer is a locally allocated
     *             copy and is always active. The cursor remains valid for the entire lifetime of
     *             the frame object.</li>
     *       </ul>
     *   </li>
     *   <li>This class is <b>not thread-safe</b>. All traversal and reading must be performed
     *       on the same thread that created the cursor.</li>
     * </ul>
     *
     * <p><b>Memory Security and Traversal Safety:</b>
     * <ul>
     *   <li><b>Untrusted Shared Memory:</b> This cursor navigates a memory arena shared with
     *       potentially untrusted application processes. While the cursor validates that individual
     *       offsets point to correctly formatted and aligned node blocks inside the arena, it does
     *       not guarantee that the hierarchy forms a cycle-free tree.</li>
     *   <li><b>Cycle Detection:</b> Sibling, parent, and child pointers can be maliciously
     *       manipulated to create loops (especially given that first-child `prev` links point to
     *       the last-child by design). Traversal code implemented by the consumer (e.g.,
     *       depth-first scans or sibling loops) <b>MUST</b> implement cycle detection—such as
     *       keeping track of visited offsets, or setting a maximum traversal step limit—to avoid
     *       entering infinite loops and causing a Denial of Service.</li>
     * </ul>
     */
    @FlaggedApi(FLAG_CCAPI_NEXT_ENABLED)
    @SystemApi
    public static final class Cursor {

        /**
         * Mutation type: The node has been inserted (appeared) in the view hierarchy.
         */
        public static final int CHANGE_INSERTED = ContentCaptureSingleBuffer.CHANGE_INSERTED;

        /**
         * Mutation type: The node has been removed (disappeared) from the view hierarchy.
         */
        public static final int CHANGE_REMOVED = ContentCaptureSingleBuffer.CHANGE_REMOVED;

        /**
         * Mutation type: The visual bounds or position of the node changed.
         */
        public static final int CHANGE_BOUNDS = ContentCaptureSingleBuffer.CHANGE_BOUNDS;

        /**
         * Mutation type: The text content of the node changed.
         */
        public static final int CHANGE_TEXT = ContentCaptureSingleBuffer.CHANGE_TEXT;

        /**
         * Mutation type: The content description of the node changed.
         */
        public static final int CHANGE_CONTENT_DESCRIPTION =
                ContentCaptureSingleBuffer.CHANGE_CONTENT_DESCRIPTION;

        private static final int CHANGE_ROLE = ContentCaptureSingleBuffer.CHANGE_ROLE;

        @Hide
        @IntDef(flag = true, prefix = { "CHANGE_" }, value = {
            CHANGE_INSERTED,
            CHANGE_REMOVED,
            CHANGE_BOUNDS,
            CHANGE_TEXT,
            CHANGE_CONTENT_DESCRIPTION
        })
        @Retention(RetentionPolicy.SOURCE)
        public @interface ChangeFlags {}

        private final ContentCaptureFrame mContentCaptureFrame;
        private final ByteBuffer mByteBuffer;
        private int mPhysicalOffset;

        Cursor(@NonNull ContentCaptureFrame contentCaptureFrame,
                @NonNull ContentCaptureSingleBuffer buffer, int offset) {
            this.mContentCaptureFrame = contentCaptureFrame;
            this.mByteBuffer = buffer.getBuffer();
            moveToOffsetInternal(offset);
        }

        /**
         * Moves the cursor to an arbitrary physical offset.
         *
         * @param offset The physical offset to point to.
         * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is inactive.
         */
        public void moveToOffset(int offset) {
            mContentCaptureFrame.checkIsActive();
            moveToOffsetInternal(offset);
        }

        /**
         * Gets the current physical offset of the cursor in the shared memory buffer.
         *
         * @return the current physical offset of the cursor.
         * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is inactive.
         */
        public int getOffset() {
            mContentCaptureFrame.checkIsActive();
            return mPhysicalOffset;
        }

        /**
         * Checks if the cursor is currently pointing to a valid node in the buffer.
         *
         * @return true if the parent frame is active and the cursor is pointing to a valid node,
         *         false otherwise.
         */
        public boolean isValid() {
            if (!mContentCaptureFrame.isActive()) {
                return false;
            }
            return mPhysicalOffset != 0;
        }

        /**
         * Moves the cursor to its first child.
         *
         * @return true if the cursor was moved to a child, false if it has no children.
         * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is inactive.
         */
        public boolean moveToFirstChild() {
            mContentCaptureFrame.checkIsActive();
            int offset = mByteBuffer.getInt(mPhysicalOffset
                    + ContentCaptureSingleBuffer.OFF_FIRST_CHILD_OFFSET);
            if (offset == 0) return false;
            moveToOffsetInternal(offset);
            return true;
        }

        /**
         * Moves the cursor to its next sibling.
         *
         * @return true if the cursor was moved to a sibling, false if it has no next sibling.
         * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is inactive.
         */
        public boolean moveToNextSibling() {
            mContentCaptureFrame.checkIsActive();
            int offset = mByteBuffer.getInt(mPhysicalOffset
                    + ContentCaptureSingleBuffer.OFF_NEXT_SIBLING_OFFSET);
            if (offset == 0) return false;
            moveToOffsetInternal(offset);
            return true;
        }

        /**
         * Moves the cursor to its previous sibling.
         *
         * @return true if the cursor was moved to a previous sibling, false if it has no previous
         *         sibling.
         * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is inactive.
         */
        public boolean moveToPrevSibling() {
            mContentCaptureFrame.checkIsActive();
            int parentOffset = mByteBuffer.getInt(mPhysicalOffset
                    + ContentCaptureSingleBuffer.OFF_PARENT_OFFSET);
            if (parentOffset != 0 && mByteBuffer.getInt(parentOffset
                    + ContentCaptureSingleBuffer.OFF_FIRST_CHILD_OFFSET) == mPhysicalOffset) {
                return false;
            }

            int offset = mByteBuffer.getInt(mPhysicalOffset
                    + ContentCaptureSingleBuffer.OFF_PREV_SIBLING_OFFSET);
            if (offset == 0) return false;
            moveToOffsetInternal(offset);
            return true;
        }

        /**
         * Moves the cursor to its last child.
         *
         * @return true if the cursor was moved to the last child, false if it has no children.
         * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is inactive.
         */
        public boolean moveToLastChild() {
            mContentCaptureFrame.checkIsActive();
            int firstChildOffset = mByteBuffer.getInt(mPhysicalOffset
                    + ContentCaptureSingleBuffer.OFF_FIRST_CHILD_OFFSET);
            if (firstChildOffset == 0) return false;
            int lastChildOffset = mByteBuffer.getInt(firstChildOffset
                    + ContentCaptureSingleBuffer.OFF_PREV_SIBLING_OFFSET);
            if (lastChildOffset == 0) return false;
            moveToOffsetInternal(lastChildOffset);
            return true;
        }

        /**
         * Moves the cursor to its parent node.
         *
         * @return true if the cursor was moved to the parent, false if it has no parent.
         * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is inactive.
         */
        public boolean moveToParent() {
            mContentCaptureFrame.checkIsActive();
            int offset = mByteBuffer.getInt(mPhysicalOffset
                    + ContentCaptureSingleBuffer.OFF_PARENT_OFFSET);
            if (offset == 0) return false;
            moveToOffsetInternal(offset);
            return true;
        }

        /**
         * Gets the AutofillId of the node currently pointed to by the cursor.
         *
         * @return the {@link AutofillId} of the current node.
         * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is inactive.
         */
        @Nullable
        public AutofillId getAutofillId() {
            mContentCaptureFrame.checkIsActive();
            return ContentCaptureSingleBuffer.readAutofillId(mByteBuffer, mPhysicalOffset);
        }


        /**
         * Points the given {@link CharSequence} to the text content of the node.
         *
         * <p>To avoid memory allocations and garbage collection overhead, the passed sequence
         * object is modified in-place to point directly to the text stored inside the underlying
         * buffer.
         *
         * <p><b>Important:</b> The data pointed to by the sequence is only valid while the parent
         * {@link ContentCaptureFrame} remains active. If you need to retain or
         * store the text value beyond the lifecycle of the frame, you must copy it into an
         * immutable heap object by calling {@link CharSequence#toString()}.
         *
         * @param out The {@link ContentCaptureFrameCharSequence} object to update.
         * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is inactive.
         */
        public void readText(@NonNull ContentCaptureFrameCharSequence out) {
            mContentCaptureFrame.checkIsActive();
            int strOffset = mByteBuffer.getInt(mPhysicalOffset
                    + ContentCaptureSingleBuffer.OFF_TEXT_PTR);
            out.pointTo(mContentCaptureFrame, mByteBuffer, strOffset);
        }

        /**
         * Points the given {@link ContentCaptureFrameCharSequence} to the content description of
         * the node.
         *
         * <p>To avoid memory allocations and garbage collection overhead, the passed sequence
         * object is modified in-place to point directly to the content description stored inside
         * the underlying buffer.
         *
         * <p><b>Important:</b> The data pointed to by the sequence is only valid while the parent
         * {@link ContentCaptureFrame} remains active. If you need to retain or
         * store the content description value beyond the lifecycle of the frame, you must copy
         * it into an immutable heap object by calling {@link CharSequence#toString()}.
         *
         * @param out The {@link ContentCaptureFrameCharSequence} object to update.
         * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is inactive.
         */
        public void readContentDescription(@NonNull ContentCaptureFrameCharSequence out) {
            mContentCaptureFrame.checkIsActive();
            int strOffset = mByteBuffer.getInt(mPhysicalOffset
                    + ContentCaptureSingleBuffer.OFF_CONTENT_DESCRIPTION_PTR);
            out.pointTo(mContentCaptureFrame, mByteBuffer, strOffset);
        }

        /**
         * Returns the flags associated with the current node.
         *
         * <p>These flags are <b>transitory</b> and only represent the incremental changes that
         * occurred in the last committed frame transition.
         *
         * <p>The returned value is a bitmask of flags indicating the type of changes:
         * <ul>
         *   <li>{@link #CHANGE_INSERTED}: Node was added to the layout.</li>
         *   <li>{@link #CHANGE_REMOVED}: Node was removed.</li>
         *   <li>{@link #CHANGE_BOUNDS}: Bounds or position changed.</li>
         *   <li>{@link #CHANGE_TEXT}: Text content changed.</li>
         *   <li>{@link #CHANGE_CONTENT_DESCRIPTION}: Content description changed.</li>
         * </ul>
         *
         * @return the flags associated with the current node.
         * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is inactive.
         */
        public @ChangeFlags int getFlags() {
            mContentCaptureFrame.checkIsActive();
            return mByteBuffer.getInt(mPhysicalOffset + ContentCaptureSingleBuffer.OFF_FLAGS);
        }

        private int getRole() {
            mContentCaptureFrame.checkIsActive();
            return mByteBuffer.getInt(mPhysicalOffset + ContentCaptureSingleBuffer.OFF_ROLE);
        }

        /**
         * Retrieves the visual bounds of the node.
         *
         * @param outBounds The {@link Rect} object that will receive the bounds coordinates.
         * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is inactive.
         */
        public void getBounds(@NonNull Rect outBounds) {
            mContentCaptureFrame.checkIsActive();
            outBounds.left = mByteBuffer.getInt(mPhysicalOffset
                    + ContentCaptureSingleBuffer.OFF_BOUNDS_LEFT);
            outBounds.top = mByteBuffer.getInt(mPhysicalOffset
                    + ContentCaptureSingleBuffer.OFF_BOUNDS_TOP);
            outBounds.right = mByteBuffer.getInt(mPhysicalOffset
                    + ContentCaptureSingleBuffer.OFF_BOUNDS_RIGHT);
            outBounds.bottom = mByteBuffer.getInt(mPhysicalOffset
                    + ContentCaptureSingleBuffer.OFF_BOUNDS_BOTTOM);
        }

        private void moveToOffsetInternal(int offset) {
            checkOffsetIsValid(offset);
            this.mPhysicalOffset = offset;
        }

        private void checkOffsetIsValid(int payloadOffset) {
            int arenaStart = ContentCaptureSingleBufferMemoryManager.getArenaStart(mByteBuffer);
            int arenaTop = mByteBuffer.getInt(0);

            if (payloadOffset < arenaStart + 4 || payloadOffset >= arenaTop) {
                throw new IllegalArgumentException("Offset out of bounds: " + payloadOffset
                        + " (arenaStart=" + arenaStart + ", arenaTop=" + arenaTop + ")");
            }

            if ((payloadOffset & 7) != 0) {
                throw new IllegalArgumentException(
                        "Offset is not 8-byte aligned: " + payloadOffset);
            }

            int packedMetadata = mByteBuffer.getInt(payloadOffset - 4);
            boolean isFree = (packedMetadata & 0x80000000) != 0;
            if (isFree) {
                throw new IllegalArgumentException(
                        "Offset points to a free block: " + payloadOffset);
            }

            int type = (packedMetadata >>> 29) & 0x03;
            if (type != ContentCaptureSingleBufferMemoryManager.BLOCK_TYPE_NODE) {
                throw new IllegalArgumentException(
                        "Offset does not point to a NODE block (type=" + type
                        + "): " + payloadOffset);
            }
        }
    }
}
