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

package android.graphics;

import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.gui.ITransactionHangCallback;
import android.gui.ITransactionReadyCallback;
import android.os.SystemClock;
import android.view.Surface;
import android.view.SurfaceControl;
import androidx.test.filters.SmallTest;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class BLASTBufferQueueTest {
    static {
        System.loadLibrary("blastBufferQueueTest_jni");
    }

    private static native long nativeGetBBQSurfaceControl(long ptr);

    private static native boolean nativeGetUpdateDestinationFrame(long ptr);

    private static native boolean nativeHasTransactionReadyCallback(long ptr);

    private static native boolean nativeIsBBQSurfaceControl(long bbqPtr, long scPtr);

    private static native boolean nativeTransactionIsStaged(long bbqPtr);

    private static native boolean nativeTransactionsAreEqual(long t1, long t2);

    private static native void nativeTriggerTransactionHangCallback(long ptr, String reason);

    private static native void nativeTriggerTransactionReadyCallback(long ptr, long transactionPtr);

    private static native boolean nativeVerifyMergedTransactionAlpha(
            long bbqPtr, long scPtr, float expectedAlpha);

    private SurfaceControl.Transaction mReceivedTransaction;

    @Test
    public void testCreateDestroy() {
        BLASTBufferQueue bbq = new BLASTBufferQueue("testCreateDestroy", false);
        assertFalse(nativeGetUpdateDestinationFrame(bbq.mNativeObject));
        assertNotNull(bbq);
        bbq.destroy();
    }

    @Test
    public void testCreateUpdateDestinationFrame() {
        BLASTBufferQueue bbq = new BLASTBufferQueue("testCreateUpdateDestinationFrame", true);
        assertTrue(nativeGetUpdateDestinationFrame(bbq.mNativeObject));
        assertNotNull(bbq);
        bbq.destroy();
    }

    @Test
    public void testUpdate() {
        BLASTBufferQueue bbq = new BLASTBufferQueue("testUpdate", false);
        SurfaceControl sc = new SurfaceControl.Builder().setName("testUpdate").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        long nativeBBQSC = nativeGetBBQSurfaceControl(bbq.mNativeObject);
        assertTrue("BLASTBufferQueue's SurfaceControl should be a child of the updated SC",
                nativeIsBBQSurfaceControl(bbq.mNativeObject, nativeBBQSC));

        sc.release();
        bbq.destroy();
    }

    @Test
    public void testCreateSurface() {
        BLASTBufferQueue bbq = new BLASTBufferQueue("testCreateSurface", false);
        SurfaceControl sc = new SurfaceControl.Builder().setName("testCreateSurface").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        Surface surface = bbq.createSurface();
        assertNotNull(surface);
        assertTrue(surface.isValid());
        surface.release();

        Surface surfaceWithHandle = bbq.createSurfaceWithHandle();
        assertNotNull(surfaceWithHandle);
        assertTrue(surfaceWithHandle.isValid());
        surfaceWithHandle.release();

        sc.release();
        bbq.destroy();
    }

    @Test
    public void testSurfaceLockUnlock() {
        BLASTBufferQueue bbq = new BLASTBufferQueue("testSurfaceLockUnlock", false);
        SurfaceControl sc = new SurfaceControl.Builder().setName("testSurfaceLockUnlock").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        Surface surface = bbq.createSurface();
        assertNotNull(surface);
        assertTrue(surface.isValid());

        Canvas canvas = surface.lockCanvas(null);
        assertNotNull(canvas);
        surface.unlockCanvasAndPost(canvas);

        surface.release();
        sc.release();
        bbq.destroy();
    }

    @Test
    public void testUpdateAffectsSurface() {
        BLASTBufferQueue bbq = new BLASTBufferQueue("testUpdateAffectsSurface", false);
        SurfaceControl sc =
                new SurfaceControl.Builder().setName("testUpdateAffectsSurface").build();
        bbq.update(sc, 100, 200, PixelFormat.RGBA_8888);

        Surface surface = bbq.createSurface();
        Point size = surface.getDefaultSize();
        assertEquals(100, size.x);
        assertEquals(200, size.y);

        bbq.update(sc, 300, 400, PixelFormat.RGBA_8888);

        size = surface.getDefaultSize();
        assertEquals(300, size.x);
        assertEquals(400, size.y);

        surface.release();
        sc.release();
        bbq.destroy();
    }

    @Test
    public void testTransactionHangCallbackEndToEnd() throws InterruptedException {
        BLASTBufferQueue bbq = new BLASTBufferQueue("testTransactionHangCallbackEndToEnd", false);
        SurfaceControl sc =
                new SurfaceControl.Builder().setName("testTransactionHangCallbackEndToEnd").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        CountDownLatch latch = new CountDownLatch(1);
        final String[] receivedReason = new String[1];

        ITransactionHangCallback callback = new ITransactionHangCallback.Stub() {
            @Override
            public void onTransactionHang(String reason) {
                receivedReason[0] = reason;
                latch.countDown();
            }
        };
        bbq.setTransactionHangCallback(callback);

        nativeTriggerTransactionHangCallback(bbq.mNativeObject, "Test hang reason");

        assertTrue("Transaction hang callback not invoked", latch.await(1, TimeUnit.SECONDS));
        assertEquals("Test hang reason", receivedReason[0]);

        sc.release();
        bbq.destroy();
    }

    @Test
    public void testSyncNextTransactionCallback() throws InterruptedException {
        BLASTBufferQueue bbq = new BLASTBufferQueue("testSyncNextTransactionCallback", false);
        SurfaceControl sc =
                new SurfaceControl.Builder().setName("testSyncNextTransactionCallback").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        SurfaceControl.Transaction expectedTransaction = new SurfaceControl.Transaction();
        // Set some arbitrary property to test transaction equality
        expectedTransaction.setAlpha(sc, 0.5f);

        CountDownLatch latch = new CountDownLatch(1);

        ITransactionReadyCallback callback = new ITransactionReadyCallback.Stub() {
            @Override
            public void onTransactionReady(SurfaceControl.Transaction transaction) {
                mReceivedTransaction = transaction;
                latch.countDown();
            }
        };

        bbq.syncNextTransaction(true /* acquireSingleBuffer */, callback);

        nativeTriggerTransactionReadyCallback(bbq.mNativeObject, expectedTransaction.mNativeObject);

        assertTrue("Transaction ready callback not invoked", latch.await(1, TimeUnit.SECONDS));

        assertTrue(
                "Transactions should match",
                nativeTransactionsAreEqual(
                        expectedTransaction.mNativeObject, mReceivedTransaction.mNativeObject));

        expectedTransaction.setAlpha(sc, 0.9f);
        assertFalse(
                "Transactions should not match after modification",
                nativeTransactionsAreEqual(
                        expectedTransaction.mNativeObject, mReceivedTransaction.mNativeObject));

        sc.release();
        bbq.destroy();
    }

    @Test
    public void testSyncNextTransactionOverwrite() throws InterruptedException {
        BLASTBufferQueue bbq = new BLASTBufferQueue("testSyncNextTransactionOverwrite", false);
        SurfaceControl sc =
                new SurfaceControl.Builder().setName("testSyncNextTransactionOverwrite").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean firstCallbackInvoked = new AtomicBoolean(false);

        ITransactionReadyCallback callback = new ITransactionReadyCallback.Stub() {
            @Override
            public void onTransactionReady(SurfaceControl.Transaction transaction) {
                firstCallbackInvoked.set(true);
                latch.countDown();
            }
        };

        assertTrue(bbq.syncNextTransaction(true, callback));

        ITransactionReadyCallback callback2 = new ITransactionReadyCallback.Stub() {
            @Override
            public void onTransactionReady(SurfaceControl.Transaction transaction) {
                fail("Second callback invoked");
            }
        };

        // Second call should fail
        assertFalse(bbq.syncNextTransaction(true, callback2));

        // Trigger the first callback
        nativeTriggerTransactionReadyCallback(bbq.mNativeObject,
                new SurfaceControl.Transaction().mNativeObject);
        assertTrue(latch.await(1, TimeUnit.SECONDS));
        assertTrue(firstCallbackInvoked.get());

        sc.release();
        bbq.destroy();
    }

    @Test
    public void testClearSyncTransaction() throws InterruptedException {
        BLASTBufferQueue bbq = new BLASTBufferQueue("testClearSyncTransaction", false);
        SurfaceControl sc =
                new SurfaceControl.Builder().setName("testClearSyncTransaction").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        ITransactionReadyCallback callback = new ITransactionReadyCallback.Stub() {
            @Override
            public void onTransactionReady(SurfaceControl.Transaction transaction) {
                fail("Sync callback invoked after clear");
            }
        };

        assertTrue(bbq.syncNextTransaction(true, callback));
        bbq.clearSyncTransaction();

        assertFalse(nativeHasTransactionReadyCallback(bbq.mNativeObject));

        sc.release();
        bbq.destroy();
    }

    @Test
    public void testStopContinuousSyncTransaction() throws InterruptedException {
        BLASTBufferQueue bbq = new BLASTBufferQueue("testStopContinuousSyncTransaction", false);
        SurfaceControl sc =
                new SurfaceControl.Builder().setName("testStopContinuousSyncTransaction").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean callbackInvoked = new AtomicBoolean(false);

        ITransactionReadyCallback callback = new ITransactionReadyCallback.Stub() {
            @Override
            public void onTransactionReady(SurfaceControl.Transaction transaction) {
                callbackInvoked.set(true);
                latch.countDown();
            }
        };

        assertTrue(bbq.syncNextTransaction(false /* acquireSingleBuffer */, callback));

        Surface surface = bbq.createSurface();
        assertNotNull(surface);

        // Queue first buffer
        Canvas c1 = surface.lockCanvas(null);
        surface.unlockCanvasAndPost(c1);

        // Queue second buffer
        Canvas c2 = surface.lockCanvas(null);
        surface.unlockCanvasAndPost(c2);

        assertFalse("Callback should not be invoked yet", callbackInvoked.get());

        // This should trigger the callback
        bbq.stopContinuousSyncTransaction();

        assertTrue("Callback not invoked after stop", latch.await(1, TimeUnit.SECONDS));
        assertTrue(callbackInvoked.get());

        surface.release();
        sc.release();
        bbq.destroy();
    }

    @Test
    public void testMergeWithNextTransaction() throws Exception {
        BLASTBufferQueue bbq = new BLASTBufferQueue("testMergeWithNextTransaction", false);
        SurfaceControl sc =
                new SurfaceControl.Builder().setName("testMergeWithNextTransaction").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        // Transaction to merge
        SurfaceControl.Transaction mergeTransaction = new SurfaceControl.Transaction();
        float expectedAlpha = 0.25f;
        mergeTransaction.setAlpha(sc, expectedAlpha);

        long frameNumber = bbq.getLastAcquiredFrameNum();
        bbq.mergeWithNextTransaction(mergeTransaction, frameNumber + 1);

        // Verify that the mergeTransaction is staged
        assertTrue(
                "Merged transaction not staged with correct alpha",
                nativeVerifyMergedTransactionAlpha(
                        bbq.mNativeObject, sc.mNativeObject, expectedAlpha));
        assertTrue(
                "mNextTransaction should be staged", nativeTransactionIsStaged(bbq.mNativeObject));

        // Queue a buffer to trigger transaction application
        Surface surface = bbq.createSurface();
        assertNotNull(surface);
        Canvas canvas = surface.lockCanvas(null);
        assertNotNull(canvas);
        surface.unlockCanvasAndPost(canvas);

        // Verify the transaction is no longer staged
        assertFalse(
                "mNextTransaction should be consumed after queueing a buffer",
                nativeTransactionIsStaged(bbq.mNativeObject));

        surface.release();
        sc.release();
        bbq.destroy();
    }
}
