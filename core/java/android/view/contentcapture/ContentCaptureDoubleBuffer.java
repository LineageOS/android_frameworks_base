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
import android.os.SharedMemory;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.view.autofill.AutofillId;

import androidx.annotation.NonNull;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

/**
 * Manages a shared memory buffer for Content Capture data using a double-buffering mechanism.
 *
 * <p>This buffer is designed for efficient communication between a producer (e.g., a
 * ContentCaptureSession) and a consumer (e.g., ContentCaptureService). It uses two
 * {@link ContentCaptureSingleBuffer} instances (Section A and Section B) to allow the producer
 * to write to one while the consumer reads from the other.
 *
 * <p>This class manages the shared memory and synchronization logic. It supports both producer
 * operations (writing UI state) and consumer operations (reading UI state), allowing it to
 * behave as both depending on how it is used.
 *
 * <p>The buffer state, including which section is currently available for reading and which
 * is being written to, is stored in a small header region at the beginning of the shared
 * memory buffer. Synchronization is handled via a single futex lock.
 *
 * <p>State layout in memory:
 * <ul>
 *   <li>Byte 0-3: Native lock region</li>
 *   <li>Byte 4-7: Packed state and version
 *     <ul>
 *       <li>Bits 0-1: Actively read section (0=None, 1=A, 2=B)</li>
 *       <li>Bits 2-3: Actively written section (0=None, 1=A, 2=B)</li>
 *       <li>Bit 4: Which buffer was last written into and finalized (0=A, 1=B)</li>
 *       <li>Bit 5: Out of Memory (OOM) flag indicating if the buffer has reached its maximum size
 *       and was entirely filled. This indicates that the SharedMemory might be missing parts of the
 *       view hierarchy.</li>
 *       <li>Bits 8-31: 24-bit frame version that is incremented every time a buffer is
 *       committed.</li>
 *     </ul>
 *   </li>
 *   <li>Byte 8+: Buffer data for sections A and B</li>
 * </ul>
 */
@Hide
public final class ContentCaptureDoubleBuffer {
    private static final String TAG = "CCDoubleBuffer";

    // --- State Constants ---
    /** No section is currently being accessed. */
    private static final int SECTION_NONE = 0;
    /** Buffer section A. */
    private static final int SECTION_A = 1;
    /** Buffer section B. */
    private static final int SECTION_B = 2;

    // State byte layout (8 bits)
    // 0-1: READ (2 bits)
    // 2-3: WRITE (2 bits)
    // 4: AVAILABLE (1 bit, 0=A, 1=B); Available means that this buffer section was the last one
    //   that was written into and then was finalized.
    // 5: OOM (1 bit)
    // 6-7: Unused
    private static final int READ_SHIFT = 0;
    private static final int WRITE_SHIFT = 2;
    private static final int AVAILABLE_SHIFT = 4;

    private static final int READ_MASK = 0b11;
    private static final int WRITE_MASK = 0b11;
    private static final int AVAILABLE_MASK = 0b1;

    // Out-of-memory bit flag
    private static final int OOM_SHIFT = 5;
    private static final int OOM_MASK = 0b1;

    private static final int INITIAL_NODE_MAP_SIZE_IN_POWER_OF_TWO = 7;
    private static final int INITIAL_TEXT_NODES_SIZE = 64;
    private static final int INITIAL_CHANGED_NODES_SIZE = 64;

    // --- Buffer Layout Constants ---
    /** Size of the native lock region in bytes. */
    private static final int LOCK_REGION_SIZE = 4;
    /** Offset of the state and version region (a single integer) in bytes. */
    private static final int STATE_AND_VERSION_REGION_OFFSET = LOCK_REGION_SIZE;
    /** Offset where the actual data sections start. */
    private static final int DATA_START_OFFSET = LOCK_REGION_SIZE + 4; // Starts at byte 8
    /**
     * Minimum valid shared memory size in bytes.
     */
    public static final int MIN_SHARED_MEMORY_SIZE = 48;

    /** The main shared memory buffer. */
    private final ByteBuffer mMainBuffer;
    /** Cached native memory address of {@link #mMainBuffer} to speed up repeated native calls */
    private final long mMainBufferAddress;
    private final ContentCaptureSingleBuffer mSectionA;
    private final ContentCaptureSingleBuffer mSectionB;

