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

import android.view.autofill.AutofillId;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ContentCaptureFrameTest {

    private static final int BUFFER_SIZE = 1024 * 1024; // 1MB
    private ByteBuffer mBuffer;
    private ContentCaptureDoubleBuffer mProducer;
    private ContentCaptureDoubleBuffer mConsumer;

    @Before
    public void setUp() {
        mBuffer = ByteBuffer.allocateDirect(BUFFER_SIZE).order(ByteOrder.nativeOrder());
        for (int i = 0; i < BUFFER_SIZE; i++) {
            mBuffer.put(i, (byte) 0);
        }
        mBuffer.clear();

        mProducer = ContentCaptureDoubleBuffer.create(mBuffer);
        mConsumer = ContentCaptureDoubleBuffer.attach(mBuffer);
    }

    private LocalContentCaptureFrame createLocalFrame() {
        try (SharedContentCaptureFrame sharedFrame = mConsumer.beginRead()) {
            assertThat(sharedFrame).isNotNull();
            return sharedFrame.copy();
        }
    }

    @Test
    public void testGetVersion() {
        AutofillId id = new AutofillId(1);
        mProducer.nodeAppearedOrChanged(id, null);
        mProducer.commitFrame();

        LocalContentCaptureFrame frame = createLocalFrame();
        assertThat(frame.getVersion()).isEqualTo(mConsumer.getVersion());
    }

    @Test
    public void testGetRootNodes() {
        AutofillId root1 = new AutofillId(1);
        AutofillId root2 = new AutofillId(2);
        AutofillId child = new AutofillId(root1, 3, 0);

        mProducer.nodeAppearedOrChanged(root1, null);
        mProducer.nodeAppearedOrChanged(root2, null);

        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setParentId(root1);
        mProducer.nodeAppearedOrChanged(child, props);

        mProducer.commitFrame();

        LocalContentCaptureFrame frame = createLocalFrame();
        assertThat(frame.getRootNodeListSize()).isEqualTo(2);

        int offset1 = frame.getRootNodeListItemOffset(0);
        int offset2 = frame.getRootNodeListItemOffset(1);
        assertThat(offset1).isNotEqualTo(0);
        assertThat(offset2).isNotEqualTo(0);

        ContentCaptureFrame.Cursor cursor1 = frame.createCursor(offset1);
        ContentCaptureFrame.Cursor cursor2 = frame.createCursor(offset2);
        assertThat(java.util.Arrays.asList(cursor1.getAutofillId(), cursor2.getAutofillId()))
                .containsExactly(root1, root2);
    }

    @Test
    public void testGetTextNodes() {
        AutofillId id1 = new AutofillId(1);
        AutofillId id2 = new AutofillId(2);

        ContentCaptureNodeProperties props1 = new ContentCaptureNodeProperties();
        props1.setText("Hello text");
        mProducer.nodeAppearedOrChanged(id1, props1);

        mProducer.nodeAppearedOrChanged(id2, null);

        mProducer.commitFrame();

        LocalContentCaptureFrame frame = createLocalFrame();
        assertThat(frame.getTextNodeListSize()).isEqualTo(1);

        int textOffset = frame.getTextNodeListItemOffset(0);
        assertThat(textOffset).isNotEqualTo(0);

        ContentCaptureFrame.Cursor cursor = frame.createCursor(textOffset);
        assertThat(cursor.getAutofillId()).isEqualTo(id1);
    }

    @Test
    public void testGetChangedNodes() {
        AutofillId id1 = new AutofillId(1);
        AutofillId id2 = new AutofillId(2);

        mProducer.nodeAppearedOrChanged(id1, null);
        mProducer.nodeAppearedOrChanged(id2, null);
        mProducer.commitFrame();

        ContentCaptureNodeProperties props2 = new ContentCaptureNodeProperties();
        props2.setBounds(10, 20, 30, 40);
        mProducer.nodeAppearedOrChanged(id2, props2);
        mProducer.commitFrame();

        LocalContentCaptureFrame frame = createLocalFrame();
        assertThat(frame.getChangedNodeListSize()).isEqualTo(1);

        int changedOffset = frame.getChangedNodeListItemOffset(0);
        assertThat(changedOffset).isNotEqualTo(0);

        ContentCaptureFrame.Cursor cursor = frame.createCursor(changedOffset);
        assertThat(cursor.getAutofillId()).isEqualTo(id2);
    }

    @Test
    public void testCreateCursor() {
        AutofillId id = new AutofillId(1);
        mProducer.nodeAppearedOrChanged(id, null);
        mProducer.commitFrame();

        LocalContentCaptureFrame frame = createLocalFrame();
        int rootOffset = frame.getRootNodeListItemOffset(0);

        ContentCaptureFrame.Cursor cursor = frame.createCursor(rootOffset);
        assertThat(cursor).isNotNull();
        assertThat(cursor.getAutofillId()).isEqualTo(id);

        Assert.assertThrows(IllegalArgumentException.class, () -> frame.createCursor(0));
        Assert.assertThrows(IllegalArgumentException.class,
                () -> frame.createCursor(BUFFER_SIZE * 2));
        Assert.assertThrows(IllegalArgumentException.class,
                () -> frame.createCursor(rootOffset + 1));
    }





    @Test
    public void testIsActive() {
        AutofillId id = new AutofillId(1);
        mProducer.nodeAppearedOrChanged(id, null);
        mProducer.commitFrame();

        LocalContentCaptureFrame frame = createLocalFrame();
        assertThat(frame.isActive()).isTrue();
        frame.checkIsActive();
    }

    @Test
    public void testGetSingleBuffer() {
        AutofillId id = new AutofillId(1);
        mProducer.nodeAppearedOrChanged(id, null);
        mProducer.commitFrame();

        LocalContentCaptureFrame frame = createLocalFrame();
        assertThat(frame.getSingleBuffer()).isNotNull();
    }

    @Test
    public void testListCycleDetection() {
        AutofillId root1 = new AutofillId(1);
        AutofillId root2 = new AutofillId(2);

        mProducer.nodeAppearedOrChanged(root1, null);
        mProducer.nodeAppearedOrChanged(root2, null);
        mProducer.commitFrame();

        LocalContentCaptureFrame frame = createLocalFrame();

        ByteBuffer buffer = frame.getSingleBuffer().getBuffer();
        // Root Node List Head offset is 16 (8 bytes allocator header + 8 bytes root list head
        // offset)
        int rootHeadOffset = 16;

        int firstChunkOffset = buffer.getInt(rootHeadOffset);
        assertThat(firstChunkOffset).isNotEqualTo(0);

        // Make the next pointer of the first chunk point to itself (circular reference)
        buffer.putInt(firstChunkOffset, firstChunkOffset);

        // Validate that getRootNodeListSize() detects the cycle and throws IllegalArgumentException
        Assert.assertThrows(IllegalArgumentException.class, () -> frame.getRootNodeListSize());

        // Validate that getRootNodeListItemOffset() also detects the cycle and throws
        // IllegalArgumentException when traversing beyond the first chunk
        Assert.assertThrows(IllegalArgumentException.class,
                () -> frame.getRootNodeListItemOffset(5));
    }

    @Test
    public void testListInvalidChunkOffsetDetection() {
        AutofillId root1 = new AutofillId(1);
        mProducer.nodeAppearedOrChanged(root1, null);
        mProducer.commitFrame();

        LocalContentCaptureFrame frame = createLocalFrame();
        ByteBuffer buffer = frame.getSingleBuffer().getBuffer();
        // Root Node List Head offset is 16 (8 bytes allocator header + 8 bytes root list head
        // offset)
        int rootHeadOffset = 16;

        int firstChunkOffset = buffer.getInt(rootHeadOffset);
        assertThat(firstChunkOffset).isNotEqualTo(0);

        // Make the next pointer of the first chunk point to an out of bounds offset (e.g.,
        // capacity * 2)
        buffer.putInt(firstChunkOffset, BUFFER_SIZE * 2);

        // Validate that it throws IllegalArgumentException due to out-of-bounds offset
        Assert.assertThrows(IllegalArgumentException.class, () -> frame.getRootNodeListSize());
    }

    @Test
    public void testNodeOffsetList_maliciousCount_throwsIllegalArgumentException() {
        AutofillId root1 = new AutofillId(1);
        mProducer.nodeAppearedOrChanged(root1, null);
        mProducer.commitFrame();

        LocalContentCaptureFrame frame = createLocalFrame();
        ByteBuffer buffer = frame.getSingleBuffer().getBuffer();
        int rootHeadOffset = 16;
        int firstChunkOffset = buffer.getInt(rootHeadOffset);

        // Put a maliciously large count in the NodeOffsetList chunk
        buffer.putInt(firstChunkOffset + 4, Integer.MAX_VALUE);

        Assert.assertThrows(IllegalArgumentException.class, () -> frame.getRootNodeListSize());
    }
}
