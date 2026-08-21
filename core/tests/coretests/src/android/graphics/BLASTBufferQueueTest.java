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

import android.app.EmptyActivity;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.gui.BLASTBufferQueueState;
import android.gui.IBLASTBufferQueue;
import android.gui.ITransactionHangCallback;
import android.gui.ITransactionReadyCallback;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.Log;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewGroup;
import androidx.test.core.app.ActivityScenario;
import androidx.test.filters.SmallTest;
import java.util.Arrays;
import java.util.Collection;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.lang.reflect.Field;
import org.junit.Rule;
import org.junit.runners.Parameterized;
import org.junit.runner.RunWith;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(Parameterized.class)
public class BLASTBufferQueueTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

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

    private static native void nativeCallTransactionHangCallbackFromUnattachedThread(long ptr);

    private static native void nativeCallTransactionReadyCallbackFromUnattachedThread(long ptr);

    private static native void nativeDestroyOnUnattachedThread(long ptr);

    private static native long nativeGetBBQSurfaceControl(long ptr);

    private static native boolean nativeGetUpdateDestinationFrame(long ptr);

    private static native boolean nativeHasTransactionReadyCallback(long ptr);

    private static native boolean nativeIsBBQSurfaceControl(long bbqPtr, long scPtr);

    private static native boolean nativeIsSameSurface(long scPtr1, long scPtr2);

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

        @Override
        public BLASTBufferQueueState setRemote(IBLASTBufferQueue bbq)
                throws RemoteException {
            if (mType == BLASTBufferQueueType.AIDL) {
                return mIbbq.setRemote(bbq);
            } else {
                Log.w(TAG, "setRemote is not available in JAVA mode");
                return null;
            }
        }

        @Override
        public void clearRemote(BLASTBufferQueueState state) throws RemoteException {
            if (mType == BLASTBufferQueueType.AIDL) {
                mIbbq.clearRemote(state);
            } else {
                Log.w(TAG, "clearRemote is not available in JAVA mode");
            }
        }

        @Override
        public Surface getSurfaceForPixelCopy() throws RemoteException {
            if (mType == BLASTBufferQueueType.AIDL) {
                return mIbbq.getSurfaceForPixelCopy();
            } else {
                return mBbq.getSurfaceForPixelCopy();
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

    // This looks a lot like a mockable version of IBLASTBufferQueue, but Mockito doesn't play
    // nicely with AIDL interfaces
    private static class SpyBBQStub extends IBLASTBufferQueue.Stub {
        boolean updateCalled = false;
        SurfaceControl lastUpdateSC;
        int lastUpdateWidth, lastUpdateHeight, lastUpdateFormat;

        @Override
        public void update(SurfaceControl surfaceControl, int width, int height, int format)
                throws RemoteException {
            updateCalled = true;
            lastUpdateSC = surfaceControl;
            lastUpdateWidth = width;
            lastUpdateHeight = height;
            lastUpdateFormat = format;
        }

        boolean syncNextTransactionCalled = false;
        ITransactionReadyCallback lastSyncCallback;
        boolean lastSyncAcquireSingleBuffer;

        @Override
        public boolean syncNextTransaction(
                boolean acquireSingleBuffer, ITransactionReadyCallback callback)
                throws RemoteException {
            syncNextTransactionCalled = true;
            lastSyncCallback = callback;
            lastSyncAcquireSingleBuffer = acquireSingleBuffer;
            return true;
        }

        boolean stopContinuousSyncTransactionCalled = false;

        @Override
        public void stopContinuousSyncTransaction() throws RemoteException {
            stopContinuousSyncTransactionCalled = true;
        }

        boolean mergeWithNextTransactionCalled = false;
        SurfaceControl.Transaction lastMergeTransaction;

        @Override
        public void mergeWithNextTransaction(SurfaceControl.Transaction t) throws RemoteException {
            mergeWithNextTransactionCalled = true;

            // Clone the transaction to prevent issues with inout clearing
            Parcel p = Parcel.obtain();
            t.writeToParcel(p, 0);
            p.setDataPosition(0);
            lastMergeTransaction = SurfaceControl.Transaction.CREATOR.createFromParcel(p);
            p.recycle();
        }

        // These won't be called on the remote BBQ since they are never proxied, but we need to
        // implement them anyway

        @Override
        public BLASTBufferQueueState setRemote(IBLASTBufferQueue remoteBBQ) throws RemoteException {
            return new BLASTBufferQueueState();
        }

        @Override
        public void clearRemote(BLASTBufferQueueState state) throws RemoteException {
        }

        boolean getSurfaceForPixelCopyCalled = false;

        @Override
        public Surface getSurfaceForPixelCopy() throws RemoteException {
            getSurfaceForPixelCopyCalled = true;
            return null;
        }
    }

    private TestBBQImpl getTestBBQImpl(String name, boolean updateDestinationFrame) {
        return new TestBBQImpl(name, updateDestinationFrame, mType);
    }

    private BLASTBufferQueueState createBBQState(int format) {
        BLASTBufferQueueState state = new BLASTBufferQueueState();
        state.format = format;
        state.name = "BBQState-" + format;
        state.size = new android.gui.Size();
        state.requestedSize = new android.gui.Size();
        SurfaceControl sc = new SurfaceControl.Builder().setName("BBQState-" + format).build();
        state.surfaceControl = sc;
        return state;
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
    public void testDestroyOnUnattachedThread() throws Exception {
        TestBBQImpl bbq = getTestBBQImpl("testDestroyOnUnattachedThread", false);

        // Passing any local Java Binder object into the BBQ (like this token) causes the native
        // BBQ to hold a strong reference to a JavaBBinderExt. If the final strong reference to the
        // BBQ is dropped on an unattached thread, the ~JavaBBinderExt destructor will run on that
        // unattached thread.
        bbq.getBbq().setApplyToken(new android.os.Binder());

        // This is also true for callbacks
        bbq.getBbq().setTransactionHangCallback(new ITransactionHangCallback.Stub() {
            @Override
            public void onTransactionHang(String reason) {}
        });

        bbq.getBbq()
                .syncNextTransaction(
                        true /* acquireSingleBuffer */,
                        new ITransactionReadyCallback.Stub() {
                            @Override
                            public void onTransactionReady(
                                    SurfaceControl.Transaction transaction) {}
                        });

        nativeDestroyOnUnattachedThread(bbq.getNativeObject());

        // We don't call bbq.destroy() here because it was already destroyed on the
        // unattached thread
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
    public void testCallTransactionHangCallbackFromUnattachedThread()
            throws InterruptedException, RemoteException {
        if (mType == BLASTBufferQueueType.AIDL) {
            // setTransactionHangCallback is not available in AIDL mode
            return;
        }

        TestBBQImpl bbq =
                getTestBBQImpl("testCallTransactionHangCallbackFromUnattachedThread", false);

        CountDownLatch latch = new CountDownLatch(1);
        ITransactionHangCallback callback = new ITransactionHangCallback.Stub() {
            @Override
            public void onTransactionHang(String reason) {
                latch.countDown();
            }
        };
        bbq.setTransactionHangCallback(callback);

        nativeCallTransactionHangCallbackFromUnattachedThread(bbq.getNativeObject());

        assertTrue("Transaction hang callback not invoked", latch.await(1, TimeUnit.SECONDS));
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
    public void testCallTransactionReadyCallbackFromUnattachedThread()
            throws InterruptedException, RemoteException {
        TestBBQImpl bbq =
                getTestBBQImpl("testCallTransactionReadyCallbackFromUnattachedThread", false);

        CountDownLatch latch = new CountDownLatch(1);
        ITransactionReadyCallback callback = new ITransactionReadyCallback.Stub() {
            @Override
            public void onTransactionReady(SurfaceControl.Transaction transaction) {
                mReceivedTransaction = transaction;
                latch.countDown();
            }
        };

        assertTrue(bbq.syncNextTransaction(true /* acquireSingleBuffer */, callback));

        nativeCallTransactionReadyCallbackFromUnattachedThread(bbq.getNativeObject());

        assertTrue("Transaction ready callback not invoked", latch.await(1, TimeUnit.SECONDS));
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

    @Test
    public void testSetRemote_setClear() throws RemoteException {
        if (mType != BLASTBufferQueueType.AIDL) return;

        TestBBQImpl localBbq = getTestBBQImpl("Local", false);
        TestBBQImpl remoteBbq = getTestBBQImpl("Remote", false);

        BLASTBufferQueueState stateAfterSet = localBbq.setRemote(remoteBbq.mIbbq);
        assertNotNull(stateAfterSet);

        localBbq.clearRemote(stateAfterSet);

        localBbq.destroy();
        remoteBbq.destroy();
    }

    @Test
    public void testSetRemote_returnsCurrentState() throws RemoteException {
        if (mType != BLASTBufferQueueType.AIDL) return;

        TestBBQImpl localBbq = getTestBBQImpl("Local", false);
        TestBBQImpl remoteBbq = getTestBBQImpl("Remote", false);

        SurfaceControl sc = new SurfaceControl.Builder().setName("TestSurfaceControl").build();
        localBbq.update(sc, 100, 100, PixelFormat.RGB_565);

        BLASTBufferQueueState returnedState = localBbq.setRemote(remoteBbq.mIbbq);
        assertNotNull(returnedState);
        assertEquals(returnedState.format, PixelFormat.RGB_565);

        localBbq.destroy();
        remoteBbq.destroy();
    }

    @Test
    public void testSetRemote_clearRemoteAppliesState() throws RemoteException {
        if (mType != BLASTBufferQueueType.AIDL) return;

        TestBBQImpl localBbq = getTestBBQImpl("Local", false);
        TestBBQImpl remoteBbq = getTestBBQImpl("Remote", false);

        SurfaceControl sc = new SurfaceControl.Builder().setName("TestSurfaceControl").build();
        localBbq.update(sc, 100, 100, PixelFormat.RGBA_8888);
        localBbq.setRemote(remoteBbq.mIbbq);

        BLASTBufferQueueState state = createBBQState(PixelFormat.RGB_565);
        localBbq.clearRemote(state);

        // Get the state by setting remote again
        BLASTBufferQueueState returnedState = localBbq.setRemote(remoteBbq.mIbbq);

        assertNotNull(returnedState);
        assertEquals(state.name, returnedState.name);
        assertEquals(state.format, returnedState.format);

        localBbq.destroy();
        remoteBbq.destroy();
    }

    @Test
    public void testSetRemote_forwardsSyncNextTransaction() throws Exception {
        if (mType != BLASTBufferQueueType.AIDL) return;

        BLASTBufferQueue localBbq =
                new BLASTBufferQueue("testSetRemote_forwardsSyncNextTransaction", false);
        IBLASTBufferQueue localIbbq = localBbq.getIBlastBufferQueue();
        assertNotNull(localIbbq);

        SpyBBQStub spyRemote = new SpyBBQStub();
        localIbbq.setRemote(spyRemote);

        CountDownLatch readyLatch = new CountDownLatch(1);
        ITransactionReadyCallback readyCallback = new ITransactionReadyCallback.Stub() {
            @Override
            public void onTransactionReady(SurfaceControl.Transaction transaction) {
                readyLatch.countDown();
            }
        };
        localIbbq.syncNextTransaction(true /* acquireSingleBuffer */, readyCallback);

        assertTrue(spyRemote.syncNextTransactionCalled);
        assertSame(readyCallback, spyRemote.lastSyncCallback);
        assertTrue(spyRemote.lastSyncAcquireSingleBuffer);

        // Trigger the callback to ensure it's the one we passed
        spyRemote.lastSyncCallback.onTransactionReady(new SurfaceControl.Transaction());
        assertTrue(readyLatch.await(1, TimeUnit.SECONDS));

        localBbq.destroy();
    }

    @Test
    public void testSetRemote_forwardsStopContinuousSyncTransaction() throws RemoteException {
        if (mType != BLASTBufferQueueType.AIDL) return;

        BLASTBufferQueue localBbq =
                new BLASTBufferQueue("testSetRemote_forwardsStopContinuousSyncTransaction", false);
        IBLASTBufferQueue localIbbq = localBbq.getIBlastBufferQueue();
        assertNotNull(localIbbq);

        SpyBBQStub spyRemote = new SpyBBQStub();
        localIbbq.setRemote(spyRemote);

        localIbbq.stopContinuousSyncTransaction();

        assertTrue(spyRemote.stopContinuousSyncTransactionCalled);

        localBbq.destroy();
    }

    @Test
    public void testSetRemote_forwardsMergeWithNextTransaction() throws RemoteException {
        if (mType != BLASTBufferQueueType.AIDL) return;

        BLASTBufferQueue localBbq =
                new BLASTBufferQueue("testSetRemote_forwardsMergeWithNextTransaction", false);
        IBLASTBufferQueue localIbbq = localBbq.getIBlastBufferQueue();
        assertNotNull(localIbbq);

        SpyBBQStub spyRemote = new SpyBBQStub();
        localIbbq.setRemote(spyRemote);

        SurfaceControl.Transaction transaction = new SurfaceControl.Transaction();
        localIbbq.mergeWithNextTransaction(transaction);

        long t1NativeObject = transaction.mNativeObject;
        long t2NativeObject = spyRemote.lastMergeTransaction.mNativeObject;

        assertTrue(spyRemote.mergeWithNextTransactionCalled);
        assertTrue(nativeTransactionsAreEqual(
                t1NativeObject,
                t2NativeObject));

        localBbq.destroy();
    }

    @Test
    public void testSetRemote_forwardsUpdate() throws RemoteException {
        if (mType != BLASTBufferQueueType.AIDL) return;

        BLASTBufferQueue localBbq = new BLASTBufferQueue("testSetRemote_forwardsUpdate", false);
        IBLASTBufferQueue localIbbq = localBbq.getIBlastBufferQueue();
        assertNotNull(localIbbq);

        SpyBBQStub spyRemote = new SpyBBQStub();
        localIbbq.setRemote(spyRemote);

        SurfaceControl sc = new SurfaceControl.Builder().setName("TestForwardSC").build();
        localIbbq.update(sc, 100, 200, PixelFormat.RGBA_1010102);

        assertTrue(spyRemote.updateCalled);
        assertTrue(nativeIsSameSurface(sc.mNativeObject, spyRemote.lastUpdateSC.mNativeObject));
        assertEquals(100, spyRemote.lastUpdateWidth);
        assertEquals(200, spyRemote.lastUpdateHeight);
        assertEquals(PixelFormat.RGBA_1010102, spyRemote.lastUpdateFormat);

        sc.release();
        localBbq.destroy();
    }

    private TestBBQImpl mMockBBQ;

    private Surface setupRemoteBbqSurface(SurfaceView surfaceView) throws Exception {
        final CountDownLatch surfaceCreatedLatch = new CountDownLatch(1);
        if (!surfaceView.getHolder().getSurface().isValid()) {
            surfaceView.getHolder().addCallback(new SurfaceHolder.Callback() {
                @Override
                public void surfaceCreated(SurfaceHolder holder) {
                    surfaceCreatedLatch.countDown();
                }
                @Override
                public void surfaceChanged(SurfaceHolder holder, int format, int width,
                        int height) {}
                @Override
                public void surfaceDestroyed(SurfaceHolder holder) {}
            });
            assertTrue(surfaceCreatedLatch.await(5, TimeUnit.SECONDS));
        }
        Surface localSurface = surfaceView.getHolder().getSurface();
        assertTrue(localSurface.isValid());

        Field bbqField = SurfaceView.class.getDeclaredField("mBlastBufferQueue");
        bbqField.setAccessible(true);
        BLASTBufferQueue localBBQ = (BLASTBufferQueue) bbqField.get(surfaceView);
        assertNotNull(localBBQ);

        mMockBBQ = getTestBBQImpl("MockRemoteBBQ", false);
        localBBQ.setRemoteForTest(mMockBBQ);

        Surface remoteSurface = mMockBBQ.createSurface(false);
        assertNotNull(remoteSurface);
        assertTrue(remoteSurface.isValid());
        Canvas canvas = remoteSurface.lockCanvas(null);
        canvas.drawColor(Color.RED);
        remoteSurface.unlockCanvasAndPost(canvas);
        return remoteSurface;
    }

    @Test
    public void testPixelCopy_SurfaceView_withRemoteBBQ() throws Exception {
        if (mType != BLASTBufferQueueType.AIDL) return;

        mSetFlagsRule.enableFlags(
                com.android.graphics.libgui.flags.Flags.FLAG_USE_BLAST_BUFFER_QUEUE_AIDL,
                com.android.graphics.libgui.flags.Flags.FLAG_USE_REMOTE_BLAST_BUFFER_QUEUE);

        Surface remoteSurface = null;
        try (ActivityScenario<EmptyActivity> scenario =
                     ActivityScenario.launch(EmptyActivity.class)) {
            final SurfaceView[] surfaceViewRef = new SurfaceView[1];
            scenario.onActivity(
                    activity -> {
                        SurfaceView sv = new SurfaceView(activity);
                        surfaceViewRef[0] = sv;
                        activity.setContentView(sv, new ViewGroup.LayoutParams(100, 100));
                    });

            SurfaceView surfaceView = surfaceViewRef[0];
            remoteSurface = setupRemoteBbqSurface(surfaceView);

            Bitmap dest = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
            HandlerThread handlerThread = new HandlerThread("PixelCopyHelper");
            handlerThread.start();
            Handler handler = new Handler(handlerThread.getLooper());

            // Test the 3 ways of calling PixelCopy

            // PixelCopy.request(SurfaceView, Bitmap, ...)
            {
                CountDownLatch copyLatch = new CountDownLatch(1);
                final int[] copyResult = new int[1];
                dest.eraseColor(Color.TRANSPARENT);
                PixelCopy.request(
                        surfaceView,
                        dest,
                        result -> {
                            copyResult[0] = result;
                            copyLatch.countDown();
                        },
                        handler);
                assertTrue(copyLatch.await(5, TimeUnit.SECONDS));
                assertEquals(PixelCopy.SUCCESS, copyResult[0]);
                assertEquals(Color.RED, dest.getPixel(50, 50));
            }

            // PixelCopy.request(SurfaceView, Rect, Bitmap, ...)
            {
                CountDownLatch copyLatch = new CountDownLatch(1);
                final int[] copyResult = new int[1];
                dest.eraseColor(Color.TRANSPARENT);
                Rect srcRect = new Rect(0, 0, 100, 100);
                PixelCopy.request(
                        surfaceView,
                        srcRect,
                        dest,
                        result -> {
                            copyResult[0] = result;
                            copyLatch.countDown();
                        },
                        handler);
                assertTrue(copyLatch.await(5, TimeUnit.SECONDS));
                assertEquals(PixelCopy.SUCCESS, copyResult[0]);
                assertEquals(Color.RED, dest.getPixel(50, 50));
            }

            // PixelCopy.Request.Builder.ofSurface(SurfaceView)
            {
                CountDownLatch copyLatch = new CountDownLatch(1);
                final PixelCopy.Result[] copyResult = new PixelCopy.Result[1];
                PixelCopy.Request request =
                        PixelCopy.Request.Builder.ofSurface(surfaceView)
                                .setDestinationBitmap(dest)
                                .build();
                PixelCopy.request(
                        request,
                        handler::post,
                        result -> {
                            copyResult[0] = result;
                            copyLatch.countDown();
                        });
                assertTrue(copyLatch.await(5, TimeUnit.SECONDS));
                assertEquals(PixelCopy.SUCCESS, copyResult[0].getStatus());
                assertEquals(Color.RED, copyResult[0].getBitmap().getPixel(50, 50));
            }

            handlerThread.quit();
        } finally {
            if (remoteSurface != null) {
                remoteSurface.release();
            }
            if (mMockBBQ != null) {
                mMockBBQ.destroy();
                mMockBBQ = null;
            }
        }
    }
}
