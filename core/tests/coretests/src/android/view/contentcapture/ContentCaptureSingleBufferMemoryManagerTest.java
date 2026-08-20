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

import static com.google.common.truth.Truth.assertThat;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Streamlined behavioral unit tests for stateful ContentCaptureSingleBufferMemoryManager.
 * Bypasses all internal header or pointer reads, asserting strictly via the public API.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
public class ContentCaptureSingleBufferMemoryManagerTest {

    private static final int BUFFER_SIZE = 1024 * 1024; // 1MB
    private static final int TEST_NODE_SIZE = 64;
    private static final byte TYPE_NODE = 1;
    private static final byte TYPE_STRING = 2;

    private ByteBuffer mBuffer;
    private ContentCaptureSingleBufferMemoryManager mManager;

    @Before
    public void setUp() {
        mBuffer = ByteBuffer.allocateDirect(BUFFER_SIZE).order(ByteOrder.nativeOrder());
        mManager = new ContentCaptureSingleBufferMemoryManager(mBuffer, 0, TEST_NODE_SIZE);
    }

    private void verifyIntegrity(ByteBuffer buffer) {
        if (buffer == mBuffer) {
            mManager.commit(); // Stateful Producer commits pending allocations before verify scans
        }
        ContentCaptureSingleBufferMemoryManager.verifyIntegrity(buffer);
    }

    @Test
    public void testInitialize() {
        verifyIntegrity(mBuffer);
    }

    @Test
    public void testAllocateNode() {
        int nodePtr = mManager.allocateNode();
        assertThat(nodePtr).isNotEqualTo(0);
        verifyIntegrity(mBuffer);
    }

    @Test
    public void testAllocateGeneralFirstFit() {
        int s1 = mManager.allocateString(100);
        int s2 = mManager.allocateString(200);

        assertThat(s1).isNotEqualTo(0);
        assertThat(s2).isGreaterThan(s1);

        verifyIntegrity(mBuffer);
    }

    @Test
    public void testFreeNodeReusesIsolatedNode() {
        // Pop the top 3 nodes from the preallocated pool
        int node99 = mManager.allocateNode();
        int node98 = mManager.allocateNode();
        int node97 = mManager.allocateNode();

        // Free the middle one (node98).
        // Its right neighbor is node99 (allocated) and left neighbor is node97 (allocated).
        // It cannot coalesce in either direction, so it goes back to mNodeFreeList.
        mManager.free(node98);

        // Allocate again, should perfectly reuse node98 from the isolated node free pool
        int newNode = mManager.allocateNode();
        assertThat(newNode).isEqualTo(node98);

        verifyIntegrity(mBuffer);
    }

    private int getBlockSize(int payloadSize) {
        int overhead = ContentCaptureSingleBufferMemoryManager.BLOCK_OVERHEAD_BYTES; // 8
        int minBlockSize = 16;
        int size = ContentCaptureSingleBufferMemoryManager.alignBytes(payloadSize + overhead);
        return Math.max(size, minBlockSize);
    }

    @Test
    public void testArenaShrinkage() {
        int s1 = mManager.allocateString(100);
        mManager.free(s1);

        // Available space is BUFFER_SIZE - initialArenaTop
        int arenaStart = ContentCaptureSingleBufferMemoryManager.getArenaStart(mBuffer);
        int initialArenaTop = arenaStart + 100 * getBlockSize(TEST_NODE_SIZE);
        int availableSpace = BUFFER_SIZE - initialArenaTop;
        int maxPayload = availableSpace
                - ContentCaptureSingleBufferMemoryManager.BLOCK_OVERHEAD_BYTES;
        maxPayload = (maxPayload / 8) * 8;

        int hugePtr = mManager.allocateBlob(maxPayload);
        assertThat(hugePtr).isNotEqualTo(0);

        verifyIntegrity(mBuffer);
    }

    @Test
    public void testNodePoolExhaustion() {
        List<Integer> nodes = new ArrayList<>();
        for (int i = 0; i < 110; i++) {
            nodes.add(mManager.allocateNode());
        }

        for (int ptr : nodes) assertThat(ptr).isNotEqualTo(0);
        verifyIntegrity(mBuffer);
    }

    @Test
    public void testDoubleFreeProtection() {
        int s1 = mManager.allocateString(100);
        mManager.free(s1);

        // Safe no-op
        mManager.free(s1);
        verifyIntegrity(mBuffer);
    }

    @Test
    public void testAllocateZeroPayload() {
        int ptr = mManager.allocateString(0);
        assertThat(ptr).isEqualTo(0);
        verifyIntegrity(mBuffer);
    }