    /**
     * Map from AutofillId to internal node index. Producer-only. This is shared between two
     * SingleBuffers {@link #mSectionA} and {@link #mSectionB}
     */
    private final AutofillIdOffsetMap mNodeMap;

    /**
     * A set of integer offsets that point to nodes that have text content, including content
     * description. The boolean value is ignored, mainly acts as a integer set.
     */
    private final SparseBooleanArray mTextNodes;

    /**
     * A map of integer offset to AutofillId pairs that keep track of nodes that were changed in
     * the current Content Capture Frame. This map is cleared when the frame is finalized.
     */
    private final SparseArray<AutofillId> mChangedNodes;

    /**
     * A set of integer offsets that point to root nodes (nodes with parentOffset == 0 and not
     * placeholders).
     *
     * The boolean value is ignored, mainly acts as an integer set.
     */
    private final SparseBooleanArray mRootNodes;

    /** The buffer being written to. If null, no frame is active. */
    private ContentCaptureSingleBuffer mWritableBuffer = null;
    /** Whether the writable buffer has been modified since the last commit. */
    private boolean mHasChange = false;

    /**
     * Creates a new double buffer instance and initializes the backing buffer to a clean state.
     * Suitable for producers.
     *
     * @param buffer The backing {@link ByteBuffer}.
     * @return A new {@link ContentCaptureDoubleBuffer} instance.
     * @throws IllegalArgumentException if the buffer is not direct.
     */
    public static ContentCaptureDoubleBuffer create(@NonNull ByteBuffer buffer) {
        return new ContentCaptureDoubleBuffer(buffer,
                new AutofillIdOffsetMap(INITIAL_NODE_MAP_SIZE_IN_POWER_OF_TWO),
                new SparseBooleanArray(INITIAL_TEXT_NODES_SIZE),
                new SparseArray<>(INITIAL_CHANGED_NODES_SIZE),
                new SparseBooleanArray(INITIAL_TEXT_NODES_SIZE), true);
    }

    /**
     * Creates a new double buffer instance from an existing shared memory buffer. Suitable for
     * consumers. The consumer should obtain the {@link ByteBuffer} by mapping the shared memory
     * file descriptor sent by the producer process.
     *
     * @param buffer The backing {@link ByteBuffer}.
     * @return A new {@link ContentCaptureDoubleBuffer} instance.
     * @throws IllegalArgumentException if the buffer is not direct or smaller than minimum size.
     */
    public static ContentCaptureDoubleBuffer attach(@NonNull ByteBuffer buffer) {
        if (buffer.capacity() < MIN_SHARED_MEMORY_SIZE) {
            throw new IllegalArgumentException("Buffer capacity must be at least "
                    + MIN_SHARED_MEMORY_SIZE + " bytes, got " + buffer.capacity());
        }
        return new ContentCaptureDoubleBuffer(buffer, null, null, null, null, false);
    }

    /**
     * Returns the backing {@link ByteBuffer} of the double buffer.
     * @return The backing ByteBuffer.
     */
    @NonNull
    public ByteBuffer getBuffer() {
        return mMainBuffer;
    }

