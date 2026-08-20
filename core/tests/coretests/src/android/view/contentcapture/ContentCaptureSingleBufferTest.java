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

import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.view.autofill.AutofillId;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
public class ContentCaptureSingleBufferTest {

    private static final int BUFFER_SIZE = 1024 * 1024; // 1MB
    private ByteBuffer mBuffer;
    private AutofillIdOffsetMap mNodeMap;
    private AutofillId readParentAutofillId(ByteBuffer buffer, int nodeOffset) {
        int parentOffset = buffer.getInt(nodeOffset + 16); // 16 is OFF_PARENT_OFFSET
        if (parentOffset == 0) return null;
        return ContentCaptureSingleBuffer.readAutofillId(buffer, parentOffset);
    }

    private ContentCaptureSingleBuffer mSection;

    @Before
    public void setUp() {
        mBuffer = ByteBuffer.allocateDirect(BUFFER_SIZE).order(ByteOrder.nativeOrder());
        mNodeMap = new AutofillIdOffsetMap(7);
        SparseBooleanArray textNodes = new SparseBooleanArray();
        SparseArray<AutofillId> changedNodes = new SparseArray<>();
        long nativeAddress = ContentCaptureNativeHelpers.nativeGetDirectBufferAddress(mBuffer);
        mSection = new ContentCaptureSingleBuffer(mBuffer, nativeAddress, mNodeMap, textNodes,
                changedNodes, new SparseBooleanArray(), true);
    }

    @Test
    public void testFullLifecycleAndFlagReset() {
        AutofillId id = new AutofillId(1);
        mSection.startFrame();

        // 1. Insert and update
        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setText("Frame 1");
        props.setBounds(1, 2, 3, 4);
        mSection.nodeAppearedOrChanged(id, props);

        int offset = mNodeMap.get(id);

        // 2. Commit Frame 1
        mSection.generateLookupTables();
        int flags = mBuffer.getInt(offset + ContentCaptureSingleBuffer.OFF_FLAGS);
        assertThat(flags & ContentCaptureSingleBuffer.CHANGE_TEXT).isNotEqualTo(0);

        // 3. Start Frame 2 - transient flags should be cleared
        mSection.startFrame();
        int newFlags = mBuffer.getInt(offset + ContentCaptureSingleBuffer.OFF_FLAGS);
        assertThat(newFlags).isEqualTo(0);

        ContentCaptureSingleBufferMemoryManager.verifyIntegrity(mBuffer);
    }

    @Test
    public void testReviveRemovedNode() {
        AutofillId id = new AutofillId(1);
        mSection.nodeAppearedOrChanged(id, null);
        mSection.generateLookupTables();
        mSection.startFrame(); // Commit insertion

        // Mark for removal
        mBuffer.putInt(mNodeMap.get(id) + ContentCaptureSingleBuffer.OFF_FLAGS,
                ContentCaptureSingleBuffer.CHANGE_REMOVED);

        // Re-insert same ID in same frame
        mSection.nodeAppearedOrChanged(id, null);

        int flags = mBuffer.getInt(mNodeMap.get(id) + ContentCaptureSingleBuffer.OFF_FLAGS);
        assertThat(flags & ContentCaptureSingleBuffer.CHANGE_REMOVED).isEqualTo(0);
    }

    @Test
    public void testUpdateNullOrEmptyTextFreesMemory() {
        AutofillId id = new AutofillId(1);
        mSection.nodeAppearedOrChanged(id, null);

        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setText("Initial Text");
        mSection.nodeAppearedOrChanged(id, props);
        int textPtr1 = mBuffer.getInt(mNodeMap.get(id) + ContentCaptureSingleBuffer.OFF_TEXT_PTR);
        assertThat(textPtr1).isNotEqualTo(0);

        // Update to null
        ContentCaptureNodeProperties propsNull = new ContentCaptureNodeProperties();
        propsNull.setText(null);
        mSection.nodeAppearedOrChanged(id, propsNull);
        int textPtr2 = mBuffer.getInt(mNodeMap.get(id) + ContentCaptureSingleBuffer.OFF_TEXT_PTR);
        assertThat(textPtr2).isEqualTo(0);

        // Verify textPtr1 is now free by trying to allocate something of same size
        int newPtr = mSection.mMemoryManager.allocateString("Initial Text".length() * 2 + 4);
        assertThat(newPtr).isEqualTo(textPtr1); // Should reuse exact same hole

        // Update to empty string
        ContentCaptureNodeProperties propsEmpty = new ContentCaptureNodeProperties();
        propsEmpty.setText("");
        mSection.nodeAppearedOrChanged(id, propsEmpty);
        int textPtr3 = mBuffer.getInt(mNodeMap.get(id) + ContentCaptureSingleBuffer.OFF_TEXT_PTR);
        assertThat(textPtr3).isEqualTo(0);

        ContentCaptureSingleBufferMemoryManager.verifyIntegrity(mBuffer);
    }

