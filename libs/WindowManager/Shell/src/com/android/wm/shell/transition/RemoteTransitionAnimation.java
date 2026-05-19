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
package com.android.wm.shell.transition;

import static android.view.WindowManager.TRANSIT_SLEEP;

import android.annotation.NonNull;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Log;
import android.view.SurfaceControl;
import android.window.IRemoteTransition;
import android.window.IRemoteTransitionFinishedCallback;
import android.window.TransitionInfo;
import android.window.WindowAnimationState;
import android.window.WindowContainerToken;
import android.window.WindowContainerTransaction;

import com.android.wm.shell.common.ShellExecutor;

import java.util.ArrayList;
import java.util.List;

/**
 * A {@link ITransitionAnimation} that wraps an {@link IRemoteTransition}.
 */
public class RemoteTransitionAnimation implements ITransitionAnimation {
    private static final String TAG = "RemoteTransitionAnimation";
    private final IRemoteTransition mRemote;
    private final IBinder mTransition;
    private final SurfaceControl.Transaction mStartT;
    private final ShellExecutor mMainExecutor;

    public RemoteTransitionAnimation(@NonNull IRemoteTransition remote,
            @NonNull IBinder transition, @NonNull SurfaceControl.Transaction startT,
            @NonNull ShellExecutor mainExecutor) {
        mRemote = remote;
        mTransition = transition;
        mStartT = startT;
        mMainExecutor = mainExecutor;
    }

    @Override
    public void start(@NonNull TransitionInfo info, @NonNull List<WindowAnimationState> from,
            @NonNull IFinishedCallback onFinished) {
        final IRemoteTransitionFinishedCallback cb = new IRemoteTransitionFinishedCallback.Stub() {
            @Override
            public void onTransitionFinished(WindowContainerTransaction wct,
                    SurfaceControl.Transaction sct) {
                mMainExecutor.execute(() ->  onFinished.onFinished(sct));
            }
        };
        try {
            mRemote.startAnimation(mTransition, info, mStartT, cb);
        } catch (RemoteException e) {
            Log.e(TAG, "Error starting remote animation", e);
            onFinished.onFinished(null);
        }
    }

    private void endRemoteSync(@NonNull SurfaceControl.Transaction startTransaction) {
        final IBinder fakeTransition = new Binder();
        final TransitionInfo fakeInfo = new TransitionInfo(TRANSIT_SLEEP, 0x0);
        final IRemoteTransitionFinishedCallback fakeFinishCb =
                new IRemoteTransitionFinishedCallback.Stub() {
                    @Override
                    public void onTransitionFinished(WindowContainerTransaction wct,
                            SurfaceControl.Transaction sct) {
                        if (sct != null) {
                            sct.apply();
                        }
                    }
                };
        try {
            mRemote.mergeAnimation(
                    fakeTransition, fakeInfo, startTransaction, mTransition, fakeFinishCb);
        } catch (RemoteException e) {
            Log.e(TAG, "Error merging remote animation", e);
        }
    }

    @NonNull
    @Override
    public DetachResult detach(@NonNull List<WindowContainerToken> containers,
            @NonNull SurfaceControl.Transaction startTransaction) {
        final List<WindowAnimationState> states = new ArrayList<>(containers.size());
        for (int i = 0; i < containers.size(); i++) {
            states.add(new WindowAnimationState());
        }
        endRemoteSync(startTransaction);
        return new DetachResult(states);
    }

    @Override
    public void end() {
        endRemoteSync(new SurfaceControl.Transaction());
    }

    @NonNull
    @Override
    public String getDebugName() {
        return "RemoteTransitionAnimation(" + mRemote.toString() + ")";
    }
}
