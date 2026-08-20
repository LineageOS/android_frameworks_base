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

import android.graphics.Rect;
import android.os.Parcel;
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
public class ContentCaptureFrameCursorTest {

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

    @Test
    public void testCursor_traversalAndStringReading() {
        AutofillId rootId = new AutofillId(100);
        AutofillId child1Id = new AutofillId(rootId, 1, 10);
        AutofillId child2Id = new AutofillId(rootId, 2, 10);

        // 1. Write structure using Producer
        ContentCaptureNodeProperties propsRoot = new ContentCaptureNodeProperties();
        propsRoot.setBounds(0, 0, 1000, 2000);
        mProducer.nodeAppearedOrChanged(rootId, propsRoot);
        ContentCaptureNodeProperties props1 = new ContentCaptureNodeProperties();
        props1.setParentId(rootId);
        props1.setText("Child 1 Text");
        mProducer.nodeAppearedOrChanged(child1Id, props1);
        ContentCaptureNodeProperties props2 = new ContentCaptureNodeProperties();
        props2.setParentId(rootId);
        props2.setContentDescription("Child 2 Content Description");
        mProducer.nodeAppearedOrChanged(child2Id, props2);

        boolean committed = mProducer.commitFrame();
        assertThat(committed).isTrue();

        // 2. Read and verify using Consumer
        try (SharedContentCaptureFrame reader = mConsumer.beginRead()) {
            assertThat(reader).isNotNull();

            // Verify Root Node list size
            assertThat(reader.getRootNodeListSize()).isEqualTo(1);

            // Verify Root Node
            int rootIdx = reader.getRootNodeListItemOffset(0);
            assertThat(rootIdx).isNotEqualTo(0);

            ContentCaptureFrame.Cursor cursor = reader.createCursor(rootIdx);
            assertThat(cursor).isNotNull();
            assertThat(cursor.isValid()).isTrue();
            Rect bounds = new Rect();
            cursor.getBounds(bounds);
            assertThat(bounds.left).isEqualTo(0);
            assertThat(bounds.top).isEqualTo(0);
            assertThat(bounds.right).isEqualTo(1000);
            assertThat(bounds.bottom).isEqualTo(2000);
            assertThat(cursor.moveToParent()).isFalse();
            assertThat(cursor.getAutofillId()).isEqualTo(rootId);

            // Verify Child 1
            boolean hasFirstChild = cursor.moveToFirstChild();
            assertThat(hasFirstChild).isTrue();
            int child1Offset = cursor.getOffset();
            assertThat(cursor.moveToParent()).isTrue();
            assertThat(cursor.getAutofillId()).isEqualTo(rootId);
            cursor.moveToOffset(child1Offset);
            assertThat(cursor.getAutofillId()).isEqualTo(child1Id);

            ContentCaptureFrameCharSequence seq1 = new ContentCaptureFrameCharSequence();
            cursor.readText(seq1);
            assertThat(seq1.toString()).isEqualTo("Child 1 Text");

            // Verify Child 2
            boolean hasNextSibling = cursor.moveToNextSibling();
            assertThat(hasNextSibling).isTrue();
            int child2Offset = cursor.getOffset();
            assertThat(cursor.moveToParent()).isTrue();
            assertThat(cursor.getAutofillId()).isEqualTo(rootId);
            cursor.moveToOffset(child2Offset);
            assertThat(cursor.getAutofillId()).isEqualTo(child2Id);

            ContentCaptureFrameCharSequence seq2 = new ContentCaptureFrameCharSequence();
            cursor.readContentDescription(seq2);
            assertThat(seq2.toString()).isEqualTo("Child 2 Content Description");

            // No more siblings
            assertThat(cursor.moveToNextSibling()).isFalse();
        }
    }

