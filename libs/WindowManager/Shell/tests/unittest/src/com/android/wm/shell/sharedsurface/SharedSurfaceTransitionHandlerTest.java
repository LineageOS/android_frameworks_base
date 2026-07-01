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

import static com.android.wm.shell.sharedsurface.SharedSurfaceTestUtil.TestSharedAnimationProvider;
import static com.android.wm.shell.sharedsurface.SharedSurfaceTestUtil.createProviderInfo;
import static com.android.wm.shell.sharedsurface.SharedSurfaceTestUtil.createTransitionInfo;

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
import android.os.IBinder;
import android.os.RemoteException;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.sharedsurface.CommonAnimator;
import android.window.sharedsurface.SharedAnimationParams;
import android.window.sharedsurface.SharedSurfaceHandlerInfo;
import android.window.sharedsurface.SharedSurfaceProviderInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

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
                        () -> {}, mMainExecutor, mAnimExecutor, canvas,
                        1000 /* maxAnimationDurationMs */);
        state.mHandlerInfo = handlerInfo;

        final SharedSurfaceTransitionUtil.FrameTransform frameTransform =
                new SharedSurfaceTransitionUtil.FrameTransform(true /* isOpening */);

        state.deployAnimator(SharedAnimationParams.ANIMATION_SCALE,
                commonAnimator, frameTransform, null /* startFrom */, 0f, 1f);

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

    private TransitionInfo.Change getAnimationChange(TransitionInfo info) {
        for (int i = info.getChanges().size() - 1; i >= 0; --i) {
            if (info.getChanges().get(i).getAnimationOptions() != null) {
                return info.getChanges().get(i);
            }
        }
        return null;
    }
}