    @Test
    public void testMoveNodeParentUpdate() {
        AutofillId child = new AutofillId(1);
        AutofillId parent1 = new AutofillId(10);
        AutofillId parent2 = new AutofillId(20);

        mSection.nodeAppearedOrChanged(parent1, null);
        mSection.nodeAppearedOrChanged(parent2, null);

        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setParentId(parent1);
        mSection.nodeAppearedOrChanged(child, props);
        int offset = mNodeMap.get(child);

        AutofillId readP1 = readParentAutofillId(mBuffer, offset);
        assertThat(readP1.getViewId()).isEqualTo(10);

        // Move to parent 2
        ContentCaptureNodeProperties props2 = new ContentCaptureNodeProperties();
        props2.setParentId(parent2);
        mSection.nodeAppearedOrChanged(child, props2);
        AutofillId readP2 = readParentAutofillId(mBuffer, offset);
        assertThat(readP2.getViewId()).isEqualTo(20);
    }

    @Test
    public void testChunkLinkingChangesLUT_LargeScale() {
        // Entries per chunk is approx (2048 - 8) / 4 = 510.
        // Let's create 600 changed nodes to force 2 chunks.
        for (int i = 0; i < 600; i++) {
            AutofillId id = new AutofillId(1000 + i);
            ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
            props.setBounds(1, 2, 3, 4); // Mark as changed by setting bounds
            mSection.nodeAppearedOrChanged(id, props);
        }

        mSection.generateLookupTables();

        int changesHead = mBuffer.getInt(
                ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                + ContentCaptureSingleBuffer.CHANGES_NODE_OFFSET_LIST_HEAD);
        int countChanges = 0;
        int countChunk = changesHead;
        while (countChunk != 0) {
            countChanges += mBuffer.getInt(countChunk + 4); // CHUNK_HDR_COUNT
            countChunk = mBuffer.getInt(countChunk); // CHUNK_HDR_NEXT
        }
        assertThat(countChanges).isEqualTo(600);

        // Verify head pointer
        int head = mBuffer.getInt(
                ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                + ContentCaptureSingleBuffer.CHANGES_NODE_OFFSET_LIST_HEAD);
        assertThat(head).isNotEqualTo(0);

        // Verify chunk chain
        int chunkCount = 0;
        while (head != 0) {
            chunkCount++;
            head = mBuffer.getInt(head); // CHUNK_HDR_NEXT
        }
        assertThat(chunkCount).isEqualTo(5); // (600 / 126) + 1 = 5 chunks
    }

    @Test
    public void testChunkLinkingTextList_LargeScale() {
        // (1024 - 8) / 4 = 254 pointers per chunk.
        // Create 300 nodes with text.
        for (int i = 0; i < 300; i++) {
            AutofillId id = new AutofillId(2000 + i);
            ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
            props.setText("T");
            mSection.nodeAppearedOrChanged(id, props);
        }

        mSection.generateLookupTables();

        int head = mBuffer.getInt(
                ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                + ContentCaptureSingleBuffer.TEXT_NODE_OFFSET_LIST_HEAD);
        int chunkCount = 0;
        while (head != 0) {
            chunkCount++;
            head = mBuffer.getInt(head);
        }
        assertThat(chunkCount).isEqualTo(3); // (300 / 126) + 1 = 3 chunks
    }