    @Test
    public void testCursorIndependence() throws Exception {
        AutofillId rootId = new AutofillId(1);
        AutofillId child1Id = new AutofillId(rootId, 1, 10);

        mProducer.nodeAppearedOrChanged(rootId, null);
        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setParentId(rootId);
        mProducer.nodeAppearedOrChanged(child1Id, props);
        mProducer.commitFrame();

        try (SharedContentCaptureFrame reader = mConsumer.beginRead()) {
            assertThat(reader).isNotNull();
            int rootIdx = reader.getRootNodeListItemOffset(0);

            // Create two cursors
            ContentCaptureFrame.Cursor cursor1 = reader.createCursor(rootIdx);
            ContentCaptureFrame.Cursor cursor2 = reader.createCursor(rootIdx);

            assertThat(cursor1).isNotSameInstanceAs(cursor2);

            // Move cursor1 to child, cursor2 should remain on root
            assertThat(cursor1.moveToFirstChild()).isTrue();
            assertThat(cursor1.getAutofillId()).isEqualTo(child1Id);
            assertThat(cursor2.getAutofillId()).isEqualTo(rootId);

            // Move cursor2 to child, they should both be on child
            assertThat(cursor2.moveToFirstChild()).isTrue();
            assertThat(cursor2.getAutofillId()).isEqualTo(child1Id);
        }
    }

    @Test
    public void testCursorThrowsOnInvalidOffsets() throws Exception {
        AutofillId rootId = new AutofillId(1);
        mProducer.nodeAppearedOrChanged(rootId, null);
        mProducer.commitFrame();

        try (SharedContentCaptureFrame reader = mConsumer.beginRead()) {
            assertThat(reader).isNotNull();

            // 1. Out of bounds offset (too low)
            try {
                reader.createCursor(0);
                Assert.fail("Expected IllegalArgumentException for offset 0");
            } catch (IllegalArgumentException expected) {
                // expected
            }

            // 2. Out of bounds offset (too high)
            try {
                reader.createCursor(BUFFER_SIZE * 2);
                Assert.fail("Expected IllegalArgumentException for out-of-bounds offset");
            } catch (IllegalArgumentException expected) {
                // expected
            }

            // 3. Unaligned offset
            int rootIdx = reader.getRootNodeListItemOffset(0);
            try {
                reader.createCursor(rootIdx + 1);
                Assert.fail("Expected IllegalArgumentException for unaligned offset");
            } catch (IllegalArgumentException expected) {
                // expected
            }

            // 4. Offset pointing to global header area
            try {
                reader.createCursor(16); // Inside misc/global header
                Assert.fail("Expected IllegalArgumentException for header area offset");
            } catch (IllegalArgumentException expected) {
                // expected
            }
        }
    }

    @Test
    public void testCursorThrowsWhenFrameClosed() throws Exception {
        AutofillId rootId = new AutofillId(1);
        mProducer.nodeAppearedOrChanged(rootId, null);
        mProducer.commitFrame();

        ContentCaptureFrame.Cursor cursor;
        try (SharedContentCaptureFrame reader = mConsumer.beginRead()) {
            int rootIdx = reader.getRootNodeListItemOffset(0);
            cursor = reader.createCursor(rootIdx);
            assertThat(cursor.getAutofillId()).isEqualTo(rootId);
        } // reader is closed here

        // Calling isValid() after the frame is closed should safely return false without throwing
        assertThat(cursor.isValid()).isFalse();

        // Attempting to use cursor navigation/reading after frame is closed should throw
        try {
            cursor.getAutofillId();
            Assert.fail("Expected IllegalStateException on closed frame");
        } catch (IllegalStateException expected) {
            // expected
        }

        try {
            cursor.moveToFirstChild();
            Assert.fail("Expected IllegalStateException on closed frame");
        } catch (IllegalStateException expected) {
            // expected
        }
    }

