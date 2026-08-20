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

import static android.view.contentcapture.ContentCaptureNativeHelpers.initialize;
import static android.view.contentcapture.ContentCaptureNativeHelpers.lock;
import static android.view.contentcapture.ContentCaptureNativeHelpers.memcpy;
import static android.view.contentcapture.ContentCaptureNativeHelpers.nativeGetDirectBufferAddress;
import static android.view.contentcapture.ContentCaptureNativeHelpers.nativeWriteCharsToBuffer;
import static android.view.contentcapture.ContentCaptureNativeHelpers.tryLock;
import static android.view.contentcapture.ContentCaptureNativeHelpers.unlock;

import static com.google.common.truth.Truth.assertThat;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
public class ContentCaptureNativeHelpersTest {

    private static final int BUFFER_SIZE = 1024;
    private ByteBuffer mBuffer;
    private long mAddress;

    @Before
    public void setUp() {
        mBuffer = ByteBuffer.allocateDirect(BUFFER_SIZE).order(ByteOrder.nativeOrder());
        mAddress = nativeGetDirectBufferAddress(mBuffer);
        assertThat(mAddress).isNotEqualTo(0);
        initialize(mBuffer, 0); // Initialize lock at offset 0
    }

    @Test
    public void testLockUnlockUncontended() {
        lock(mAddress, 0);
        // Uncontended tryLock should fail since we hold it
        assertThat(tryLock(mAddress, 0)).isFalse();
        unlock(mAddress, 0);
        // Should succeed now
        assertThat(tryLock(mAddress, 0)).isTrue();
        unlock(mAddress, 0);
    }



    @Test
    public void testMemcpyThrowsOnOutOfBounds() {
        ByteBuffer src = ByteBuffer.allocateDirect(100).order(ByteOrder.nativeOrder());
        long srcAddr = nativeGetDirectBufferAddress(src);

        // Copying 200 bytes into a 1024-byte buffer from a 100-byte source
        // should throw IndexOutOfBoundsException
        Assert.assertThrows(IndexOutOfBoundsException.class, () ->
                memcpy(mAddress, BUFFER_SIZE, srcAddr, 100, 200));
    }

    @Test
    public void testWriteCharsThrowsOnOutOfBounds() {
        String text = "Hello World";
        // Writing 11 chars (22 bytes) at offset 1010 in a 1024-byte buffer
        // should throw IndexOutOfBoundsException
        Assert.assertThrows(IndexOutOfBoundsException.class, () ->
                nativeWriteCharsToBuffer(mAddress, 1010, BUFFER_SIZE, text, text.length()));
    }

    @Test
    public void testWriteCharsThrowsOnNegativeArgs() {
        String text = "Hello";
        Assert.assertThrows(IllegalArgumentException.class, () ->
                nativeWriteCharsToBuffer(mAddress, -1, BUFFER_SIZE, text, text.length()));
    }

    @Test
    public void testLockUnlockContention() throws InterruptedException {
        CountDownLatch threadReadyLatch = new CountDownLatch(1);
        CountDownLatch threadFinishedLatch = new CountDownLatch(1);
        AtomicBoolean lockAcquiredInBackground = new AtomicBoolean(false);

        // Acquire lock in main thread
        lock(mAddress, 0);

        Thread backgroundThread = new Thread(() -> {
            threadReadyLatch.countDown();
            try {
                // This should block until main thread unlocks
                lock(mAddress, 0);
                lockAcquiredInBackground.set(true);
                unlock(mAddress, 0);
            } finally {
                threadFinishedLatch.countDown();
            }
        });
        backgroundThread.start();

        // Wait for background thread to spin up
        threadReadyLatch.await(1, TimeUnit.SECONDS);

        // Background thread should be blocked, so lockAcquiredInBackground is false
        assertThat(lockAcquiredInBackground.get()).isFalse();

        // Unlock from main thread, allowing background thread to acquire it
        unlock(mAddress, 0);

        // Wait for background thread to finish
        threadFinishedLatch.await(2, TimeUnit.SECONDS);

        // Now background thread should have acquired the lock
        assertThat(lockAcquiredInBackground.get()).isTrue();
    }

    @Test
    public void testWriteCharsAndMemcpyDataIntegrity() {
        String text = "AOSP JNI Data";
        int bytesWritten = nativeWriteCharsToBuffer(
                mAddress, 100, BUFFER_SIZE, text, text.length());
        assertThat(bytesWritten).isEqualTo(text.length() * 2);

        // Verify characters directly inside mBuffer using getChar()
        for (int i = 0; i < text.length(); i++) {
            assertThat(mBuffer.getChar(100 + i * 2)).isEqualTo(text.charAt(i));
        }

        // Copy the written characters to offset 200 using memcpy
        long srcAddr = mAddress;
        memcpy(mAddress + 200, BUFFER_SIZE - 200,
                srcAddr + 100, BUFFER_SIZE - 100, bytesWritten);

        // Verify characters inside copied destination
        for (int i = 0; i < text.length(); i++) {
            assertThat(mBuffer.getChar(200 + i * 2)).isEqualTo(text.charAt(i));
        }
    }

    @Test
    public void testWriteCharsThrowsOnNullString() {
        Assert.assertThrows(IllegalArgumentException.class, () ->
                nativeWriteCharsToBuffer(mAddress, 0, BUFFER_SIZE, null, 5));
    }

    @Test
    public void testMemcpyZeroLengthGraceful() {
        ByteBuffer src = ByteBuffer.allocateDirect(100).order(ByteOrder.nativeOrder());
        long srcAddr = nativeGetDirectBufferAddress(src);
        // Should succeed without exception
        memcpy(mAddress, BUFFER_SIZE, srcAddr, 100, 0);
    }
}