    @Test
    public void testFreeZeroOffset() {
        mManager.free(0);
        verifyIntegrity(mBuffer);
    }

    @Test
    public void testInitializeBufferTooSmall() {
        ByteBuffer smallBuffer = ByteBuffer.allocateDirect(100).order(ByteOrder.nativeOrder());
        ContentCaptureSingleBufferMemoryManager manager =
                new ContentCaptureSingleBufferMemoryManager(smallBuffer, 0, TEST_NODE_SIZE);
        assertThat(manager.getMiscHeaderOffset()).isGreaterThan(0);
    }

    @Test
    public void testCoalesceAndShrinkArena() {
        int s1 = mManager.allocateBlob(100);
        int s2 = mManager.allocateBlob(100);

        mManager.free(s1);
        mManager.free(s2);

        // If coalescing and arena shrinkage worked, a subsequent massive blob will succeed!
        int arenaStart = ContentCaptureSingleBufferMemoryManager.getArenaStart(mBuffer);
        int initialArenaTop = arenaStart + 100 * getBlockSize(TEST_NODE_SIZE);
        int availableSpace = BUFFER_SIZE - initialArenaTop;
        int maxPayload = availableSpace
                - ContentCaptureSingleBufferMemoryManager.BLOCK_OVERHEAD_BYTES;
        maxPayload = (maxPayload / 8) * 8;

        int hugePtr = mManager.allocateBlob(maxPayload);
        assertThat(hugePtr).isNotEqualTo(0);

        verifyIntegrity(mBuffer);
    }

    @Test
    public void testBufferOOMBoundary() {
        // Allocate the absolute smallest block size (allocateBlob(1)) continuously until OOM
        while (true) {
            int ptr = mManager.allocateBlob(1);
            if (ptr == 0) {
                break;
            }
        }

        // Once absolutely full, any subsequent allocation must fail
        int ptr2 = mManager.allocateBlob(1);
        assertThat(ptr2).isEqualTo(0);
    }

    @Test
    public void testStressRandomChurn() {
        Random rand = new Random(42);
        List<Integer> allocations = new ArrayList<>();

        for (int i = 0; i < 5000; i++) {
            if (allocations.isEmpty() || rand.nextBoolean()) {
                byte type = (byte) (rand.nextInt(3) + 1);
                int ptr;
                if (type == TYPE_NODE) {
                    ptr = mManager.allocateNode();
                } else {
                    int size = rand.nextInt(500) + 1;
                    if (type == TYPE_STRING) {
                        ptr = mManager.allocateString(size);
                    } else {
                        ptr = mManager.allocateBlob(size);
                    }
                }
                if (ptr != 0) {
                    allocations.add(ptr);
                } else {
                    Collections.shuffle(allocations);
                    int toFree = allocations.size() / 2;
                    for (int j = 0; j < toFree; j++) {
                        mManager.free(allocations.remove(0));
                    }
                }
            } else {
                int idx = rand.nextInt(allocations.size());
                mManager.free(allocations.remove(idx));
            }

            if (i % 100 == 0) {
                verifyIntegrity(mBuffer);
            }
        }
        verifyIntegrity(mBuffer);
    }

    @Test
    public void testExtremeFragmentation() {
        List<Integer> allocs = new ArrayList<>();
        while (true) {
            int ptr = mManager.allocateString(32);
            if (ptr == 0) break;
            allocs.add(ptr);
        }

        for (int i = 0; i < allocs.size(); i += 2) {
            mManager.free(allocs.get(i));
        }
        verifyIntegrity(mBuffer);

        for (int i = 1; i < allocs.size(); i += 2) {
            mManager.free(allocs.get(i));
        }
        verifyIntegrity(mBuffer);

        int hugePtr = mManager.allocateBlob(BUFFER_SIZE / 2);
        assertThat(hugePtr).isNotEqualTo(0);
    }