    @Test
    public void testCursorTextCharSequenceLifecycle() throws Exception {
        AutofillId rootId = new AutofillId(1);
        AutofillId child1Id = new AutofillId(rootId, 1, 10);

        mProducer.nodeAppearedOrChanged(rootId, null);
        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setParentId(rootId);
        props.setText("Hello World");
        mProducer.nodeAppearedOrChanged(child1Id, props);
        mProducer.commitFrame();

        ContentCaptureFrameCharSequence seq = new ContentCaptureFrameCharSequence();

        try (SharedContentCaptureFrame reader = mConsumer.beginRead()) {
            int rootIdx = reader.getRootNodeListItemOffset(0);
            ContentCaptureFrame.Cursor cursor = reader.createCursor(rootIdx);
            assertThat(cursor.moveToFirstChild()).isTrue();

            cursor.readText(seq);
            assertThat(seq.toString()).isEqualTo("Hello World");
            assertThat(seq.length()).isEqualTo(11);
        }

        try {
            seq.length();
            Assert.fail("Expected IllegalStateException for length()");
        } catch (IllegalStateException expected) {
            // expected
        }

        try {
            seq.charAt(0);
            Assert.fail("Expected IllegalStateException for charAt()");
        } catch (IllegalStateException expected) {
            // expected
        }

        try {
            seq.toString();
            Assert.fail("Expected IllegalStateException for toString()");
        } catch (IllegalStateException expected) {
            // expected
        }
    }

    @Test
    public void testLocalContentCaptureFrameClone() throws Exception {
        AutofillId rootId = new AutofillId(100);
        AutofillId child1Id = new AutofillId(rootId, 1, 10);

        mProducer.nodeAppearedOrChanged(rootId, null);
        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setParentId(rootId);
        props.setText("Hello Clone");
        mProducer.nodeAppearedOrChanged(child1Id, props);
        mProducer.commitFrame();

        LocalContentCaptureFrame clonedFrame;
        ContentCaptureFrameCharSequence seq = new ContentCaptureFrameCharSequence();

        try (SharedContentCaptureFrame originalFrame = mConsumer.beginRead()) {
            assertThat(originalFrame).isNotNull();
            clonedFrame = originalFrame.copy();
            assertThat(clonedFrame).isNotNull();
        }

        // Verify cloned frame is independent and can be traversed
        int rootIdx = clonedFrame.getRootNodeListItemOffset(0);
        ContentCaptureFrame.Cursor cursor = clonedFrame.createCursor(rootIdx);
        assertThat(cursor.getAutofillId()).isEqualTo(rootId);
        assertThat(cursor.moveToFirstChild()).isTrue();
        assertThat(cursor.getAutofillId()).isEqualTo(child1Id);

        cursor.readText(seq);
        assertThat(seq.toString()).isEqualTo("Hello Clone");
    }

    @Test
    public void testLocalContentCaptureFrameParcelable() throws Exception {
        AutofillId rootId = new AutofillId(100);
        AutofillId child1Id = new AutofillId(rootId, 1, 10);

        mProducer.nodeAppearedOrChanged(rootId, null);
        ContentCaptureNodeProperties props = new ContentCaptureNodeProperties();
        props.setParentId(rootId);
        props.setText("Hello Parcel");
        mProducer.nodeAppearedOrChanged(child1Id, props);
        mProducer.commitFrame();

        LocalContentCaptureFrame originalFrame;
        try (SharedContentCaptureFrame sharedFrame = mConsumer.beginRead()) {
            assertThat(sharedFrame).isNotNull();
            originalFrame = sharedFrame.copy();
            assertThat(originalFrame).isNotNull();
        }

        // Parcel and unparcel
        Parcel parcel = Parcel.obtain();
        try {
            originalFrame.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            LocalContentCaptureFrame parceledFrame =
                    LocalContentCaptureFrame.CREATOR.createFromParcel(parcel);
            assertThat(parceledFrame).isNotNull();
            assertThat(parceledFrame.getVersion()).isEqualTo(originalFrame.getVersion());

            // Verify traversal and data on the unparceled frame
            int rootIdx = parceledFrame.getRootNodeListItemOffset(0);
            ContentCaptureFrame.Cursor cursor = parceledFrame.createCursor(rootIdx);
            assertThat(cursor.getAutofillId()).isEqualTo(rootId);
            assertThat(cursor.moveToFirstChild()).isTrue();
            assertThat(cursor.getAutofillId()).isEqualTo(child1Id);

            ContentCaptureFrameCharSequence seq = new ContentCaptureFrameCharSequence();
            cursor.readText(seq);
            assertThat(seq.toString()).isEqualTo("Hello Parcel");
        } finally {
            parcel.recycle();
        }
    }
}
