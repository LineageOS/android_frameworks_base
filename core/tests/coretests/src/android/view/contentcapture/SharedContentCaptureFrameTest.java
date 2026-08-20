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
public class SharedContentCaptureFrameTest {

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
    public void testLifecycleAndActiveState() {
        AutofillId id = new AutofillId(1);
        mProducer.nodeAppearedOrChanged(id, null);
        mProducer.commitFrame();

        SharedContentCaptureFrame frame = mConsumer.beginRead();
        assertThat(frame.isActive()).isTrue();
        frame.checkIsActive();

        frame.close();
        assertThat(frame.isActive()).isFalse();

        Assert.assertThrows(IllegalStateException.class, frame::checkIsActive);
        Assert.assertThrows(IllegalStateException.class, frame::getRootNodeListSize);
        Assert.assertThrows(IllegalStateException.class,
                () -> frame.getRootNodeListItemOffset(0));
        Assert.assertThrows(IllegalStateException.class, frame::getTextNodeListSize);
        Assert.assertThrows(IllegalStateException.class,
                () -> frame.getTextNodeListItemOffset(0));
        Assert.assertThrows(IllegalStateException.class, frame::getChangedNodeListSize);
        Assert.assertThrows(IllegalStateException.class,
                () -> frame.getChangedNodeListItemOffset(0));
        Assert.assertThrows(IllegalStateException.class, () -> frame.createCursor(0));
    }

    @Test
    public void testMultipleCloseIsSafe() {
        AutofillId id = new AutofillId(1);
        mProducer.nodeAppearedOrChanged(id, null);
        mProducer.commitFrame();

        SharedContentCaptureFrame frame = mConsumer.beginRead();
        assertThat(frame).isNotNull();

        frame.close();
        frame.close();
        assertThat(frame.isActive()).isFalse();
    }
}