    /**
     * Creates an instance of {@link ContentCaptureDoubleBuffer} on a different
     * {@link ByteBuffer} with equal or larger size, copying the state and data from this instance.
     * Useful for increasing the backing buffer size.
     *
     * @param newBuffer The new {@link ByteBuffer}.
     * @return A new DoubleBuffer instance.
     * @throws IllegalArgumentException if the new buffer has smaller size than the current one.
     */
    public ContentCaptureDoubleBuffer copyTo(@NonNull ByteBuffer newBuffer) {
        if (newBuffer.capacity() < mMainBuffer.capacity()) {
            throw new IllegalArgumentException("New buffer must have equal size or be larger than"
                    + " the current one.");
        }

        int newSectionSize = (newBuffer.capacity() - DATA_START_OFFSET) / 2;

        // Copy Header (bytes 4-7) but reset read section to NONE
        // Resetting the read section just means that the new DoubleBuffer cannot be logically
        // starting with a reader but the writer may remain the same if the copy was created by the
        // writer due to an OutOfMemory in the middle of a writing session.
        int stateAndVersion;
        nativeLock();
        try {
            stateAndVersion = mMainBuffer.getInt(STATE_AND_VERSION_REGION_OFFSET);
        } finally {
            nativeUnlock();
        }
        int availableSection = getAvailableSection(stateAndVersion);
        int currentVersion = getVersion(stateAndVersion);

        int writeSection = SECTION_NONE;
        if (this.mWritableBuffer != null) {
            writeSection = (this.mWritableBuffer == this.mSectionA) ? SECTION_A : SECTION_B;
        }

        int newState = updateStateAndVersion(SECTION_NONE, writeSection, availableSection,
                currentVersion, false); // OOM flag is cleared. If needed it will be set again.
        newBuffer.putInt(STATE_AND_VERSION_REGION_OFFSET, newState);

        long newBufferAddress = ContentCaptureNativeHelpers.nativeGetDirectBufferAddress(newBuffer);

        newBuffer.position(DATA_START_OFFSET);
        newBuffer.limit(DATA_START_OFFSET + newSectionSize);
        ByteBuffer newSectionABuffer = newBuffer.slice().order(ByteOrder.nativeOrder());

        newBuffer.position(DATA_START_OFFSET + newSectionSize);
        newBuffer.limit(DATA_START_OFFSET + newSectionSize * 2);
        ByteBuffer newSectionBBuffer = newBuffer.slice().order(ByteOrder.nativeOrder());

        // Create new instance sharing the same maps using moveTo to preserve Java heap state
        ContentCaptureDoubleBuffer newDoubleBuffer = new ContentCaptureDoubleBuffer(newBuffer,
                mNodeMap, mTextNodes, mChangedNodes, mRootNodes,
                this.mSectionA.moveTo(newSectionABuffer, newBufferAddress + DATA_START_OFFSET),
                this.mSectionB.moveTo(newSectionBBuffer,
                        newBufferAddress + DATA_START_OFFSET + newSectionSize));

        if (writeSection != SECTION_NONE) {
            newDoubleBuffer.setWritableBuffer(writeSection);
        }
        newDoubleBuffer.mHasChange = this.mHasChange;
        return newDoubleBuffer;
    }

    /**
     * Private constructor for copyTo to inject the SingleBuffer instances.
     *
     * @param buffer       The shared memory {@link ByteBuffer}.
     * @param nodeMap      Map from AutofillId to internal node index.
     * @param textNodes    Set of node offsets that have text.
     * @param changedNodes Map of node offsets to AutofillIds that have changes.
     * @param rootNodes    Set of node offsets that are currently root nodes.
     * @param sectionA     The buffer section A.
     * @param sectionB     The buffer section B.
     */
    private ContentCaptureDoubleBuffer(@NonNull ByteBuffer buffer,
            AutofillIdOffsetMap nodeMap, SparseBooleanArray textNodes,
            SparseArray<AutofillId> changedNodes, SparseBooleanArray rootNodes,
            ContentCaptureSingleBuffer sectionA, ContentCaptureSingleBuffer sectionB) {
        this.mMainBuffer = buffer.order(ByteOrder.nativeOrder());
        this.mMainBufferAddress = ContentCaptureNativeHelpers.nativeGetDirectBufferAddress(
                this.mMainBuffer);
        this.mNodeMap = nodeMap;
        this.mTextNodes = textNodes;
        this.mChangedNodes = changedNodes;
        this.mRootNodes = rootNodes;
        this.mSectionA = sectionA;
        this.mSectionB = sectionB;
    }

