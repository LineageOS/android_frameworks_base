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
import android.gui.IBLASTBufferQueue;
import android.gui.ITransactionHangCallback;
import android.gui.ITransactionReadyCallback;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceControl;
import androidx.test.filters.SmallTest;
import java.util.Arrays;
import java.util.Collection;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.runners.Parameterized;
import org.junit.runner.RunWith;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@SmallTest
@RunWith(Parameterized.class)
public class BLASTBufferQueueTest {
    static {
        System.loadLibrary("blastBufferQueueTest_jni");
    }

    private enum BLASTBufferQueueType {
        JAVA,
        AIDL
    }

    @Parameterized.Parameter
    public BLASTBufferQueueType mType;

    @Parameterized.Parameters(name = "{0}")
    public static Collection<Object[]> data() {
        return Arrays.asList(new Object[][] {
                { BLASTBufferQueueType.JAVA },
                { BLASTBufferQueueType.AIDL }
        });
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

    private static final String TAG = "BLASTBufferQueueTest";

    private static class TestBBQImpl extends IBLASTBufferQueue.Stub {
        private BLASTBufferQueue mBbq;
        private android.gui.IBLASTBufferQueue mIbbq;
        private BLASTBufferQueueType mType;

        TestBBQImpl(String name, boolean updateDestinationFrame, BLASTBufferQueueType type) {
            mType = type;
            mBbq = new BLASTBufferQueue(name, updateDestinationFrame);
            if (mType == BLASTBufferQueueType.AIDL) {
                mIbbq = mBbq.getIBlastBufferQueue();
                if (mIbbq == null) {
                    Log.e(TAG, "Failed to get IBLASTBufferQueue from BLASTBufferQueue");
                }
            } else {
                mIbbq = null;
            }
        }

        void destroy() {
            mBbq.destroy();
        }

        Surface createSurface(boolean includeSurfaceControlHandle) {
            if (includeSurfaceControlHandle) {
                return mBbq.createSurfaceWithHandle();
            } else {
                return mBbq.createSurface();
            }
        }

        long getNativeObject() {
            return mBbq.mNativeObject;
        }

        BLASTBufferQueue getBbq() {
            return mBbq;
        }

        // IBLASTBufferQueue interface methods
        @Override
        public boolean syncNextTransaction(
                boolean acquireSingleBuffer, ITransactionReadyCallback callback)
                throws RemoteException {
            if (mType == BLASTBufferQueueType.AIDL) {
                return mIbbq.syncNextTransaction(acquireSingleBuffer, callback);
            } else {
                return mBbq.syncNextTransaction(acquireSingleBuffer, callback);
            }
        }

        @Override
        public void stopContinuousSyncTransaction() throws RemoteException {
            if (mType == BLASTBufferQueueType.AIDL) {
                mIbbq.stopContinuousSyncTransaction();
            } else {
                mBbq.stopContinuousSyncTransaction();
            }
        }

        @Override
        public void mergeWithNextTransaction(SurfaceControl.Transaction transaction)
                throws RemoteException {
            if (mType == BLASTBufferQueueType.AIDL) {
                mIbbq.mergeWithNextTransaction(transaction);
            } else {
                mBbq.mergeWithNextTransaction(transaction, mBbq.getLastAcquiredFrameNum() + 1);
            }
        }

        @Override
        public void update(SurfaceControl surfaceControl, int width, int height, int format)
                throws RemoteException {
            if (mType == BLASTBufferQueueType.AIDL) {
                mIbbq.update(surfaceControl, width, height, format);
            } else {
                mBbq.update(surfaceControl, width, height, format);
            }
        }

        // These methods are not part of the AIDL interface, but are useful for tests
        void setTransactionHangCallback(ITransactionHangCallback callback)
                throws RemoteException {
            if (mType == BLASTBufferQueueType.JAVA) {
                mBbq.setTransactionHangCallback(callback);
            } else {
                Log.w(TAG, "setTransactionHangCallback is not available in AIDL mode");
            }
        }

        void clearSyncTransaction() {
            if (mType == BLASTBufferQueueType.JAVA) {
                mBbq.clearSyncTransaction();
            } else {
                Log.w(TAG, "clearSyncTransaction is not available in AIDL mode");
            }
        }
    }

    private TestBBQImpl getTestBBQImpl(String name, boolean updateDestinationFrame) {
        return new TestBBQImpl(name, updateDestinationFrame, mType);
    }

    private SurfaceControl.Transaction mReceivedTransaction;

    @Test
    public void testCreateDestroy() {
        TestBBQImpl bbq = getTestBBQImpl("testCreateDestroy", false);
        assertFalse(nativeGetUpdateDestinationFrame(bbq.getNativeObject()));
        assertNotNull(bbq);
        bbq.destroy();
    }

    @Test
    public void testCreateUpdateDestinationFrame() {
        TestBBQImpl bbq = getTestBBQImpl("testCreateUpdateDestinationFrame", true);
        assertTrue(nativeGetUpdateDestinationFrame(bbq.getNativeObject()));
        assertNotNull(bbq);
        bbq.destroy();
    }

    @Test
    public void testUpdate() throws RemoteException {
        TestBBQImpl bbq = getTestBBQImpl("testUpdate", false);
        SurfaceControl sc = new SurfaceControl.Builder().setName("testUpdate").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        long nativeBBQSC = nativeGetBBQSurfaceControl(bbq.getNativeObject());
        assertTrue("BLASTBufferQueue's SurfaceControl should be a child of the updated SC",
                nativeIsBBQSurfaceControl(bbq.getNativeObject(), nativeBBQSC));

        sc.release();
        bbq.destroy();
    }

    @Test
    public void testCreateSurface() throws RemoteException {
        TestBBQImpl bbq = getTestBBQImpl("testCreateSurface", false);
        SurfaceControl sc = new SurfaceControl.Builder().setName("testCreateSurface").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        Surface surface = bbq.createSurface(false);
        assertNotNull(surface);
        assertTrue(surface.isValid());
        surface.release();

        Surface surfaceWithHandle = bbq.createSurface(true);
        assertNotNull(surfaceWithHandle);
        assertTrue(surfaceWithHandle.isValid());
        surfaceWithHandle.release();

        sc.release();
        bbq.destroy();
    }

    @Test
    public void testSurfaceLockUnlock() throws RemoteException {
        TestBBQImpl bbq = getTestBBQImpl("testSurfaceLockUnlock", false);
        SurfaceControl sc = new SurfaceControl.Builder().setName("testSurfaceLockUnlock").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        Surface surface = bbq.createSurface(false);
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
    public void testUpdateAffectsSurface() throws RemoteException {
        TestBBQImpl bbq = getTestBBQImpl("testUpdateAffectsSurface", false);
        SurfaceControl sc =
                new SurfaceControl.Builder().setName("testUpdateAffectsSurface").build();
        bbq.update(sc, 100, 200, PixelFormat.RGBA_8888);

        Surface surface = bbq.createSurface(false);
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
    public void testTransactionHangCallbackEndToEnd() throws InterruptedException, RemoteException {
        if (mType == BLASTBufferQueueType.AIDL) {
            // setTransactionHangCallback is not available in AIDL mode
            return;
        }

        TestBBQImpl bbq = getTestBBQImpl("testTransactionHangCallbackEndToEnd", false);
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

        nativeTriggerTransactionHangCallback(bbq.getNativeObject(), "Test hang reason");

        assertTrue("Transaction hang callback not invoked", latch.await(1, TimeUnit.SECONDS));
        assertEquals("Test hang reason", receivedReason[0]);

        sc.release();
        bbq.destroy();
    }

    @Test
    public void testSyncNextTransactionCallback() throws InterruptedException, RemoteException {
        TestBBQImpl bbq = getTestBBQImpl("testSyncNextTransactionCallback", false);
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

        assertTrue(bbq.syncNextTransaction(true /* acquireSingleBuffer */, callback));

        nativeTriggerTransactionReadyCallback(
                bbq.getNativeObject(), expectedTransaction.mNativeObject);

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
    public void testSyncNextTransactionOverwrite() throws InterruptedException, RemoteException {
        TestBBQImpl bbq = getTestBBQImpl("testSyncNextTransactionOverwrite", false);
        SurfaceControl sc =
                new SurfaceControl.Builder().setName("testSyncNextTransactionOverwrite").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean firstCallbackInvoked = new AtomicBoolean(false);

        ITransactionReadyCallback callback1 = new ITransactionReadyCallback.Stub() {
            @Override
            public void onTransactionReady(SurfaceControl.Transaction transaction) {
                firstCallbackInvoked.set(true);
                latch.countDown();
            }
        };
        assertTrue(bbq.syncNextTransaction(true /* acquireSingleBuffer */, callback1));

        // Second call should fail
        ITransactionReadyCallback callback2 = new ITransactionReadyCallback.Stub() {
            @Override
            public void onTransactionReady(SurfaceControl.Transaction transaction) {
                fail("Second callback invoked");
            }
        };
        assertFalse(bbq.syncNextTransaction(true /* acquireSingleBuffer */, callback2));

        // Trigger the first callback
        nativeTriggerTransactionReadyCallback(
                bbq.getNativeObject(), new SurfaceControl.Transaction().mNativeObject);
        assertTrue(latch.await(1, TimeUnit.SECONDS));
        assertTrue(firstCallbackInvoked.get());

        sc.release();
        bbq.destroy();
    }

    @Test
    public void testClearSyncTransaction() throws InterruptedException, RemoteException {
        if (mType == BLASTBufferQueueType.AIDL) {
            // clearSyncTransaction is not available in AIDL mode
            return;
        }

        TestBBQImpl bbq = getTestBBQImpl("testClearSyncTransaction", false);
        SurfaceControl sc =
                new SurfaceControl.Builder().setName("testClearSyncTransaction").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        ITransactionReadyCallback callback = new ITransactionReadyCallback.Stub() {
            @Override
            public void onTransactionReady(SurfaceControl.Transaction transaction) {
                fail("Sync callback invoked after clear");
            }
        };
        assertTrue(bbq.syncNextTransaction(true /* acquireSingleBuffer */, callback));
        bbq.clearSyncTransaction();

        assertFalse(nativeHasTransactionReadyCallback(bbq.getNativeObject()));

        sc.release();
        bbq.destroy();
    }

    @Test
    public void testStopContinuousSyncTransaction() throws InterruptedException, RemoteException {
        TestBBQImpl bbq = getTestBBQImpl("testStopContinuousSyncTransaction", false);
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

        Surface surface = bbq.createSurface(false);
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
    public void testMergeWithNextTransaction() throws RemoteException {
        TestBBQImpl bbq = getTestBBQImpl("testMergeWithNextTransaction", false);
        SurfaceControl sc =
                new SurfaceControl.Builder().setName("testMergeWithNextTransaction").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        // Transaction to merge
        SurfaceControl.Transaction mergeTransaction = new SurfaceControl.Transaction();
        float expectedAlpha = 0.25f;
        mergeTransaction.setAlpha(sc, expectedAlpha);

        bbq.mergeWithNextTransaction(mergeTransaction);

        // Verify that the mergeTransaction is staged
        assertTrue(
                "Merged transaction not staged with correct alpha",
                nativeVerifyMergedTransactionAlpha(
                        bbq.getNativeObject(), sc.mNativeObject, expectedAlpha));
        assertTrue(
                "mNextTransaction should be staged",
                nativeTransactionIsStaged(bbq.getNativeObject()));

        // Queue a buffer to trigger transaction application
        Surface surface = bbq.createSurface(false);
        assertNotNull(surface);
        Canvas canvas = surface.lockCanvas(null);
        assertNotNull(canvas);
        surface.unlockCanvasAndPost(canvas);

        // Verify the transaction is no longer staged
        assertFalse(
                "mNextTransaction should be consumed after queueing a buffer",
                nativeTransactionIsStaged(bbq.getNativeObject()));

        surface.release();
        sc.release();
        bbq.destroy();
    }
}
