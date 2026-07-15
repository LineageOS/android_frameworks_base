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
import android.annotation.NonNull;
import android.annotation.SystemApi;

import com.android.internal.annotations.VisibleForTesting;

import java.nio.ByteBuffer;

/**
 * A captured frame of the Content Capture node tree that holds an active read lock
 * on the system's shared memory double-buffer.
 *
 * <p>This frame is delivered directly by the system to the service via the callback
 * {@link android.service.contentcapture.ContentCaptureService#onContentCaptureFrameAvailable}.
 *
 * <p>Holding this read lock prevents the service from processing newer frame commits in a
 * timely manner, which can lead to skipped or missed intermediate frames.
 * Developers must call {@link #close()} as soon as they are done reading from the frame.
 *
 * <p>If you need to process the frame data asynchronously (e.g., offloading CPU-heavy traversal
 * to a background thread), copy the frame first using {@link #copy()} to obtain a lock-free
 * representation and close this shared frame immediately.
 */
@FlaggedApi(FLAG_CCAPI_NEXT_ENABLED)
@SystemApi
public final class SharedContentCaptureFrame extends ContentCaptureFrame implements AutoCloseable {

    private final ContentCaptureDoubleBuffer mDoubleBuffer;
    private boolean mIsClosed = false;

    /**
     * Hidden constructor used by the double buffer framework to initialize.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    @Hide
    public SharedContentCaptureFrame(@NonNull ContentCaptureDoubleBuffer doubleBuffer,
            @NonNull ContentCaptureSingleBuffer singleBuffer, int version) {
        super(singleBuffer, version);
        this.mDoubleBuffer = doubleBuffer;
    }

    /**
     * Creates a standalone, lock-free local copy of this frame.
     *
     * <p>This method allocates a new off-heap direct {@link ByteBuffer} in the service process
     * space and performs a deep copy of the raw binary payload of this frame.
     *
     * <p><b>Memory Warning:</b> Because this method allocates a new direct byte buffer on every
     * call, calling it frequently (such as on every frame callback in a high-frequency update
     * loop) can cause significant memory pressure.
     *
     * @return a new standalone {@link LocalContentCaptureFrame}.
     */
    @NonNull
    public LocalContentCaptureFrame copy() {
        checkIsActive();
        ByteBuffer sourceBuf = mSingleBuffer.getBuffer();
        int usedBytes = Math.min(sourceBuf.capacity(), Math.max(0, mSingleBuffer.getUsedSize()));
        if (usedBytes == 0) {
            usedBytes = sourceBuf.capacity();
        }
        ByteBuffer copyBuf = ByteBuffer.allocateDirect(sourceBuf.capacity())
                .order(java.nio.ByteOrder.nativeOrder());
        ByteBuffer slice = sourceBuf.duplicate();
        slice.order(sourceBuf.order());
        slice.clear();
        slice.limit(usedBytes);
        copyBuf.put(slice);
        copyBuf.clear();

        ContentCaptureSingleBuffer singleBufferCopy = new ContentCaptureSingleBuffer(
                copyBuf, 0, null, null, null, null, false);
        return new LocalContentCaptureFrame(singleBufferCopy, getVersion());
    }

    /**
     * Closes this frame and releases the read lock held on the shared memory region.
     * Once closed, the shared buffer slot is made available for subsequent commits.
     *
     * <p>Any subsequent calls to query methods on this frame or its cursors will throw
     * {@link IllegalStateException}.
     */
    @Override
    public void close() {
        if (!mIsClosed) {
            mDoubleBuffer.endRead();
            mIsClosed = true;
        }
    }

    /**
     * Returns whether this frame is currently active (not closed).
     *
     * <p>Note that calling this method is ideally not necessary under normal usage, as a
     * {@link SharedContentCaptureFrame} should never be retained or accessed outside the scope
     * of the synchronous callback where it is delivered.
     *
     * @return true if active and readable, false if closed.
     */
    @Override
    public boolean isActive() {
        return !mIsClosed;
    }

    @Override
    @Hide
    public void checkIsActive() {
        if (mIsClosed) {
            throw new IllegalStateException("SharedContentCaptureFrame has already been closed");
        }
    }
}