    /**
     * Creates a new double buffer instance using the provided backing buffer and heap state
     * trackers. This private constructor is used by both the producer and consumer helper
     * functions.
     *
     * @param buffer       The shared memory {@link ByteBuffer}.
     * @param nodeMap      Map from AutofillId to internal node index.
     * @param textNodes    Set of node offsets that have text.
     * @param changedNodes Map of node offsets to AutofillIds that have changes.
     * @param rootNodes    Set of node offsets that are currently root nodes.
     * @param initialize   True to initialize the buffer state.
     */
    private ContentCaptureDoubleBuffer(@NonNull ByteBuffer buffer,
            AutofillIdOffsetMap nodeMap, SparseBooleanArray textNodes,
            SparseArray<AutofillId> changedNodes, SparseBooleanArray rootNodes,
            boolean initialize) {
        Objects.requireNonNull(buffer);
        if (!buffer.isDirect()) {
            throw new IllegalArgumentException("Buffer must be direct.");
        }
        this.mMainBuffer = buffer.order(ByteOrder.nativeOrder());
        this.mMainBufferAddress = ContentCaptureNativeHelpers.nativeGetDirectBufferAddress(
                this.mMainBuffer);
        int usableCapacity = mMainBuffer.capacity() - DATA_START_OFFSET;
        int sectionSize = usableCapacity / 2;

        this.mNodeMap = nodeMap;
        this.mTextNodes = textNodes;
        this.mChangedNodes = changedNodes;
        this.mRootNodes = rootNodes;

        mMainBuffer.position(DATA_START_OFFSET);
        mMainBuffer.limit(DATA_START_OFFSET + sectionSize);
        ByteBuffer sectionABuffer = mMainBuffer.slice().order(ByteOrder.nativeOrder());
        this.mSectionA = new ContentCaptureSingleBuffer(sectionABuffer,
                mMainBufferAddress + DATA_START_OFFSET, mNodeMap,
                mTextNodes, mChangedNodes, mRootNodes, initialize);

        mMainBuffer.position(DATA_START_OFFSET + sectionSize);
        mMainBuffer.limit(DATA_START_OFFSET + sectionSize * 2);
        ByteBuffer sectionBBuffer = mMainBuffer.slice().order(ByteOrder.nativeOrder());
        this.mSectionB = new ContentCaptureSingleBuffer(sectionBBuffer,
                mMainBufferAddress + DATA_START_OFFSET + sectionSize, mNodeMap,
                mTextNodes, mChangedNodes, mRootNodes, initialize);

        if (initialize) {
            mMainBuffer.clear();
            int initialState = updateStateAndVersion(SECTION_NONE, SECTION_NONE, SECTION_A, 0,
                    false);
            mMainBuffer.putInt(STATE_AND_VERSION_REGION_OFFSET, initialState);
        }
    }

    /**
     * Packs the state and version into a single 32-bit integer.
     *
     * @param read      Current read section (0-2).
     * @param write     Current write section (0-2).
     * @param available Available section (A=1 or B=2).
     * @param version   24-bit frame version.
     * @param oom       True if the buffer has reached its out-of-memory limit.
     * @return Packed 32-bit value.
     */
    private int updateStateAndVersion(int read, int write, int available, int version,
            boolean oom) {
        int availBit = (available == SECTION_A) ? 0 : 1;
        int oomBit = oom ? 1 : 0;
        int stateByte = (read << READ_SHIFT) | (write << WRITE_SHIFT)
                | (availBit << AVAILABLE_SHIFT) | (oomBit << OOM_SHIFT);
        return (stateByte & 0xFF) | (version << 8);
    }

    /** Extracts the OOM flag from the packed state-version. */
    private boolean getOom(int stateAndVersion) {
        return (((stateAndVersion & 0xFF) >> OOM_SHIFT) & OOM_MASK) != 0;
    }

    /** Extracts the read section from the packed state-version. */
    private int getReadSection(int stateAndVersion) {
        return (stateAndVersion & 0xFF) >> READ_SHIFT & READ_MASK;
    }

    /** Extracts the write section from the packed state-version. */
    private int getWriteSection(int stateAndVersion) {
        return (stateAndVersion & 0xFF) >> WRITE_SHIFT & WRITE_MASK;
    }

    /** Extracts the available section from the packed state-version. */
    private int getAvailableSection(int stateAndVersion) {
        return (((stateAndVersion & 0xFF) >> AVAILABLE_SHIFT) & AVAILABLE_MASK) == 0
                ? SECTION_A : SECTION_B;
    }

    /** Extracts the version from the packed state-version. */
    private int getVersion(int stateAndVersion) {
        return stateAndVersion >>> 8;
    }

    /** Acquires the native lock at the beginning of the buffer. */
    private void nativeLock() {
        ContentCaptureNativeHelpers.lock(mMainBufferAddress, 0);
    }

    /** Releases the native lock at the beginning of the buffer. */
    private void nativeUnlock() {
        ContentCaptureNativeHelpers.unlock(mMainBufferAddress, 0);
    }