    @Test
    public void testRemovalActuallyFreesMemoryNextFrame() {
        AutofillId id = new AutofillId(1);
        mSection.nodeAppearedOrChanged(id, null);
        int nodeOffset = mNodeMap.get(id);

        mSection.generateLookupTables();
        mSection.startFrame(); // Frame 1 commit

        // Mark for removal in Frame 2
        mSection.removeNode(id);

        // Start Frame 3 - nodeOffset should be freed
        mSection.startFrame();

        // Verify nodeOffset is freed
        assertThat(isPayloadAllocated(nodeOffset)).isFalse();

        ContentCaptureSingleBufferMemoryManager.verifyIntegrity(mBuffer);
    }

    @Test
    public void testAutofillIdSerialization_VirtualCrossCheck() {
        // Test boundary values for Virtual IDs
        AutofillId parent = new AutofillId(5);
        AutofillId testNode = new AutofillId(99);
        mSection.nodeAppearedOrChanged(testNode, null);
        int nodeOffset = mNodeMap.get(testNode);

        // 1. Max Int
        AutofillId vInt = new AutofillId(parent, Integer.MAX_VALUE, 0);
        ContentCaptureSingleBuffer.writeAutofillId(mBuffer, nodeOffset, vInt);
        assertThat(ContentCaptureSingleBuffer.readAutofillId(mBuffer, nodeOffset)
                .getVirtualChildIntId()).isEqualTo(Integer.MAX_VALUE);

        // 2. Negative Int
        AutofillId vNegativeInt = new AutofillId(parent, -1, 0);
        ContentCaptureSingleBuffer.writeAutofillId(mBuffer, nodeOffset, vNegativeInt);
        AutofillId readNegativeInt = ContentCaptureSingleBuffer.readAutofillId(
                mBuffer, nodeOffset);
        assertThat(readNegativeInt.isVirtualInt()).isTrue();
        assertThat(readNegativeInt.getVirtualChildIntId()).isEqualTo(-1);

        // 3. Virtual Long
        long pseudoLong = 0x1234567890ABCDEFL;
        AutofillId vLong = new AutofillId(parent, pseudoLong, 0);
        ContentCaptureSingleBuffer.writeAutofillId(mBuffer, nodeOffset, vLong);
        AutofillId readLong = ContentCaptureSingleBuffer.readAutofillId(mBuffer, nodeOffset);
        assertThat(readLong.isVirtualLong()).isTrue();
        assertThat(readLong.getVirtualChildLongId()).isEqualTo(pseudoLong);
    }

    @Test
    public void testAutofillIdSerialization_VirtualLongSmallValue() {
        AutofillId parent = new AutofillId(5);
        AutofillId testNode = new AutofillId(99);
        mSection.nodeAppearedOrChanged(testNode, null);
        int nodeOffset = mNodeMap.get(testNode);

        // Value fits in 32 bits, but is a Long ID
        long smallLong = 42L;
        AutofillId vLong = new AutofillId(parent, smallLong, 0);

        ContentCaptureSingleBuffer.writeAutofillId(mBuffer, nodeOffset, vLong);
        AutofillId readLong = ContentCaptureSingleBuffer.readAutofillId(mBuffer, nodeOffset);

        assertThat(readLong.isVirtualLong()).isTrue();
        assertThat(readLong.getVirtualChildLongId()).isEqualTo(smallLong);
        assertThat(readLong).isEqualTo(vLong);
    }

    @Test
    public void testSharedMemoryOOM_TextUpdate() {
        // Allocate a huge string that almost fills the buffer
        AutofillId id = new AutofillId(1);
        mSection.nodeAppearedOrChanged(id, null);

        StringBuilder bigStr = new StringBuilder();
        bigStr.append("A".repeat((BUFFER_SIZE / 3) - 100));

        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setText(bigStr.toString());
        mSection.nodeAppearedOrChanged(id, props);

        // Now try another huge update that would exceed total capacity
        ContentCaptureNodeProperties propsLarge = new ContentCaptureNodeProperties();
        propsLarge.setText(bigStr.toString() + bigStr.toString());
        org.junit.Assert.assertThrows(
                ContentCaptureSingleBuffer.ContentCaptureOutOfMemory.class,
                () -> mSection.nodeAppearedOrChanged(id, propsLarge));

        ContentCaptureSingleBufferMemoryManager.verifyIntegrity(mBuffer);
    }

