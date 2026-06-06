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

package com.android.wm.shell.keyguard;

import static android.app.WindowConfiguration.ACTIVITY_TYPE_DREAM;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_LOCKED;
import static android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_OCCLUDING;
import static android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_UNOCCLUDING;
import static android.view.WindowManager.TRANSIT_TO_BACK;
import static android.view.WindowManager.TRANSIT_TO_FRONT;

import static com.android.wm.shell.shared.TransitionUtil.isOpeningType;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.IBinder;
import android.os.RemoteException;
import android.view.SurfaceControl;
import android.window.IRemoteTransition;
import android.window.IRemoteTransitionFinishedCallback;
import android.window.RemoteTransitionStub;
import android.window.TransitionInfo;
import android.window.WindowContainerToken;

import com.android.window.flags.Flags;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.shared.TransitionUtil;
import com.android.wm.shell.transition.AnimationPlan;
import com.android.wm.shell.transition.ITransitionAnimation;
import com.android.wm.shell.transition.ITransitionPlanner;
import com.android.wm.shell.transition.RemoteTransitionAnimation;

import java.util.ArrayList;
import java.util.List;

/**
 * Distributes Keyguard-related changes to corresponding keyguard animations.
 */
public class KeyguardTransitionPlanner implements ITransitionPlanner {
    private static final String TAG = "KeyguardTransitionPlanner";
    private static final boolean ENABLE_NEW_KEYGUARD_SHELL_TRANSITIONS =
            Flags.ensureKeyguardDoesTransitionStartingBugFix();
    private final WindowContainerToken mKeyguardProxy =
            WindowContainerToken.createProxy("KeyguardProxy");
    @Nullable
    private KeyguardTransitionHandler mHandler;
    private final ShellExecutor mMainExecutor;

    public void setHandler(@NonNull KeyguardTransitionHandler handler) {
        mHandler = handler;
    }

    public KeyguardTransitionPlanner(@NonNull ShellExecutor mainExecutor) {
        mMainExecutor = mainExecutor;
    }

    @Nullable
    @Override
    public void plan(@NonNull AnimationPlan plan, @NonNull TransitionInfo fullInfo,
            @NonNull IBinder transition, @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startTransaction) {
        if (mHandler == null || !KeyguardTransitionHandler.handles(info)) {
            return;
        }

        TransitionInfo.Change displayAreaChg = null;
        TransitionInfo.Change dreamTaskOpening = null;
        final List<TransitionInfo.Change> relevantChanges = new ArrayList<>();

        for (int i = info.getChanges().size() - 1; i >= 0; --i) {
            final TransitionInfo.Change change = info.getChanges().get(i);
            if (change.getEndDisplayId() != DEFAULT_DISPLAY) continue;

            final boolean isTask = change.getTaskInfo() != null;
            final boolean isWallpaper = TransitionUtil.isWallpaper(change);
            final boolean isDisplayArea =
                    (change.getFlags() & TransitionInfo.FLAG_IS_TASK_DISPLAY_AREA) != 0;

            if (isDisplayArea) {
                displayAreaChg = change;
                relevantChanges.add(change);
            } else if (isTask) {
                if (isOpeningType(change.getMode())
                        && change.getTaskInfo().getActivityType() == ACTIVITY_TYPE_DREAM) {
                    dreamTaskOpening = change;
                }
                relevantChanges.add(change);
            } else if (isWallpaper) {
                relevantChanges.add(change);
            }
        }

        IRemoteTransition remoteHandler = null;
        if (KeyguardTransitionHandler.isKeyguardGoingAway(info)) {
            remoteHandler = mHandler.getExitTransition();
        } else if (KeyguardTransitionHandler.isKeyguardAppearing(info)) {
            remoteHandler = mHandler.getAppearTransition();
        } else if (isKeyguardLocked(info)) {
            final boolean isOccluding = !ENABLE_NEW_KEYGUARD_SHELL_TRANSITIONS
                    ? (info.getFlags() & TRANSIT_FLAG_KEYGUARD_OCCLUDING) != 0
                    : (displayAreaChg != null && displayAreaChg.getMode() == TRANSIT_TO_FRONT);

            final boolean isUnoccluding = !ENABLE_NEW_KEYGUARD_SHELL_TRANSITIONS
                    ? (info.getFlags() & TRANSIT_FLAG_KEYGUARD_UNOCCLUDING) != 0
                    : (displayAreaChg != null && displayAreaChg.getMode() == TRANSIT_TO_BACK);

            if (isOccluding) {
                if (dreamTaskOpening != null) {
                    remoteHandler = mHandler.getOccludeByDreamTransition();
                } else {
                    remoteHandler = mHandler.getOccludeTransition();
                }
            } else if (isUnoccluding) {
                remoteHandler = mHandler.getUnoccludeTransition();
            }
        }

        if (remoteHandler == null) {
            return;
        }

        var remoteTransitionFiltered = removeKgProxyBeforeAnimation(remoteHandler);

        final ITransitionAnimation kgAnim = new RemoteTransitionAnimation(
                remoteTransitionFiltered, transition, startTransaction, mMainExecutor);

        for (int i = 0; i < relevantChanges.size(); i++) {
            plan.setAnimation(relevantChanges.get(i).getContainer(), kgAnim);
        }
        final TransitionInfo.Change kgChg = new TransitionInfo.Change(mKeyguardProxy,
                new SurfaceControl.Builder().setName("KeyguardProxy").build());
        info.addChange(kgChg);
        plan.setAnimation(kgChg.getContainer(), kgAnim);
    }

    private IRemoteTransition removeKgProxyBeforeAnimation(
            @NonNull IRemoteTransition remote) {
        return new RemoteTransitionStub() {
            @Override
            public void startAnimation(IBinder token, TransitionInfo remoteInfo,
                    SurfaceControl.Transaction t,
                    IRemoteTransitionFinishedCallback finishCallback) throws RemoteException {
                remoteInfo.getChanges().removeIf(c -> mKeyguardProxy.equals(c.getContainer()));
                remote.startAnimation(token, remoteInfo, t, finishCallback);
            }

            @Override
            public void mergeAnimation(IBinder token, TransitionInfo remoteInfo,
                    SurfaceControl.Transaction t, IBinder mergeTarget,
                    IRemoteTransitionFinishedCallback finishCallback) throws RemoteException {
                remoteInfo.getChanges().removeIf(c -> mKeyguardProxy.equals(c.getContainer()));
                remote.mergeAnimation(token, remoteInfo, t, mergeTarget, finishCallback);
            }
        };
    }

    private static boolean isKeyguardLocked(TransitionInfo info) {
        return (info.getFlags() & TRANSIT_FLAG_KEYGUARD_LOCKED) != 0;
    }

    @Override
    @NonNull
    public String getDebugName() {
        return "Keyguard";
    }
}
