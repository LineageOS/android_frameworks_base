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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.WindowAnimationState;
import android.window.WindowContainerToken;
import android.window.sharedsurface.SharedSurfaceProviderInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.TestShellExecutor;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.transition.AnimationPlan;
import com.android.wm.shell.transition.DetachResult;
import com.android.wm.shell.transition.ITransitionAnimation;
import com.android.wm.shell.transition.NoAnimation;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.List;

/**
 * Tests for {@link SharedSurfacePlanner} and {@link SharedSurfaceAnimation}.
 *
 * Build/Install/Run:
 *  atest WMShellUnitTests:SharedSurfacePlannerTest
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SharedSurfacePlannerTest extends ShellTestCase {

    private IBinder mTransitionToken;
    @Mock
    private Runnable mFinishCallback;
    @Mock
    private ITransitionAnimation.IFinishedCallback mOnFinishedCallback;
    @Mock
    private TransactionPool mTransactionPool;
    @Mock
    private SurfaceControl.Transaction mTransaction;

    private TestShellExecutor mMainExecutor;
    private TestShellExecutor mAnimExecutor;
    private SharedSurfacePlanner mPlanner;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mTransitionToken = new Binder();
        mMainExecutor = new TestShellExecutor();
        mAnimExecutor = new TestShellExecutor();
        mPlanner = new SharedSurfacePlanner(mMainExecutor, mAnimExecutor, mTransactionPool);

        doReturn(mTransaction).when(mTransactionPool).acquire();
    }

    @Test
    public void testPlannerCreatesSharedSurfaceAnimation() {
        final SurfaceControl.Transaction startTransaction = mock(SurfaceControl.Transaction.class);
        final TestSharedAnimationProvider provider = new TestSharedAnimationProvider();
        final SharedSurfaceProviderInfo providerInfo = createProviderInfo(provider);
        final TransitionInfo info = createTransitionInfo(providerInfo);

        final AnimationPlan plan = mock(AnimationPlan.class);

        mPlanner.plan(plan, info, mTransitionToken, info, startTransaction);
        final TransitionInfo.Change providerChange = info.getChanges().get(0);
        final TransitionInfo.Change pivotChange = info.getChanges().get(1);

        verify(plan).setAnimation(eq(providerChange.getContainer()),
                isA(SharedSurfaceAnimation.class));
        verify(plan).setAnimation(eq(pivotChange.getContainer()), isA(NoAnimation.class));
        verify(startTransaction).show(eq(providerChange.getLeash()));
        verify(startTransaction).show(eq(pivotChange.getLeash()));
    }

    @Test
    public void testAnimationStartSuccessfulFlow() {
        final SurfaceControl canvas = mock(SurfaceControl.class);
        final TestSharedAnimationProvider provider = new TestSharedAnimationProvider();
        final SharedSurfaceProviderInfo providerInfo = createProviderInfo(provider);
        final TransitionInfo info = createTransitionInfo(providerInfo);
        final TransitionInfo.Change change = info.getChanges().get(0);

        final SharedAnimationState state = new SharedAnimationState(mTransitionToken, info,
                change, providerInfo, mFinishCallback, mMainExecutor, mAnimExecutor, canvas,
                1000 /* maxAnimationDurationMs */);
        final SharedSurfaceAnimation animation = new SharedSurfaceAnimation(state,
                mTransactionPool);
        state.requestSharedSurface(mock(SurfaceControl.Transaction.class),
                animation::onClientSurfaceReady);

        animation.start(info, new ArrayList<>(), mOnFinishedCallback);

        // In TestShellExecutor, executeDelayed appends to mRunnables. Since timeoutRunnable (500ms)
        // was scheduled before onHandlerReady (0ms), swap them so the 0ms runnable executes first.
        final Runnable timeout = mMainExecutor.getCallbacks().remove(0);
        mMainExecutor.getCallbacks().add(timeout);
        mMainExecutor.flushAll();

        // Verify animator start was successfully posted to mAnimExecutor
        assertEquals(1, mAnimExecutor.getCallbacks().size());
    }

    @Test
    public void testAnimationStartTimeoutFallback() {
        final SurfaceControl canvas = mock(SurfaceControl.class);
        final TestSharedAnimationProvider provider = new TestSharedAnimationProvider();
        final SharedSurfaceProviderInfo providerInfo = createProviderInfo(provider);
        final TransitionInfo info = createTransitionInfo(providerInfo);
        final TransitionInfo.Change change = info.getChanges().get(0);

        final SharedAnimationState state = new SharedAnimationState(mTransitionToken, info,
                change, providerInfo, mFinishCallback, mMainExecutor, mAnimExecutor, canvas,
                1000 /* maxAnimationDurationMs */);
        final SharedSurfaceAnimation animation = new SharedSurfaceAnimation(state,
                mTransactionPool);
        state.requestSharedSurface(mock(SurfaceControl.Transaction.class),
                animation::onClientSurfaceReady);

        // Simulating timeout
        provider.setSimulateTimeout(true);
        animation.start(info, new ArrayList<>(), mOnFinishedCallback);

        // Flush main executor to trigger 500ms timeout runnable
        mMainExecutor.flushAll();

        // Verify onFinished(null) invoked
        verify(mOnFinishedCallback).onFinished(null);
    }

    @Test
    public void testAnimationDetachComputesMidFlightState() throws RemoteException {
        final SurfaceControl canvas = mock(SurfaceControl.class);
        final TestSharedAnimationProvider provider = new TestSharedAnimationProvider();
        final SharedSurfaceProviderInfo providerInfo = createProviderInfo(provider);
        final TransitionInfo info = createTransitionInfo(providerInfo);
        final TransitionInfo.Change change = info.getChanges().get(0);

        final SharedAnimationState state = new SharedAnimationState(mTransitionToken, info,
                change, providerInfo, mFinishCallback, mMainExecutor, mAnimExecutor, canvas,
                1000 /* maxAnimationDurationMs */);
        final SharedSurfaceAnimation animation = new SharedSurfaceAnimation(state,
                mTransactionPool);
        state.requestSharedSurface(mock(SurfaceControl.Transaction.class),
                animation::onClientSurfaceReady);

        animation.start(info, new ArrayList<>(), mOnFinishedCallback);
        // In TestShellExecutor, executeDelayed appends to mRunnables. Since timeoutRunnable (500ms)
        // was scheduled before onHandlerReady (0ms), swap them so the 0ms runnable executes first.
        final Runnable timeout = mMainExecutor.getCallbacks().remove(0);
        mMainExecutor.getCallbacks().add(timeout);
        mMainExecutor.flushAll();

        final List<WindowContainerToken> containers = new ArrayList<>();
        containers.add(change.getContainer());

        final SurfaceControl.Transaction startT = mock(SurfaceControl.Transaction.class);
        final DetachResult result = animation.detach(containers, startT);

        assertNotNull(result);
        assertTrue(result.isDone());
        assertEquals(1, result.resultNow().size());
        final WindowAnimationState was = result.resultNow().get(0);
        assertNotNull(was.bounds);
        assertFalse(state.mVaAnimator.isRunning());
    }
}