    @Test
    public void testEmptyFrameDoesNotLeak() {
        mSection.startFrame();
        mSection.generateLookupTables();

        assertThat(mBuffer.getInt(
                ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                + ContentCaptureSingleBuffer.CHANGES_NODE_OFFSET_LIST_HEAD)).isEqualTo(0);

        ContentCaptureSingleBufferMemoryManager.verifyIntegrity(mBuffer);
    }

    @Test
    public void testNodeAppearedOrChanged_createsPlaceholderIfParentNotAdded() {
        AutofillId child = new AutofillId(1);
        AutofillId parent = new AutofillId(10);

        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setParentId(parent);

        // Insert child with non-existent parent
        mSection.nodeAppearedOrChanged(child, props);

        // Verify parent is implicitly created as placeholder
        int parentOffset = mNodeMap.get(parent);
        assertThat(parentOffset).isNotEqualTo(-1);

        int parentFlags = mBuffer.getInt(parentOffset + ContentCaptureSingleBuffer.OFF_FLAGS);
        assertThat((parentFlags & ContentCaptureSingleBuffer.FLAG_PLACEHOLDER)).isNotEqualTo(0);

        // Verify child is linked to parent placeholder
        int childOffset = mNodeMap.get(child);
        AutofillId linkedParent = readParentAutofillId(mBuffer, childOffset);
        assertThat(linkedParent).isEqualTo(parent);
    }

    @Test
    public void testUpdateNullOrEmptyContentDescriptionFreesMemory() {
        AutofillId id = new AutofillId(1);
        mSection.nodeAppearedOrChanged(id, null);

        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setContentDescription("Initial Desc");
        mSection.nodeAppearedOrChanged(id, props);

        // OFF_CONTENT_DESCRIPTION_PTR is 36
        int cdPtr1 = mBuffer.getInt(
                mNodeMap.get(id) + ContentCaptureSingleBuffer.OFF_CONTENT_DESCRIPTION_PTR);
        assertThat(cdPtr1).isNotEqualTo(0);

        // Update to null
        ContentCaptureNodeProperties propsNull = new ContentCaptureNodeProperties();
        propsNull.setContentDescription(null);
        mSection.nodeAppearedOrChanged(id, propsNull);
        int cdPtr2 = mBuffer.getInt(
                mNodeMap.get(id) + ContentCaptureSingleBuffer.OFF_CONTENT_DESCRIPTION_PTR);
        assertThat(cdPtr2).isEqualTo(0);

        // Verify cdPtr1 is now free by trying to allocate something of same size
        int newPtr = mSection.mMemoryManager.allocateString("Initial Desc".length() * 2 + 4);
        assertThat(newPtr).isEqualTo(cdPtr1);

        ContentCaptureSingleBufferMemoryManager.verifyIntegrity(mBuffer);
    }

    @Test
    public void testAutofillIdWithSessionId() {
        AutofillId testNode = new AutofillId(99);
        mSection.nodeAppearedOrChanged(testNode, null);
        int nodeOffset = mNodeMap.get(testNode);

        // Create AutofillId with SessionId
        // AutofillId(AutofillId parent, long virtualId, int sessionId)
        AutofillId idWithSession = new AutofillId(new AutofillId(1), 2L, 3);

        ContentCaptureSingleBuffer.writeAutofillId(mBuffer, nodeOffset, idWithSession);
        AutofillId readId = ContentCaptureSingleBuffer.readAutofillId(
                mBuffer, nodeOffset);

        assertThat(readId.getSessionId()).isEqualTo(3);
        assertThat(readId.getViewId()).isEqualTo(1);
        assertThat(readId.getVirtualChildLongId()).isEqualTo(2L);
    }

    @Test
    public void testSameFrameInsertAndRemoveFreesMemoryInstantly() {
        AutofillId id = new AutofillId(1);
        mSection.nodeAppearedOrChanged(id, null);
        int nodeOffset = mNodeMap.get(id);

        // Remove it in the SAME frame (uncommitted)
        mSection.removeNode(id);

        // Verify it was freed instantly
        assertThat(isPayloadAllocated(nodeOffset)).isFalse();

        // Verify it is removed from nodeMap
        assertThat(mNodeMap.get(id)).isEqualTo(-1);

        ContentCaptureSingleBufferMemoryManager.verifyIntegrity(mBuffer);
    }