    @Test
    public void testStressExtendedRandomChurn() {
        int[] seeds = {42, 1337, 8675309};

        for (int seed : seeds) {
            mBuffer = ByteBuffer.allocateDirect(BUFFER_SIZE).order(ByteOrder.nativeOrder());
            mManager = new ContentCaptureSingleBufferMemoryManager(mBuffer, 0, TEST_NODE_SIZE);

            Random rand = new Random(seed);
            List<Integer> allocations = new ArrayList<>();

            for (int i = 0; i < 10000; i++) {
                if (allocations.isEmpty() || rand.nextFloat() < 0.6f) {
                    byte type = (byte) (rand.nextInt(3) + 1);
                    int ptr;
                    if (type == TYPE_NODE) {
                        ptr = mManager.allocateNode();
                    } else {
                        int size = rand.nextFloat() < 0.9f
                                ? rand.nextInt(128) + 1
                                : rand.nextInt(10000) + 1;
                        if (type == TYPE_STRING) {
                            ptr = mManager.allocateString(size);
                        } else {
                            ptr = mManager.allocateBlob(size);
                        }
                    }
                    if (ptr != 0) {
                        allocations.add(ptr);
                    } else {
                        Collections.shuffle(allocations, rand);
                        int toFree = Math.max(1, allocations.size() / 4);
                        for (int j = 0; j < toFree; j++) {
                            mManager.free(allocations.remove(allocations.size() - 1));
                        }
                    }
                } else {
                    int idx = rand.nextInt(allocations.size());
                    mManager.free(allocations.remove(idx));
                }
            }
            verifyIntegrity(mBuffer);
        }
    }

    @Test
    public void testAlignmentVerification() {
        int p1 = mManager.allocateString(1);
        int p2 = mManager.allocateString(9);

        assertThat(p1 % 8).isEqualTo(0);
        assertThat(p2 % 8).isEqualTo(0);
    }

    @Test
    public void testDoubleFreeOnNodes() {
        int nodePtr = mManager.allocateNode();
        mManager.free(nodePtr);
        mManager.free(nodePtr); // Safe no-op
    }

    @Test
    public void testMixedTypeFragmentation() {
        List<Integer> nodes = new ArrayList<>();
        List<Integer> strings = new ArrayList<>();

        for (int i = 0; i < 10; i++) {
            nodes.add(mManager.allocateNode());
            strings.add(mManager.allocateString(100));
        }

        for (int i = 0; i < 5; i++) {
            mManager.free(nodes.remove(0));
            mManager.free(strings.remove(0));
        }

        for (int i = 0; i < 5; i++) {
            nodes.add(mManager.allocateNode());
            strings.add(mManager.allocateString(100));
        }

        verifyIntegrity(mBuffer);
    }

    @Test
    public void testVerifyIntegrityDetectsCorruption() {
        int s1 = mManager.allocateString(100);
        mManager.commit(); // Explicit commit to format block inside buffer sequentially before scan

        int blockOffset = s1 - ContentCaptureSingleBufferMemoryManager.BLOCK_HEADER_SIZE_BYTES;
        int blockSize = ContentCaptureSingleBufferMemoryManager.getBlockSize(mBuffer, s1);

        // Corrupt footer packed size
        mBuffer.putInt(blockOffset + blockSize - 4, 0xDEADBEEF);

        Assert.assertThrows(AssertionError.class, () ->
                ContentCaptureSingleBufferMemoryManager.verifyIntegrity(mBuffer));
    }

    @Test
    public void testInitializeThrowsIfBufferTooSmallForHeaders() {
        ByteBuffer smallBuffer = ByteBuffer.allocateDirect(10).order(ByteOrder.nativeOrder());
        Assert.assertThrows(IllegalArgumentException.class, () ->
                new ContentCaptureSingleBufferMemoryManager(smallBuffer, 0, TEST_NODE_SIZE));
    }

    @Test
    public void testAllocateInvalidPayloadSizes() {
        int ptrNeg = mManager.allocateString(-1);
        assertThat(ptrNeg).isEqualTo(0);

        int ptrHuge = mManager.allocateString(Integer.MAX_VALUE - 10);
        assertThat(ptrHuge).isEqualTo(0);

        verifyIntegrity(mBuffer);
    }

    @Test
    public void testMiscHeaderReservation() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(BUFFER_SIZE).order(ByteOrder.nativeOrder());
        int miscSize = 64;
        ContentCaptureSingleBufferMemoryManager manager =
                new ContentCaptureSingleBufferMemoryManager(buffer, miscSize, TEST_NODE_SIZE);

        int expectedHeaderSize = 8;
        int miscHeaderOffset = manager.getMiscHeaderOffset();
        assertThat(miscHeaderOffset).isEqualTo(expectedHeaderSize);

        for (int i = 0; i < miscSize; i++) {
            buffer.put(miscHeaderOffset + i, (byte) 0xAB);
        }
        ContentCaptureSingleBufferMemoryManager.verifyIntegrity(buffer);