    /**
     * Unmaps the shared memory buffer.
     */
    public void unmap() {
        SharedMemory.unmap(mMainBuffer);
    }

    /**
     * Prepares the buffer for a new frame of updates.
     *
     * <p>This method acquires the lock, determines which section is safe to write to,
     * and copies the current state from the available section if a swap occurred.
     */
    private void beginFrame() {
        if (mWritableBuffer != null) return;

        nativeLock();
        int availableSection;
        int newWriteSection;
        try {
            int stateAndVersion = mMainBuffer.getInt(STATE_AND_VERSION_REGION_OFFSET);
            int readSection = getReadSection(stateAndVersion);
            availableSection = getAvailableSection(stateAndVersion);
            int currentVersion = getVersion(stateAndVersion);
            newWriteSection = availableSection;

            // If consumer is reading the available section, swap.
            if (readSection != SECTION_NONE && readSection == newWriteSection) {
                newWriteSection = (readSection == SECTION_A) ? SECTION_B : SECTION_A;
            }

            // Update state to reflect we are writing
            boolean oom = getOom(stateAndVersion);
            int newState = updateStateAndVersion(readSection, newWriteSection, availableSection,
                    currentVersion, oom);
            mMainBuffer.putInt(STATE_AND_VERSION_REGION_OFFSET, newState);
        } finally {
            nativeUnlock();
        }

        if (availableSection != newWriteSection) {
            ContentCaptureSingleBuffer source = (availableSection == SECTION_A)
                    ? mSectionA : mSectionB;
            ContentCaptureSingleBuffer destination = (newWriteSection == SECTION_A)
                    ? mSectionA : mSectionB;

            destination.copyStateFrom(source);
        }

        setWritableBuffer(newWriteSection);
        mWritableBuffer.startFrame();
    }

    /** Sets which section should be used for subsequent write operations. */
    private void setWritableBuffer(int section) {
        mWritableBuffer = (section == SECTION_A) ? mSectionA : mSectionB;
    }

    /**
     * Commits the current frame of updates.
     *
     * <p>This method marks the written section as available for reading and increments the
     * buffer version. Returns true if a frame was successfully committed.
     *
     * @return True if updates were committed, false otherwise.
     */
    public boolean commitFrame() {
        if (!mHasChange || mWritableBuffer == null) {
            return false;
        }

        mWritableBuffer.generateLookupTables();
        mWritableBuffer.commit();

        int writtenSection = (mWritableBuffer == mSectionA) ? SECTION_A : SECTION_B;

        nativeLock();
        try {
            int stateAndVersion = mMainBuffer.getInt(STATE_AND_VERSION_REGION_OFFSET);
            int readSection = getReadSection(stateAndVersion);
            int currentVersion = getVersion(stateAndVersion);

            // Increment version (wrap at 24 bits)
            int newVersion = (currentVersion + 1) & 0xFFFFFF;

            // Update: Write -> None, Available -> Written, Version -> New
            boolean oom = getOom(stateAndVersion);
            int newState = updateStateAndVersion(readSection, SECTION_NONE, writtenSection,
                    newVersion, oom);
            mMainBuffer.putInt(STATE_AND_VERSION_REGION_OFFSET, newState);
        } finally {
            nativeUnlock();
        }

        mWritableBuffer = null;
        mHasChange = false;
        return true;
    }

    /**
     * Sets the OOM bit in the buffer header to signal that max size was reached.
     */
    public void setOomLimitReached() {
        nativeLock();
        try {
            int stateAndVersion = mMainBuffer.getInt(STATE_AND_VERSION_REGION_OFFSET);
            int readSection = getReadSection(stateAndVersion);
            int writeSection = getWriteSection(stateAndVersion);
            int availableSection = getAvailableSection(stateAndVersion);
            int currentVersion = getVersion(stateAndVersion);

            int newState = updateStateAndVersion(readSection, writeSection, availableSection,
                    currentVersion, true);
            mMainBuffer.putInt(STATE_AND_VERSION_REGION_OFFSET, newState);
        } finally {
            nativeUnlock();
        }
    }