    @Test
    public void testRemovalDeallocatesNestedTextAndContentDescription() {
        AutofillId id = new AutofillId(1);
        mSection.nodeAppearedOrChanged(id, null);
        int nodeOffset = mNodeMap.get(id);

        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setText("Some Text");
        props.setContentDescription("Some Desc");
        mSection.nodeAppearedOrChanged(id, props);

        int textPtr = mBuffer.getInt(nodeOffset + ContentCaptureSingleBuffer.OFF_TEXT_PTR);
        int cdPtr = mBuffer.getInt(
                nodeOffset + ContentCaptureSingleBuffer.OFF_CONTENT_DESCRIPTION_PTR);
        assertThat(textPtr).isNotEqualTo(0);
        assertThat(cdPtr).isNotEqualTo(0);

        mSection.generateLookupTables();
        mSection.startFrame(); // Frame 1 committed

        // Remove in Frame 2
        mSection.removeNode(id);

        // Commit Frame 2 (triggers deallocation in startFrame of next frame)
        mSection.startFrame();

        // Verify node, text, and content description are all deallocated
        assertThat(isPayloadAllocated(nodeOffset)).isFalse();
        assertThat(isPayloadAllocated(textPtr)).isFalse();
        assertThat(isPayloadAllocated(cdPtr)).isFalse();

        ContentCaptureSingleBufferMemoryManager.verifyIntegrity(mBuffer);
    }

    @Test
    public void testInsertNode_nullParentClearsExistingParent() {
        AutofillId child = new AutofillId(1);
        AutofillId parent = new AutofillId(2);

        mSection.nodeAppearedOrChanged(parent, null);

        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setParentId(parent);
        mSection.nodeAppearedOrChanged(child, props);

        int offset = mNodeMap.get(child);
        assertThat(readParentAutofillId(mBuffer, offset))
                .isEqualTo(parent);

        // Call nodeAppearedOrChanged with null parent to clear it
        ContentCaptureNodeProperties propsNull = new ContentCaptureNodeProperties();
        propsNull.setParentId(null);
        mSection.nodeAppearedOrChanged(child, propsNull);
        assertThat(readParentAutofillId(mBuffer, offset))
                .isNull();
    }

    @Test
    public void testInsertNode_preservesVirtualLongFlags() {
        AutofillId virtualLongId = new AutofillId(new AutofillId(1), 1234567890123L, 3);
        mSection.nodeAppearedOrChanged(virtualLongId, null);
        int offset = mNodeMap.get(virtualLongId);

        AutofillId readId = ContentCaptureSingleBuffer.readAutofillId(mBuffer, offset);
        assertThat(readId).isEqualTo(virtualLongId);
        assertThat(readId.isVirtualLong()).isTrue();
        assertThat(readId.getVirtualChildLongId()).isEqualTo(1234567890123L);
    }

    @Test
    public void testStartFrame_preservesVirtualLongFlags() {
        AutofillId virtualLongId = new AutofillId(new AutofillId(1), 1234567890123L, 3);
        mSection.nodeAppearedOrChanged(virtualLongId, null);
        int offset = mNodeMap.get(virtualLongId);

        mSection.startFrame(); // Trigger naturalization

        AutofillId readId = ContentCaptureSingleBuffer.readAutofillId(mBuffer, offset);
        assertThat(readId).isEqualTo(virtualLongId);
        assertThat(readId.isVirtualLong()).isTrue();
    }

    @Test
    public void testUpdateText_noDoublePrefixAllocationWaste() {
        AutofillId id = new AutofillId(1);
        mSection.nodeAppearedOrChanged(id, null);

        // "Hello" -> 5 characters -> 10 bytes sizeBytes.
        // String payload size: 4 (length prefix) + 10 (bytes) = 14.
        // Block size: 14 + 8 (overhead) = 22.
        // Aligned block size: align(22) = 24.
        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setText("Hello");
        mSection.nodeAppearedOrChanged(id, props);

        int textPtr = mBuffer.getInt(mNodeMap.get(id) + ContentCaptureSingleBuffer.OFF_TEXT_PTR);
        int blockSize = ContentCaptureSingleBufferMemoryManager.getBlockSize(mBuffer, textPtr);

        assertThat(blockSize).isEqualTo(24); // Would be 32 bytes if double prefix was present
    }

