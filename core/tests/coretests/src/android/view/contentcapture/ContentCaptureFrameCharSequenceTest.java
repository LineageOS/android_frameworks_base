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
import androidx.test.filters.SmallTest;

import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ContentCaptureFrameCharSequenceTest {

    private ByteBuffer createBufferWithString(String text) {
        int lenBytes = text.length() * 2;
        // Allocate space for header prefixing and write prefix at offset 8
        ByteBuffer buf = ByteBuffer.allocateDirect(lenBytes + 12).order(ByteOrder.nativeOrder());
        buf.putInt(8, lenBytes);
        int offset = 12;
        for (int i = 0; i < text.length(); i++) {
            buf.putChar(offset, text.charAt(i));
            offset += 2;
        }
        return buf;
    }

    @Test
    public void testUninitializedThrows() {
        ContentCaptureFrameCharSequence seq = new ContentCaptureFrameCharSequence();

        Assert.assertThrows(IllegalStateException.class, seq::length);
        Assert.assertThrows(IllegalStateException.class, () -> seq.charAt(0));
        Assert.assertThrows(IllegalStateException.class, seq::toString);
        Assert.assertThrows(IllegalStateException.class, () -> seq.subSequence(0, 0));
    }

    @Test
    public void testEmptySequence() {
        ByteBuffer buf = ByteBuffer.allocateDirect(100).order(ByteOrder.nativeOrder());
        ContentCaptureSingleBuffer singleBuffer = new ContentCaptureSingleBuffer(
                buf, 0, null, null, null, null, false);
        LocalContentCaptureFrame frame = new LocalContentCaptureFrame(singleBuffer, 1);

        ContentCaptureFrameCharSequence seq = new ContentCaptureFrameCharSequence();
        seq.pointTo(frame, buf, 0);

        assertThat(seq.length()).isEqualTo(0);
        assertThat(seq.toString()).isEmpty();
    }

    @Test
    public void testLengthAndContent() {
        String testStr = "Hello World!";
        ByteBuffer buf = createBufferWithString(testStr);
        ContentCaptureSingleBuffer singleBuffer = new ContentCaptureSingleBuffer(
                buf, 0, null, null, null, null, false);
        LocalContentCaptureFrame frame = new LocalContentCaptureFrame(singleBuffer, 1);

        ContentCaptureFrameCharSequence seq = new ContentCaptureFrameCharSequence();
        seq.pointTo(frame, buf, 8);

        assertThat(seq.length()).isEqualTo(testStr.length());
        for (int i = 0; i < testStr.length(); i++) {
            assertThat(seq.charAt(i)).isEqualTo(testStr.charAt(i));
        }
        assertThat(seq.toString()).isEqualTo(testStr);

        assertThat(seq.subSequence(0, 5).toString()).isEqualTo("Hello");
        assertThat(seq.subSequence(6, 11).toString()).isEqualTo("World");
    }

    @Test
    public void testIndexOutOfBounds() {
        String testStr = "Test";
        ByteBuffer buf = createBufferWithString(testStr);
        ContentCaptureSingleBuffer singleBuffer = new ContentCaptureSingleBuffer(
                buf, 0, null, null, null, null, false);
        LocalContentCaptureFrame frame = new LocalContentCaptureFrame(singleBuffer, 1);

        ContentCaptureFrameCharSequence seq = new ContentCaptureFrameCharSequence();
        seq.pointTo(frame, buf, 8);

        Assert.assertThrows(IndexOutOfBoundsException.class, () -> seq.charAt(-1));
        Assert.assertThrows(IndexOutOfBoundsException.class, () -> seq.charAt(4));
    }

    @Test
    public void testInactiveFrameThrows() {
        String testStr = "Active test";
        ByteBuffer buf = createBufferWithString(testStr);

        ByteBuffer dbBuf = ByteBuffer.allocateDirect(1024 * 1024).order(ByteOrder.nativeOrder());
        ContentCaptureDoubleBuffer doubleBuffer = ContentCaptureDoubleBuffer.create(dbBuf);
        ContentCaptureSingleBuffer singleBuffer = new ContentCaptureSingleBuffer(
                buf, 0, null, null, null, null, false);
        SharedContentCaptureFrame frame =
                new SharedContentCaptureFrame(doubleBuffer, singleBuffer, 1);

        ContentCaptureFrameCharSequence seq = new ContentCaptureFrameCharSequence();
        seq.pointTo(frame, buf, 8);

        assertThat(seq.length()).isEqualTo(testStr.length());

        frame.close();

        Assert.assertThrows(IllegalStateException.class, seq::length);
        Assert.assertThrows(IllegalStateException.class, () -> seq.charAt(0));
        Assert.assertThrows(IllegalStateException.class, () -> seq.subSequence(0, 5));
    }

    @Test
    public void testPointTo_maliciousSizeBytes_preventsOom() {
        ByteBuffer buf = ByteBuffer.allocateDirect(100).order(ByteOrder.nativeOrder());
        buf.putInt(8, Integer.MAX_VALUE - 100); // Maliciously large sizeBytes
        ContentCaptureSingleBuffer singleBuffer = new ContentCaptureSingleBuffer(
                buf, 0, null, null, null, null, false);
        LocalContentCaptureFrame frame = new LocalContentCaptureFrame(singleBuffer, 1);

        ContentCaptureFrameCharSequence seq = new ContentCaptureFrameCharSequence();
        seq.pointTo(frame, buf, 8);

        assertThat(seq.length()).isEqualTo(0);
        assertThat(seq.toString()).isEmpty();
    }

    @Test
    public void testPointTo_outOfBoundsOffset_handledSafely() {
        ByteBuffer buf = ByteBuffer.allocateDirect(100).order(ByteOrder.nativeOrder());
        ContentCaptureSingleBuffer singleBuffer = new ContentCaptureSingleBuffer(
                buf, 0, null, null, null, null, false);
        LocalContentCaptureFrame frame = new LocalContentCaptureFrame(singleBuffer, 1);

        ContentCaptureFrameCharSequence seq = new ContentCaptureFrameCharSequence();
        seq.pointTo(frame, buf, 150); // Offset > buffer capacity

        assertThat(seq.length()).isEqualTo(0);
        assertThat(seq.toString()).isEmpty();
    }
}
