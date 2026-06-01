/*
 * Copyright 2026 The Android Open Source Project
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

package android.hardware.hid;

import android.annotation.Hide;
import android.hardware.common.fmq.MQDescriptor;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.IOException;
import java.lang.ref.Cleaner;
import java.lang.ref.Reference;
import java.util.Objects;

/**
 * Helper wrapper encapsulating the native Fast Message Queue (FMQ) descriptor.
 * Extracts incoming HidReportPacket payloads transmitted from hidservice.
 */
@Hide
public class HidFmqSession implements AutoCloseable {
    static {
        System.loadLibrary("hid_jni");
    }

    private static final String TAG = "HidFmqSession";
    private static final Cleaner sCleaner = Cleaner.create();

    /**
     * Action to free native resources. Holds the raw native pointer and passes
     * it to nativeClose(). The Cleaner guarantees that run() is invoked exactly once.
     */
    private static class CleanupAction implements Runnable {
        // Holds a dedicated copy of the native pointer so it remains available
        // for cleanup even after the outer mNativeReader is set to 0.
        private final long mCleanupNativeReader;

        CleanupAction(long cleanupNativeReader) {
            this.mCleanupNativeReader = cleanupNativeReader;
        }

        @Override
        public void run() {
            // SAFETY: `nativeClose` is safe to call because `mCleanupNativeReader` is
            // a valid pointer obtained from `nativeCreateFmqReader()`. The Cleaner
            // guarantees that this `run()` action is executed exactly once, explicitly
            // during `close()`, or implicitly upon object cleanup.
            nativeClose(mCleanupNativeReader);
        }
    }

    private final CleanupAction mCleanupAction;
    private final Cleaner.Cleanable mCleanable;
    private long mNativeReader;

    public HidFmqSession(MQDescriptor<HidReportPacket, Byte> desc) {
        Objects.requireNonNull(desc, "FMQ descriptor must not be null");
        try {
            int[] fdIndexes = new int[desc.grantors.length];
            int[] offsets = new int[desc.grantors.length];
            long[] extents = new long[desc.grantors.length];
            for (int i = 0; i < desc.grantors.length; i++) {
                fdIndexes[i] = desc.grantors[i].fdIndex;
                offsets[i] = desc.grantors[i].offset;
                extents[i] = desc.grantors[i].extent;
            }
            mNativeReader = nativeCreateFmqReader(
                    fdIndexes,
                    offsets,
                    extents,
                    desc.handle.fds,
                    desc.handle.ints,
                    desc.quantum,
                    desc.flags);
            if (mNativeReader == 0) {
                throw new IllegalStateException("Failed to create native FMQ reader");
            }
            mCleanupAction = new CleanupAction(mNativeReader);
            mCleanable = sCleaner.register(this, mCleanupAction);
        } finally {
            // Close Java FDs; native reader has already consumed them or created its own mappings.
            closeDescriptorFds(desc);
        }
    }

    /**
     * Reads a packet from the FMQ. This call blocks until a packet is available,
     * the thread is interrupted, or the session is closed.
     *
     * @param packet The pre-allocated packet object to populate.
     * @return true if a packet was successfully read, false if interrupted or closed.
     */
    public boolean readBlocking(HidReportPacket packet) throws IOException {
        Objects.requireNonNull(packet, "packet must not be null");
        long nativeWeakReader;
        synchronized (this) {
            if (mNativeReader == 0) {
                return false;
            }
            // SAFETY: Passing `mNativeReader` is safe because it is the pointer
            // obtained from `nativeCreateFmqReader()`. We verify it is non-zero
            // within this synchronized block, guaranteeing it hasn't been concurrently
            // cleared by `HidFmqSession.close()`.
            nativeWeakReader = nativeGetWeak(mNativeReader);
        }
        try {
            // SAFETY: `nativeWeakReader` is safe to pass because it is a valid non-null
            // pointer to a weak reference obtained from `nativeGetWeak()`. Ownership
            // of the weak reference is transferred to `nativeReadPacket`.
            return nativeReadPacket(nativeWeakReader, packet);
        } finally {
            // Prevent GC from reclaiming this instance and prematurely invoking
            // the Cleaner while the native read loop is active.
            Reference.reachabilityFence(this);
        }
    }

    /**
     * Closes this session and releases all associated native resources.
     */
    @Override
    public void close() {
        synchronized (this) {
            // SAFETY: Clearing `mNativeReader` is safe because it is done inside the
            // synchronized block, preventing data races with `nativeGetWeak()`. The
            // actual native resources remain safely managed by `CleanupAction`.
            mNativeReader = 0;
        }
        mCleanable.clean();
    }

    /**
     * Closes all ParcelFileDescriptors embedded within the FMQ descriptor.
     *
     * This is invoked immediately after the native FMQ reader finishes initialization.
     * Given that the native subsystem independently maps the underlying file descriptors,
     * the Java-side FDs are no longer required and must be closed to prevent leaks.
     *
     * @param desc The FMQ descriptor whose file descriptors will be released.
     */
    private static void closeDescriptorFds(MQDescriptor<?, ?> desc) {
        if (desc == null || desc.handle == null || desc.handle.fds == null) {
            return;
        }
        for (ParcelFileDescriptor pfd : desc.handle.fds) {
            if (pfd != null) {
                try {
                    pfd.close();
                } catch (IOException e) {
                    Log.e(TAG, "Failed to close descriptor FD", e);
                }
            }
        }
    }

    /**
     * Initializes the native Fast Message Queue (FMQ) ring buffer reader handle.
     * Unpacks grantor descriptor arrays and duplicates shared memory file descriptors.
     *
     * @param grantorFdIndexes Indices mapping each grantor into the fds array.
     * @param grantorOffsets Byte offsets into the shared memory region.
     * @param grantorExtents Memory extent lengths in bytes.
     * @param fds Shared memory ashmem file descriptors.
     * @param ints Native handle metadata integers.
     * @param quantum Exact byte size of each ring buffer element struct.
     * @param flags FMQ synchronization flags (e.g., blocking vs non-blocking).
     * @return A 64-bit raw heap pointer representing the native reader handle.
     */
    private static native long nativeCreateFmqReader(
            int[] grantorFdIndexes,
            int[] grantorOffsets,
            long[] grantorExtents,
            ParcelFileDescriptor[] fds,
            int[] ints,
            int quantum,
            int flags
    );

    /**
     * Obtains a weak reference to the native FMQ reader handle.
     *
     * @param readerPtr The 64-bit native reader handle pointer.
     * @return A 64-bit raw pointer representing the native weak reader reference.
     */
    private static native long nativeGetWeak(long readerPtr);

    /**
     * Blocks on queue futex EventFlags to extract the next incoming packet segment.
     *
     * @param readerPtr The 64-bit native reader handle pointer (weak reference).
     * @return A populated HidReportPacket segment, or null if interrupted or closed.
     */
    private static native boolean nativeReadPacket(long readerPtr, HidReportPacket packet);

    /**
     * Closes the native reader session and reclaims heap handle allocations.
     *
     * @param readerPtr The 64-bit native reader handle pointer.
     */
    private static native void nativeClose(long readerPtr);
}