    private boolean isPayloadAllocated(int targetOffset) {
        int arenaStart = ContentCaptureSingleBufferMemoryManager.getArenaStart(mBuffer);
        int arenaTop = mBuffer.getInt(ContentCaptureSingleBufferMemoryManager.HEADER_ARENA_TOP);
        if (targetOffset - ContentCaptureSingleBufferMemoryManager
                .BLOCK_HEADER_SIZE_BYTES >= arenaTop) {
            return false; // Outside arena
        }
        int offset = arenaStart;
        while (offset != 0 && offset < arenaTop) {
            int payload = ContentCaptureSingleBufferMemoryManager
                    .getNextAllocatedPayload(mBuffer, offset);
            if (payload == 0) break;
            if (payload == targetOffset) {
                return true;
            }
            int size = ContentCaptureSingleBufferMemoryManager.getBlockSize(mBuffer, payload);
            offset = payload - ContentCaptureSingleBufferMemoryManager
                    .BLOCK_HEADER_SIZE_BYTES + size;
        }
        return false;
    }

    @Test
    public void testChunkListRecyclingAvoidsAllocations() {
        // 1. Create large number of text nodes and changes to force multiple chunks.
        // TEXT_PTRS_PER_CHUNK is 254. Let's create 299 text nodes and 1 non-text node
        // (300 nodes total).
        for (int i = 0; i < 299; i++) {
            AutofillId id = new AutofillId(5000 + i);
            ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
            props.setText("T");
            props.setBounds(1, 2, 3, 4);
            mSection.nodeAppearedOrChanged(id, props);
        }
        AutofillId nonTextId = new AutofillId(5299);
        ContentCaptureNodeProperties nonTextProps = new ContentCaptureNodeProperties();
        nonTextProps.setBounds(1, 2, 3, 4);
        mSection.nodeAppearedOrChanged(nonTextId, nonTextProps);

        // 2. Generate indices for Frame 1. This allocates the initial chunks.
        mSection.generateLookupTables();

        // Check that chunks are allocated (head pointers are non-zero)
        int textHead = mBuffer.getInt(
                ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                + ContentCaptureSingleBuffer.TEXT_NODE_OFFSET_LIST_HEAD);
        int changesHead = mBuffer.getInt(
                ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                + ContentCaptureSingleBuffer.CHANGES_NODE_OFFSET_LIST_HEAD);
        assertThat(textHead).isNotEqualTo(0);
        assertThat(changesHead).isNotEqualTo(0);

        // Record the arena top after Frame 1 allocations
        int arenaTopAfterFrame1 = mSection.mMemoryManager.getArenaTop();

        // 3. Start Frame 2. This resets changed nodes and clears mTextDirty.
        mSection.startFrame();

        // Mark the same 300 nodes as changed again.
        for (int i = 0; i < 299; i++) {
            AutofillId id = new AutofillId(5000 + i);
            ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
            props.setBounds(1, 2, 3, 4);
            mSection.nodeAppearedOrChanged(id, props);
        }
        // For the non-text node, update its text to empty string.
        // This will trigger mTextDirty = true without allocating new memory in Frame 2.
        ContentCaptureNodeProperties emptyTextProps = new ContentCaptureNodeProperties();
        emptyTextProps.setBounds(1, 2, 3, 4);
        emptyTextProps.setText("");
        mSection.nodeAppearedOrChanged(nonTextId, emptyTextProps);

        // 4. Generate indices for Frame 2.
        mSection.generateLookupTables();

        // 5. Verify that no new memory was allocated for chunks!
        int arenaTopAfterFrame2 = mSection.mMemoryManager.getArenaTop();
        assertThat(arenaTopAfterFrame2).isEqualTo(arenaTopAfterFrame1);

        changesHead = mBuffer.getInt(
                ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                + ContentCaptureSingleBuffer.CHANGES_NODE_OFFSET_LIST_HEAD);
        int countChanges = 0;
        int countChunk = changesHead;
        while (countChunk != 0) {
            countChanges += mBuffer.getInt(countChunk + 4); // CHUNK_HDR_COUNT
            countChunk = mBuffer.getInt(countChunk); // CHUNK_HDR_NEXT
        }
        assertThat(countChanges).isEqualTo(300);

        int countTextNodes = 0;
        int chunk = textHead;
        while (chunk != 0) {
            countTextNodes += mBuffer.getInt(chunk + 4); // CHUNK_HDR_COUNT
            chunk = mBuffer.getInt(chunk); // CHUNK_HDR_NEXT
        }
        assertThat(countTextNodes).isEqualTo(299);

        ContentCaptureSingleBufferMemoryManager.verifyIntegrity(mBuffer);
    }