    /**
     * Creates a node if it does not exist, and/or updates its properties if provided.
     *
     * Please note that only the properties that are explicitly set are applied. Refer to functions
     * like {@link ContentCaptureNodeProperties#hasText()} for the described behavior.
     *
     * @param id         The unique {@link AutofillId} of the node.
     * @param properties The optional properties to apply.
     */
    public void nodeAppearedOrChanged(AutofillId id,
            @Nullable ContentCaptureNodeProperties properties) {
        beginFrame();
        mWritableBuffer.nodeAppearedOrChanged(id, properties);
        mHasChange = true;
    }

    /**
     * Marks a node as removed in the buffer.
     *
     * @param uniqueId The unique {@link AutofillId} of the node.
     * @return True if the node existed and was successfully marked for removal. False, if the node
     *         does not exist or was already marked for removal.
     */
    public boolean removeNode(AutofillId uniqueId) {
        beginFrame();
        if (mWritableBuffer.removeNode(uniqueId)) {
            mHasChange = true;
            return true;
        }
        return false;
    }

    /**
     * Gets the current frame version from the buffer header.
     *
     * <p>Note: This method does not acquire a lock. It must only be called when a read
     * lock is already held by the caller.
     *
     * @return The 24-bit frame version.
     */
    public int getVersion() {
        return getVersion(mMainBuffer.getInt(STATE_AND_VERSION_REGION_OFFSET));
    }

    /**
     * Attempts to acquire a read lock on the latest available frame.
     * This method safely checks the state and versions inside the shared memory Header.
     * If a readable section is found, it is marked as being read, locking it from being
     * overwritten by the producer.
     *
     * <p>If this method returns a non-null {@link SharedContentCaptureFrame}, the caller
     * MUST ensure that {@link SharedContentCaptureFrame#close()} is eventually called to
     * release the read lock.
     *
     * @return the readable {@link SharedContentCaptureFrame} if one is available, or null.
     */
    @Nullable
    public SharedContentCaptureFrame beginRead() {
        ContentCaptureSingleBuffer readableBuffer;
        int currentVersion;

        nativeLock();
        try {
            int stateAndVersion = mMainBuffer.getInt(STATE_AND_VERSION_REGION_OFFSET);
            int availableSection = getAvailableSection(stateAndVersion);
            int writeSection = getWriteSection(stateAndVersion);
            currentVersion = getVersion(stateAndVersion);

            if (availableSection == writeSection) {
                // Producer is writing to the available section (overflow/catch-up scenario).
                // We signal that we WANT to read this section.
                // Next beginFrame will see this and swap.
                boolean oom = getOom(stateAndVersion);
                int newState = updateStateAndVersion(availableSection, writeSection,
                        availableSection,
                        currentVersion, oom);
                mMainBuffer.putInt(STATE_AND_VERSION_REGION_OFFSET, newState);
                // We cannot read safely now.
                return null;
            } else {
                // Safe to read
                int readSection = availableSection;
                readableBuffer = (readSection == SECTION_A) ? mSectionA : mSectionB;

                boolean oom = getOom(stateAndVersion);
                int newState = updateStateAndVersion(readSection, writeSection, availableSection,
                        currentVersion, oom);
                mMainBuffer.putInt(STATE_AND_VERSION_REGION_OFFSET, newState);
            }
        } finally {
            nativeUnlock();
        }

        if (readableBuffer != null) {
            return new SharedContentCaptureFrame(this, readableBuffer, currentVersion);
        }
        return null;
    }

    /**
     * Releases the read lock that was previously acquired by {@link #beginRead()}.
     * This marks the currently read section as available for future writing if needed.
     * Package-private, only meant to be called by {@link SharedContentCaptureFrame#close()}.
     */
    void endRead() {
        nativeLock();
        try {
            int stateAndVersion = mMainBuffer.getInt(STATE_AND_VERSION_REGION_OFFSET);
            int writeSection = getWriteSection(stateAndVersion);
            int availableSection = getAvailableSection(stateAndVersion);
            int currentVersion = getVersion(stateAndVersion);

            // Release Read Lock (Set Read -> None)
            boolean oom = getOom(stateAndVersion);
            int newState = updateStateAndVersion(SECTION_NONE, writeSection, availableSection,
                    currentVersion, oom);
            mMainBuffer.putInt(STATE_AND_VERSION_REGION_OFFSET, newState);
        } finally {
            nativeUnlock();
        }
    }
}
