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

package com.android.wm.shell.sharedsurface;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.graphics.Rect;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.sharedsurface.CommonAnimator;
import android.window.sharedsurface.ISharedAnimationProvider;
import android.window.sharedsurface.ISharedAnimationReady;
import android.window.sharedsurface.SharedAnimationFilter;
import android.window.sharedsurface.SharedAnimationParams;
import android.window.sharedsurface.SharedSurfaceHandlerInfo;
import android.window.sharedsurface.SharedSurfaceProviderInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.testing.wm.util.TransitionInfoBuilder;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.TestShellExecutor;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.transition.Transitions;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Tests for {@link SharedSurfaceTransitionHandler}.
 *
 * Build/Install/Run:
 * atest WMShellUnitTests:SharedSurfaceTransitionHandlerTest
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SharedSurfaceTransitionHandlerTest extends ShellTestCase {
    @Mock
    private TransactionPool mTransactionPool;
    @Mock
    private IBinder mTransitionToken;
    @Mock
    private Transitions.TransitionFinishCallback mFinishCallback;
    @Mock
    private Transitions.TransitionHandler mFallbackTransitionHandler;

    private TestShellExecutor mMainExecutor;
    private TestShellExecutor mAnimExecutor;
    private SharedSurfaceTransitionHandler mHandler;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mMainExecutor = new TestShellExecutor();
        mAnimExecutor = new TestShellExecutor();
        mHandler = new SharedSurfaceTransitionHandler(mMainExecutor, mAnimExecutor,
                mTransactionPool, mFallbackTransitionHandler);

        // Mock transaction pool to return a valid transaction
        when(mTransactionPool.acquire()).thenReturn(mock(SurfaceControl.Transaction.class));
    }

    /**
     * Verifies the successful path where the client responds in time and the animation starts.
     */
    @Test
    public void testSuccessfulTransition() {
        final SurfaceControl.Transaction startTransaction = mock(SurfaceControl.Transaction.class);
        final SurfaceControl.Transaction finishTransaction = mock(SurfaceControl.Transaction.class);

        final TestSharedAnimationProvider provider = new TestSharedAnimationProvider();
        final SharedSurfaceProviderInfo providerInfo = createProviderInfo(provider);
        final TransitionInfo info = createTransitionInfo(providerInfo);

        final boolean started = mHandler.startAnimation(mTransitionToken, info, startTransaction,
                finishTransaction, mFinishCallback);

        assertTrue(started);
        // In TestShellExecutor, executeDelayed appends to mRunnables. Since timeoutRunnable (500ms)
        // was scheduled before onHandlerReady (0ms), swap them so the 0ms runnable executes first.
        final Runnable timeout = mMainExecutor.getCallbacks().remove(0);
        mMainExecutor.getCallbacks().add(timeout);
        mMainExecutor.flushAll();
        final SurfaceControl pivotLeash = info.getChange(providerInfo.mPivotToken).getLeash();
        verify(startTransaction).show(eq(pivotLeash));
        verify(startTransaction).apply();
    }

    /**
     * Verifies that duplicate calls to onHandlerReady are ignored to prevent use-after-free.
     */
    @Test
    public void testOnHandlerReadyDuplicateCalls() throws RemoteException {
        final SurfaceControl.Transaction startTransaction = mock(SurfaceControl.Transaction.class);
        final SurfaceControl.Transaction finishTransaction = mock(SurfaceControl.Transaction.class);

        final TestSharedAnimationProvider provider = new TestSharedAnimationProvider();
        final SharedSurfaceProviderInfo providerInfo = createProviderInfo(provider);
        final TransitionInfo info = createTransitionInfo(providerInfo);
        final SurfaceControl expectedLeash = getAnimationChange(info).getLeash();

        mHandler.startAnimation(mTransitionToken, info, startTransaction, finishTransaction,
                mFinishCallback);

        // In TestShellExecutor, executeDelayed appends to mRunnables. Since timeoutRunnable (500ms)
        // was scheduled before onHandlerReady (0ms), swap them so the 0ms runnable executes first.
        final Runnable timeout = mMainExecutor.getCallbacks().remove(0);
        mMainExecutor.getCallbacks().add(timeout);
        mMainExecutor.flushAll();
        // Verify first call had effect
        verify(startTransaction, times(1)).setAlpha(eq(expectedLeash), anyFloat());

        // Call onHandlerReady the second time
        provider.getReadyCallback().onHandlerReady(mock(SharedSurfaceHandlerInfo.class));
        mMainExecutor.flushAll();

        // Verify it ignored the second call (setAlpha not called again)
        verify(startTransaction, times(1)).setAlpha(eq(expectedLeash), anyFloat());
    }

    /**
     * Verifies that late calls to onHandlerReady after timeout are ignored.
     */
    @Test
    public void testOnHandlerReadyLateCallAfterTimeout() throws RemoteException {
        final SurfaceControl.Transaction startTransaction = mock(SurfaceControl.Transaction.class);
        final SurfaceControl.Transaction finishTransaction = mock(SurfaceControl.Transaction.class);

        final TestSharedAnimationProvider provider = new TestSharedAnimationProvider();
        provider.setSimulateTimeout(true);
        final SharedSurfaceProviderInfo providerInfo = createProviderInfo(provider);
        final TransitionInfo info = createTransitionInfo(providerInfo);
        final SurfaceControl expectedLeash = getAnimationChange(info).getLeash();

        final boolean started = mHandler.startAnimation(mTransitionToken, info, startTransaction,
                finishTransaction, mFinishCallback);

        assertTrue(started);

        // Flush to trigger timeout runnable
        mMainExecutor.flushAll();

        // Verify fallback to FallbackTransitionHandler
        verify(mFallbackTransitionHandler).startAnimation(eq(mTransitionToken), eq(info),
                any(), any(), any());

        // Call onHandlerReady after timeout
        provider.getReadyCallback().onHandlerReady(mock(SharedSurfaceHandlerInfo.class));
        mMainExecutor.flushAll();

        // Verify it did nothing to startTransaction for shared animation
        verify(startTransaction, never()).setAlpha(eq(expectedLeash), anyFloat());
    }

    /**
     * Verifies that the transition is force-finished if the animation exceeds the maximum duration.
     */
    @Test
    public void testAnimationSafetyTimeout() {
        final SurfaceControl.Transaction startTransaction = mock(SurfaceControl.Transaction.class);
        final SurfaceControl.Transaction finishTransaction = mock(SurfaceControl.Transaction.class);

        final TestSharedAnimationProvider provider = new TestSharedAnimationProvider();
        final SharedSurfaceProviderInfo providerInfo = createProviderInfo(provider);
        final TransitionInfo info = createTransitionInfo(providerInfo);

        final boolean started = mHandler.startAnimation(mTransitionToken, info, startTransaction,
                finishTransaction, mFinishCallback);

        assertTrue(started);

        // Verify onTransition finished not called yet
        verify(mFinishCallback, never()).onTransitionFinished(any());

        // Now simulate timeout by flushing delayed tasks on main executor
        mMainExecutor.flushAll();
        mAnimExecutor.flushAll();
        mMainExecutor.flushAll();

        // Verify onTransitionFinished was called
        verify(mFinishCallback, times(1)).onTransitionFinished(any());
    }

    /**
     * Verifies that if the client responds but cannot provide a shared surface (null info),
     * the system cleanly falls back to the FallbackTransitionHandler.
     */
    @Test
    public void testAnimationStartNullHandlerInfoFallback() {
        final SurfaceControl.Transaction startTransaction = mock(SurfaceControl.Transaction.class);
        final SurfaceControl.Transaction finishTransaction = mock(SurfaceControl.Transaction.class);

        final TestSharedAnimationProvider provider = new TestSharedAnimationProvider();
        provider.setHandlerInfo(null); // Simulate client rejecting shared animation
        final SharedSurfaceProviderInfo providerInfo = createProviderInfo(provider);
        final TransitionInfo info = createTransitionInfo(providerInfo);
        final SurfaceControl expectedLeash = getAnimationChange(info).getLeash();

        final boolean started = mHandler.startAnimation(mTransitionToken, info, startTransaction,
                finishTransaction, mFinishCallback);

        assertTrue(started);

        // In TestShellExecutor, executeDelayed appends to mRunnables. Since timeoutRunnable (500ms)
        // was scheduled before onHandlerReady (0ms), swap them so the 0ms runnable executes first.
        final Runnable timeout = mMainExecutor.getCallbacks().remove(0);
        mMainExecutor.getCallbacks().add(timeout);
        mMainExecutor.flushAll();

        // Verify fallback to FallbackTransitionHandler
        verify(mFallbackTransitionHandler).startAnimation(eq(mTransitionToken), eq(info),
                any(), any(), any());

        // Verify no shared animation modifications occurred
        verify(startTransaction, never()).setAlpha(eq(expectedLeash), anyFloat());
    }

    @Test
    public void testUpdateAnimationDoesNotProduceNaN() {
        final SurfaceControl taskLeash = mock(SurfaceControl.class);
        final SurfaceControl canvas = mock(SurfaceControl.class);
        final SurfaceControl.Transaction transaction = mock(SurfaceControl.Transaction.class);
        final CommonAnimator commonAnimator = mock(CommonAnimator.class);
        final Rect cropRect = new Rect();

        when(taskLeash.isValid()).thenReturn(true);
        when(canvas.isValid()).thenReturn(true);

        final Rect startBounds = new Rect(0, 0, 1000, 1000);
        final Rect endBounds = new Rect(0, 0, 10, 10); // xScale = 0.01f

        final TransitionInfo.Change change = mock(TransitionInfo.Change.class);
        when(change.getMode()).thenReturn(android.view.WindowManager.TRANSIT_OPEN);
        when(change.getStartAbsBounds()).thenReturn(startBounds);

        final SharedSurfaceHandlerInfo handlerInfo = mock(SharedSurfaceHandlerInfo.class);
        when(handlerInfo.getSharedSurfaceBounds()).thenReturn(endBounds);

        final SharedAnimationState state =
                new SharedAnimationState(
                        mock(IBinder.class), mock(TransitionInfo.class), change,
                        mock(SharedSurfaceProviderInfo.class),
                        mock(Transitions.TransitionFinishCallback.class),
                        mMainExecutor, mAnimExecutor, canvas,
                        1000 /* maxAnimationDurationMs */);
        state.mHandlerInfo = handlerInfo;

        final SharedSurfaceTransitionUtil.FrameTransform frameTransform =
                new SharedSurfaceTransitionUtil.FrameTransform(true /* isOpening */);

        state.deployAnimator(SharedAnimationParams.ANIMATION_SCALE,
                commonAnimator, frameTransform, 0f, 1f);

        // Capture the update listener attached by deployAnimator
        final ArgumentCaptor<CommonAnimator.OnUpdateListener> listenerCaptor =
                ArgumentCaptor.forClass(CommonAnimator.OnUpdateListener.class);
        verify(commonAnimator).addUpdateListener(listenerCaptor.capture());

        // Simulate a undershoot (progress bounces to -0.05f)
        listenerCaptor.getValue().onUpdate(-0.05f, 0f);
        SharedSurfaceTransitionUtil.updateAnimation(startBounds.width(), startBounds.height(),
                taskLeash, canvas, transaction, cropRect, frameTransform, true);

        final ArgumentCaptor<Float> xCaptor = ArgumentCaptor.forClass(Float.class);
        final ArgumentCaptor<Float> yCaptor = ArgumentCaptor.forClass(Float.class);

        verify(transaction, atLeastOnce()).setScale(eq(taskLeash),
                xCaptor.capture(), yCaptor.capture());

        for (float x : xCaptor.getAllValues()) {
            assertFalse("X scale should not be NaN", Float.isNaN(x));
            assertFalse("X scale should not be Infinity", Float.isInfinite(x));
        }
        for (float y : yCaptor.getAllValues()) {
            assertFalse("Y scale should not be NaN", Float.isNaN(y));
            assertFalse("Y scale should not be Infinity", Float.isInfinite(y));
        }
    }

    private TransitionInfo createTransitionInfo(SharedSurfaceProviderInfo providerInfo) {
        final TransitionInfoBuilder builder = new TransitionInfoBuilder(
                android.view.WindowManager.TRANSIT_OPEN, 0);
        final TransitionInfo.Change change = new TransitionInfo.Change(
                mock(android.window.WindowContainerToken.class), mock(SurfaceControl.class));
        change.setMode(android.view.WindowManager.TRANSIT_OPEN);
        change.setStartAbsBounds(new Rect(0, 0, 100, 100));

        final SurfaceControl leash = mock(SurfaceControl.class);
        when(leash.isValid()).thenReturn(true);
        change.setLeash(leash);

        final TransitionInfo.AnimationOptions options =
                TransitionInfo.AnimationOptions.makeCommonAnimOptions("test");
        options.setSharedAnimationProvider(providerInfo);
        change.setAnimationOptions(options);

        final SurfaceControl pivotLeash = mock(SurfaceControl.class);
        when(pivotLeash.isValid()).thenReturn(true);
        final TransitionInfo.Change pivotChange = new TransitionInfo.Change(
                providerInfo.mPivotToken, pivotLeash);

        builder.addChange(change);
        builder.addChange(pivotChange);
        return builder.build();
    }

    private TransitionInfo.Change getAnimationChange(TransitionInfo info) {
        for (int i = info.getChanges().size() - 1; i >= 0; --i) {
            if (info.getChanges().get(i).getAnimationOptions() != null) {
                return info.getChanges().get(i);
            }
        }
        return null;
    }

    private SharedSurfaceProviderInfo createProviderInfo(ISharedAnimationProvider provider) {
        final SharedSurfaceProviderInfo providerInfo = new SharedSurfaceProviderInfo();
        providerInfo.mISharedAnimationProvider = provider;
        providerInfo.mFilter = new SharedAnimationFilter.Builder().setPackageName("test").build();
        providerInfo.mSharedAnimationParams = new SharedAnimationParams();
        providerInfo.mPivotToken = mock(android.window.WindowContainerToken.class);
        if (org.mockito.Mockito.mockingDetails(provider).isMock()) {
            when(provider.asBinder()).thenReturn(mock(IBinder.class));
        }
        return providerInfo;
    }

    static class TestSharedAnimationProvider extends ISharedAnimationProvider.Stub {

        private final IBinder mBinder = new Binder();
        private boolean mSimulateTimeout = false;
        private SharedSurfaceHandlerInfo mHandlerInfo;
        private ISharedAnimationReady mReadyCallback;

        TestSharedAnimationProvider() {
            mHandlerInfo = mock(SharedSurfaceHandlerInfo.class);
            when(mHandlerInfo.getSharedSurfaceBounds()).thenReturn(new Rect(0, 0, 100, 100));
        }

        void setSimulateTimeout(boolean simulateTimeout) {
            mSimulateTimeout = simulateTimeout;
        }

        void setHandlerInfo(@Nullable SharedSurfaceHandlerInfo handlerInfo) {
            mHandlerInfo = handlerInfo;
        }

        ISharedAnimationReady getReadyCallback() {
            return mReadyCallback;
        }

        @Override
        public IBinder asBinder() {
            return mBinder;
        }

        @Override
        public void createSurfaceHandler(@NonNull SharedAnimationFilter filter,
                @NonNull SurfaceControl canvas, int width, int height,
                @NonNull ISharedAnimationReady ready) throws RemoteException {
            mReadyCallback = ready;
            if (!mSimulateTimeout) {
                ready.onHandlerReady(mHandlerInfo);
            }
        }
    }
}