    @Test
    public void testRootNodesLookupTable() {
        AutofillId root1 = new AutofillId(1);
        AutofillId root2 = new AutofillId(2);
        AutofillId child = new AutofillId(3);

        mSection.nodeAppearedOrChanged(root1, null);
        mSection.nodeAppearedOrChanged(root2, null);

        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setParentId(root1);
        mSection.nodeAppearedOrChanged(child, props);

        mSection.generateLookupTables();

        int head = mBuffer.getInt(
                ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                + ContentCaptureSingleBuffer.ROOT_NODE_OFFSET_LIST_HEAD);
        assertThat(head).isNotEqualTo(0);

        int count = mBuffer.getInt(head + 4); // CHUNK_HDR_COUNT
        assertThat(count).isEqualTo(2);

        int offset1 = mBuffer.getInt(head + 8);
        int offset2 = mBuffer.getInt(head + 12);

        AutofillId readId1 = ContentCaptureSingleBuffer.readAutofillId(mBuffer, offset1);
        AutofillId readId2 = ContentCaptureSingleBuffer.readAutofillId(mBuffer, offset2);

        // Order might depend on SparseBooleanArray keys (which are offsets)
        assertThat(java.util.Arrays.asList(readId1, readId2)).containsExactly(root1, root2);
    }

    @Test
    public void testRootNodesListDirtyOptimization() {
        AutofillId root1 = new AutofillId(1);
        mSection.nodeAppearedOrChanged(root1, null);
        mSection.generateLookupTables();

        // 1. Property update only (no root change)
        mSection.startFrame();
        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setText("Updated Text");
        mSection.nodeAppearedOrChanged(root1, props);

        int head = mBuffer.getInt(
                ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                + ContentCaptureSingleBuffer.ROOT_NODE_OFFSET_LIST_HEAD);
        mBuffer.putInt(head + 4, 999); // Corrupt count to verify write bypass

        mSection.generateLookupTables();
        assertThat(mBuffer.getInt(head + 4)).isEqualTo(999); // Should remain 999 (skipped)

        // 2. Add a new root (root change)
        mSection.startFrame();
        AutofillId root2 = new AutofillId(2);
        mSection.nodeAppearedOrChanged(root2, null);
        mSection.generateLookupTables();

        // Should have been rewritten, so count should be updated (to 2)
        head = mBuffer.getInt(
                ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                + ContentCaptureSingleBuffer.ROOT_NODE_OFFSET_LIST_HEAD);
        assertThat(mBuffer.getInt(head + 4)).isEqualTo(2); // Restored and updated
    }

    @Test
    public void testDoubleRemoveReturnsFalse() {
        AutofillId id = new AutofillId(1);
        mSection.nodeAppearedOrChanged(id, null);
        mSection.generateLookupTables();
        mSection.startFrame(); // Commit

        assertThat(mSection.removeNode(id)).isTrue();
        assertThat(mSection.removeNode(id)).isFalse(); // Already removed
    }

    @Test
    public void testReviveRemovedNodeWithProperties() {
        AutofillId id = new AutofillId(1);
        mSection.nodeAppearedOrChanged(id, null);
        mSection.generateLookupTables();
        mSection.startFrame(); // Commit

        mSection.removeNode(id);

        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setText("Revived Text");
        mSection.nodeAppearedOrChanged(id, props);

        int offset = mNodeMap.get(id);
        int flags = mBuffer.getInt(offset + ContentCaptureSingleBuffer.OFF_FLAGS);
        assertThat(flags & ContentCaptureSingleBuffer.CHANGE_REMOVED).isEqualTo(0);
        assertThat(flags & ContentCaptureSingleBuffer.CHANGE_TEXT).isNotEqualTo(0);

        int textPtr = mBuffer.getInt(offset + ContentCaptureSingleBuffer.OFF_TEXT_PTR);
        assertThat(textPtr).isNotEqualTo(0);
    }
}