        int s1 = manager.allocateBlob(100);
        int arenaStart = ContentCaptureSingleBufferMemoryManager.getArenaStart(buffer);
        int nodeBlockSize = ContentCaptureSingleBufferMemoryManager.alignBytes(
                TEST_NODE_SIZE + ContentCaptureSingleBufferMemoryManager.BLOCK_OVERHEAD_BYTES);
        int expectedS1Offset = arenaStart + (100 * nodeBlockSize)
                + ContentCaptureSingleBufferMemoryManager.BLOCK_HEADER_SIZE_BYTES;
        assertThat(s1).isEqualTo(expectedS1Offset);
    }

    @Test
    public void testMoveTo() {
        int n1 = mManager.allocateNode();
        int s1 = mManager.allocateString(100);

        mManager.free(n1);

        ByteBuffer largerBuffer =
                ByteBuffer.allocateDirect(BUFFER_SIZE * 2).order(ByteOrder.nativeOrder());
        ContentCaptureSingleBufferMemoryManager newManager = mManager.moveTo(largerBuffer);

        int n2 = newManager.allocateNode();
        assertThat(n2).isNotEqualTo(0);

        // Ensure new buffer size is recognized by allocating more than the original buffer could
        // hold. The original was BUFFER_SIZE. Allocating BUFFER_SIZE now proves we have >
        // BUFFER_SIZE capacity!
        int hugePtr = newManager.allocateBlob(BUFFER_SIZE);
        assertThat(hugePtr).isNotEqualTo(0);

        ContentCaptureSingleBufferMemoryManager.verifyIntegrity(largerBuffer);
    }

    @Test
    public void testConsumerGetBlockTypeAndSize() {
        int nodePtr = mManager.allocateNode();
        int stringPtr = mManager.allocateString(100);
        int blobPtr = mManager.allocateBlob(200);

        mManager.commit();

        assertThat(ContentCaptureSingleBufferMemoryManager.getBlockType(mBuffer, nodePtr))
                .isEqualTo(ContentCaptureSingleBufferMemoryManager.BLOCK_TYPE_NODE);
        assertThat(ContentCaptureSingleBufferMemoryManager.getBlockType(mBuffer, stringPtr))
                .isEqualTo(ContentCaptureSingleBufferMemoryManager.BLOCK_TYPE_STRING);
        assertThat(ContentCaptureSingleBufferMemoryManager.getBlockType(mBuffer, blobPtr))
                .isEqualTo(ContentCaptureSingleBufferMemoryManager.BLOCK_TYPE_BLOB);

        int overhead = ContentCaptureSingleBufferMemoryManager.BLOCK_OVERHEAD_BYTES;
        int expectedNodeBlockSize = ContentCaptureSingleBufferMemoryManager.alignBytes(
                TEST_NODE_SIZE + overhead);
        int expectedStringBlockSize = ContentCaptureSingleBufferMemoryManager.alignBytes(
                100 + 4 + overhead);
        int expectedBlobBlockSize = ContentCaptureSingleBufferMemoryManager.alignBytes(
                200 + overhead);

        assertThat(ContentCaptureSingleBufferMemoryManager.getBlockSize(mBuffer, nodePtr))
                .isEqualTo(expectedNodeBlockSize);
        assertThat(ContentCaptureSingleBufferMemoryManager.getBlockSize(mBuffer, stringPtr))
                .isEqualTo(expectedStringBlockSize);
        assertThat(ContentCaptureSingleBufferMemoryManager.getBlockSize(mBuffer, blobPtr))
                .isEqualTo(expectedBlobBlockSize);
    }

    @Test
    public void testConsumerGetStringLength() {
        int stringPtr = mManager.allocateString(42);
        mManager.commit();

        assertThat(ContentCaptureSingleBufferMemoryManager.getStringLength(mBuffer, stringPtr))
                .isEqualTo(42);

        int nodePtr = mManager.allocateNode();
        mManager.commit();
        Assert.assertThrows(IllegalArgumentException.class, () ->
                ContentCaptureSingleBufferMemoryManager.getStringLength(mBuffer, nodePtr));
    }

    @Test
    public void testConsumerGetNextAllocatedPayload() {
        int node1 = mManager.allocateNode();
        int string1 = mManager.allocateString(50);
        int blob1 = mManager.allocateBlob(120);
        int string2 = mManager.allocateString(30);

        mManager.commit();

        int arenaStart = ContentCaptureSingleBufferMemoryManager.getArenaStart(mBuffer);

        List<Integer> allocatedOffsets = new ArrayList<>();
        int currentOffset = arenaStart;
        while (true) {
            int payloadOffset = ContentCaptureSingleBufferMemoryManager.getNextAllocatedPayload(
                    mBuffer, currentOffset);
            if (payloadOffset == 0) {
                break;
            }
            allocatedOffsets.add(payloadOffset);

            int blockSize = ContentCaptureSingleBufferMemoryManager.getBlockSize(
                    mBuffer, payloadOffset);
            currentOffset = payloadOffset
                    - ContentCaptureSingleBufferMemoryManager.BLOCK_HEADER_SIZE_BYTES
                    + blockSize;
        }

        assertThat(allocatedOffsets).containsExactly(node1, string1, blob1, string2).inOrder();

        mManager.free(string1);
        mManager.free(blob1);
        mManager.commit();

        allocatedOffsets.clear();
        currentOffset = arenaStart;
        while (true) {
            int payloadOffset = ContentCaptureSingleBufferMemoryManager.getNextAllocatedPayload(
                    mBuffer, currentOffset);
            if (payloadOffset == 0) {
                break;
            }
            allocatedOffsets.add(payloadOffset);
            int blockSize = ContentCaptureSingleBufferMemoryManager.getBlockSize(
                    mBuffer, payloadOffset);
            currentOffset = payloadOffset
                    - ContentCaptureSingleBufferMemoryManager.BLOCK_HEADER_SIZE_BYTES
                    + blockSize;
        }

        assertThat(allocatedOffsets).containsExactly(node1, string2).inOrder();
    }

    @Test
    public void testInitializeThrowsIfNodeSizeNotMultipleOf8() {
        Assert.assertThrows(IllegalArgumentException.class, () ->
                new ContentCaptureSingleBufferMemoryManager(mBuffer, 0, 61));
    }

    @Test
    public void testInitializeThrowsIfMiscHeaderSizeNotMultipleOf8() {
        Assert.assertThrows(IllegalArgumentException.class, () ->
                new ContentCaptureSingleBufferMemoryManager(mBuffer, 7, TEST_NODE_SIZE));
    }

    @Test
    public void testNodeFreeDoesNotCoalesce() {
        // Exhaust the 100 preallocated nodes
        List<Integer> preallocated = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            preallocated.add(mManager.allocateNode());
        }

        // Allocate node 101 and 102 (these will be general allocations, adjacent)
        int node101 = mManager.allocateNode();
        int node102 = mManager.allocateNode();
        // Allocate a string to block the top of the arena from shrinking
        int blockerString = mManager.allocateString(100);

        assertThat(node101).isNotEqualTo(0);
        assertThat(node102).isGreaterThan(node101);
        assertThat(blockerString).isGreaterThan(node102);

        // Free node 101 and node 102.
        // Since node coalescing is disabled, they should NOT coalesce.
        mManager.free(node101);
        mManager.free(node102);

        // Verify that they are recycled to mNodeFreeList (they should be reused for nodes)
        // Attempt to allocate a string of size 100 (requires 112 bytes).
        // If they had coalesced, the merged block (144 bytes) could fit this string.
        // If they did not coalesce, they are separate 72-byte blocks and cannot fit it.
        int newString = mManager.allocateString(100);
        // It must be allocated above blockerString, not reusing the node blocks
        assertThat(newString).isGreaterThan(blockerString);

        // Verify that allocating nodes will reuse node 102 and node 101
        int reusedNode1 = mManager.allocateNode();
        int reusedNode2 = mManager.allocateNode();
        // mNodeFreeList is LIFO or random depending on implementation, but they must be one of the
        // freed ones
        assertThat(reusedNode1 == node102 || reusedNode1 == node101).isTrue();
        assertThat(reusedNode2 == node102 || reusedNode2 == node101).isTrue();
        assertThat(reusedNode1).isNotEqualTo(reusedNode2);

        verifyIntegrity(mBuffer);
    }

    @Test
    public void testArenaShrinkingWithIsolatedNodes() {
        // Exhaust the 100 preallocated nodes
        List<Integer> preallocated = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            preallocated.add(mManager.allocateNode());
        }

        int node101 = mManager.allocateNode();
        int node102 = mManager.allocateNode();
        int blockerString = mManager.allocateString(100);

        int arenaTopWithBlocker = mManager.getArenaTop();

        // Free blockerString -> mArenaTop shrinks to node102
        mManager.free(blockerString);

        // Free node 101 -> not at the top, goes to mNodeFreeList
        mManager.free(node101);

        // Free node 102 -> at the top! Should shrink mArenaTop, and recursively shrink node 101
        mManager.free(node102);

        // Verify that mArenaTop has rolled back to the level before node 101
        int expectedArenaTop = node101
                - ContentCaptureSingleBufferMemoryManager.BLOCK_HEADER_SIZE_BYTES;
        assertThat(mManager.getArenaTop()).isEqualTo(expectedArenaTop);

        verifyIntegrity(mBuffer);
    }
}
