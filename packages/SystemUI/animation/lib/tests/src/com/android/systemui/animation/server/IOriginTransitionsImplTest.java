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

package com.android.systemui.animation.server;

import static com.google.common.truth.Truth.assertThat;

import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.view.SurfaceControl;
import android.view.WindowManager;
import android.window.ActivityTransitionInfo;
import android.window.IRemoteTransition;
import android.window.IRemoteTransitionFinishedCallback;
import android.window.RemoteTransition;
import android.window.TransitionInfo;
import android.window.WindowAnimationState;
import android.window.WindowContainerTransaction;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.wm.shell.shared.ShellTransitions;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.concurrent.Executor;



/**
 * Unit tests for {@link IOriginTransitionsImpl}.
 *
 * Build/Install/Run:
 *  atest PlatformAnimationLibServerTests
 */
@SmallTest
@RunWith(JUnit4.class)
public class IOriginTransitionsImplTest {

    private Context mContext;
    private FakeShellTransitions mShellTransitions;
    private IOriginTransitionsImpl mImpl;

    @Before
    public void setUp() {
        Context targetContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mContext = new FakeContext(targetContext);
        mShellTransitions = new FakeShellTransitions();
        mImpl = new IOriginTransitionsImpl(mContext, mShellTransitions);
    }

    @Test
    public void testBinderDeathAbortsTransition() throws RemoteException {
        FakeRemoteTransition appTransition = new FakeRemoteTransition();
        RemoteTransition launchTransition = new RemoteTransition(appTransition, "Launch");

        RemoteTransition originTransition =
                mImpl.makeOriginTransition(launchTransition, launchTransition);

        IRemoteTransition originRemote = originTransition.getRemoteTransition();
        IBinder token = new Binder();
        TransitionInfo info = new TransitionInfo(WindowManager.TRANSIT_OPEN, 0);
        TransitionInfo.Change openingChange = new TransitionInfo.Change(null, null);
        openingChange.setMode(WindowManager.TRANSIT_OPEN);
        openingChange.setActivityTransitionInfo(
                new ActivityTransitionInfo(
                        new ComponentName("test", "OpeningActivity"), -1));
        TransitionInfo.Change closingChange = new TransitionInfo.Change(null, null);
        closingChange.setMode(WindowManager.TRANSIT_CLOSE);
        closingChange.setActivityTransitionInfo(
                new ActivityTransitionInfo(
                        new ComponentName("test", "ClosingActivity"), -1));
        info.addChange(openingChange);
        info.addChange(closingChange);

        SurfaceControl.Transaction t = new SurfaceControl.Transaction();
        FakeFinishCallback finishCallback = new FakeFinishCallback();

        originRemote.startAnimation(token, info, t, finishCallback);

        assertThat(appTransition.started()).isTrue();

        // Verify that we linked to death
        assertThat(((FakeBinder) appTransition.asBinder()).linkedToDeath()).isTrue();

        // Simulate binder death
        appTransition.triggerDeath();

        // Verify that destroy was called (via unregisterRemote)
        assertThat(mShellTransitions.unregistered()).isTrue();

        // Verify that finishCallback was called
        assertThat(finishCallback.finished()).isTrue();
    }

    private static class FakeBinder extends Binder {
        private IBinder.DeathRecipient mDeathRecipient;
        private boolean mLinkedToDeath;

        @Override
        public void linkToDeath(IBinder.DeathRecipient recipient, int flags) {
            mDeathRecipient = recipient;
            mLinkedToDeath = true;
        }

        @Override
        public boolean unlinkToDeath(IBinder.DeathRecipient recipient, int flags) {
            mDeathRecipient = null;
            return true;
        }

        public boolean linkedToDeath() {
            return mLinkedToDeath;
        }

        public void triggerDeath() {
            if (mDeathRecipient != null) {
                mDeathRecipient.binderDied();
            }
        }
    }

    private static class FakeRemoteTransition extends IRemoteTransition.Stub {
        private final FakeBinder mBinder = new FakeBinder();
        private boolean mStarted;

        @Override
        public IBinder asBinder() {
            return mBinder;
        }

        @Override
        public void startAnimation(
                IBinder token,
                TransitionInfo info,
                SurfaceControl.Transaction t,
                IRemoteTransitionFinishedCallback finishCallback)
                throws RemoteException {
            mStarted = true;
        }

        @Override
        public void mergeAnimation(
                IBinder transition,
                TransitionInfo info,
                SurfaceControl.Transaction t,
                IBinder mergeTarget,
                IRemoteTransitionFinishedCallback finishCallback) {}

        @Override
        public void takeOverAnimation(
                IBinder transition,
                TransitionInfo info,
                SurfaceControl.Transaction t,
                IRemoteTransitionFinishedCallback finishCallback,
                WindowAnimationState[] states) {}

        @Override
        public void onTransitionConsumed(IBinder transition, boolean aborted) {}

        public void triggerDeath() {
            mBinder.triggerDeath();
        }

        public boolean started() {
            return mStarted;
        }
    }

    private static class FakeFinishCallback extends IRemoteTransitionFinishedCallback.Stub {
        private boolean mFinished;

        @Override
        public void onTransitionFinished(
                WindowContainerTransaction wct, SurfaceControl.Transaction sct) {
            mFinished = true;
        }

        public boolean finished() {
            return mFinished;
        }
    }

    private static class FakeShellTransitions implements ShellTransitions {
        private boolean mUnregistered;

        @Override
        public void registerRemote(RemoteTransition remoteTransition) {}

        @Override
        public void registerRemoteForTakeover(RemoteTransition remoteTransition) {}

        @Override
        public void unregisterRemote(RemoteTransition remoteTransition) {
            mUnregistered = true;
        }

        public boolean unregistered() {
            return mUnregistered;
        }
    }

    private static class FakeContext extends ContextWrapper {
        FakeContext(Context base) {
            super(base);
        }

        @Override
        public void enforceCallingPermission(String permission, String message) {
            // No-op to bypass permission check in tests
        }

        @Override
        public Executor getMainExecutor() {
            return Runnable::run; // Use direct executor for tests
        }
    }
}
