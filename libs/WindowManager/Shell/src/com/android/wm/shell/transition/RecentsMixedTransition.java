/*
 * Copyright (C) 2023 The Android Open Source Project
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

import static android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_UNOCCLUDING;

import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_UNDEFINED;
import static com.android.wm.shell.transition.DefaultMixedHandler.handoverTransitionLeashes;
import static com.android.window.flags.Flags.enableDesktopFirstPolicySourceAwareLaunchRootBugfix;
import static com.android.window.flags.Flags.enablePreserveDesktopZOrderOnExit;
import static com.android.window.flags.Flags.enableRecentsDuringBubblesMixedTransition;
import static com.android.wm.shell.transition.MixedTransitionHelper.animateEnterPipFromSplit;
import static com.android.wm.shell.transition.MixedTransitionHelper.animateKeyguard;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.IBinder;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.WindowContainerTransaction;

import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.bubbles.BubbleHelper;
import com.android.wm.shell.bubbles.transitions.BubbleTransitions;
import com.android.wm.shell.desktopmode.DesktopTasksController;
import com.android.wm.shell.desktopmode.DisplayDisconnectTransitionHandler;
import com.android.wm.shell.keyguard.KeyguardTransitionHandler;
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerHandler;
import com.android.wm.shell.pip.PipTransitionController;
import com.android.wm.shell.protolog.ShellProtoLogGroup;
import com.android.wm.shell.recents.RecentsTransitionHandler;
import com.android.wm.shell.shared.bubbles.BubbleFeatureConfig;
import com.android.wm.shell.splitscreen.StageCoordinator;
import com.android.wm.shell.taskview.TaskViewTransitions;

class RecentsMixedTransition extends DefaultMixedHandler.MixedTransition {
    private final RecentsTransitionHandler mRecentsHandler;
    private final DesktopTasksController mDesktopTasksController;
    private final TaskViewTransitions mTaskViewTransitions;
    private final BubbleFeatureConfig mBubbleFeatureConfig;
    private final int mDisplayId;

    /**
     * The id of the desk that was active when the transition started. Only set when {@link #mType}
     * is {@link DefaultMixedHandler.MixedTransition#TYPE_RECENTS_DURING_DESKTOP}.
     */
    @Nullable
    private final Integer mActiveDeskIdOnStart;

    RecentsMixedTransition(@MixedTransitionType int type, IBinder transition, Transitions player,
            MixedTransitionHandler mixedHandler, PipTransitionController pipHandler,
            StageCoordinator splitHandler, KeyguardTransitionHandler keyguardHandler,
            RecentsTransitionHandler recentsHandler, DesktopTasksController desktopTasksController,
            @Nullable DisplayDisconnectTransitionHandler displayDisconnectTransitionHandler,
            BubbleTransitions bubbleTransitions, BubbleHelper bubbleHelper,
            TaskViewTransitions taskViewTransitions, BubbleFeatureConfig bubbleFeatureConfig,
            @Nullable PinnedLayerHandler pinnedLayerHandler, int displayId) {
        super(type, transition, player, mixedHandler, pipHandler, splitHandler, keyguardHandler,
                displayDisconnectTransitionHandler, bubbleTransitions, bubbleHelper,
                pinnedLayerHandler);
        mRecentsHandler = recentsHandler;
        mDesktopTasksController = desktopTasksController;
        mTaskViewTransitions = taskViewTransitions;
        mBubbleFeatureConfig = bubbleFeatureConfig;
        mLeftoversHandler = mRecentsHandler;
        mActiveDeskIdOnStart = mType == TYPE_RECENTS_DURING_DESKTOP
                ? mDesktopTasksController.getActiveDeskId(displayId) : null;
        mDisplayId = displayId;
    }

    @Override
    boolean startAnimation(
            @NonNull IBinder transition, @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startTransaction,
            @NonNull SurfaceControl.Transaction finishTransaction,
            @NonNull Transitions.TransitionFinishCallback finishCallback) {
        return switch (mType) {
            case TYPE_RECENTS_DURING_DESKTOP ->
                    animateRecentsDuringDesktop(
                            info, startTransaction, finishTransaction, finishCallback);
            case TYPE_RECENTS_DURING_KEYGUARD ->
                    animateRecentsDuringKeyguard(
                            info, startTransaction, finishTransaction, finishCallback);
            case TYPE_RECENTS_DURING_SPLIT ->
                    animateRecentsDuringSplit(
                            info, startTransaction, finishTransaction, finishCallback);
            default -> throw new IllegalStateException(
                    "Starting Recents mixed animation with unknown or illegal type: " + mType);
        };
    }

    private boolean animateRecentsDuringDesktop(
            @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startTransaction,
            @NonNull SurfaceControl.Transaction finishTransaction,
            @NonNull Transitions.TransitionFinishCallback finishCallback) {
        ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                "Transition for Recents during Desktop #%d", info.getDebugId());

        if (mInfo == null) {
            mInfo = info;
            mFinishT = finishTransaction;
            mFinishCB = finishCallback;
        }
        Transitions.TransitionFinishCallback finishCB = wct -> {
            mInFlightSubAnimations--;
            if (mInFlightSubAnimations == 0) {
                finishCallback.onTransitionFinished(wct);
            }
        };

        mInFlightSubAnimations++;
        boolean consumed = mRecentsHandler.startAnimation(
                mTransition, info, startTransaction, finishTransaction, finishCB);
        if (!consumed) {
            mInFlightSubAnimations--;
            return false;
        }
        if (mDesktopTasksController != null) {
            mDesktopTasksController.syncSurfaceState(info, finishTransaction);
            return true;
        }

        return false;
    }

    private boolean animateRecentsDuringKeyguard(
            @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startTransaction,
            @NonNull SurfaceControl.Transaction finishTransaction,
            @NonNull Transitions.TransitionFinishCallback finishCallback) {
        ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                "Mixed transition for Recents during Keyguard #%d", info.getDebugId());

        if (!mKeyguardHandler.isKeyguardShowing() || mKeyguardHandler.isKeyguardAnimating()) {
            ProtoLog.w(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                    "Cancel mixed transition because keyguard state was changed #%d",
                    info.getDebugId());
            return false;
        }
        if (mInfo == null) {
            mInfo = info;
            mFinishT = finishTransaction;
            mFinishCB = finishCallback;
        }
        return startSubAnimation(mRecentsHandler, info, startTransaction, finishTransaction);
    }

    private boolean animateRecentsDuringSplit(
            @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startTransaction,
            @NonNull SurfaceControl.Transaction finishTransaction,
            @NonNull Transitions.TransitionFinishCallback finishCallback) {
        ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                "Mixed transition for Recents during split screen #%d", info.getDebugId());

        for (int i = info.getChanges().size() - 1; i >= 0; --i) {
            final TransitionInfo.Change change = info.getChanges().get(i);
            // Pip auto-entering info might be appended to recent transition like pressing
            // home-key in 3-button navigation. This offers split handler the opportunity to
            // handle split to pip animation.
            if (mPipHandler.isEnteringPip(change, info.getType())
                    && mSplitHandler.getSplitItemPosition(change.getLastParent())
                    != SPLIT_POSITION_UNDEFINED) {
                return animateEnterPipFromSplit(this, info, startTransaction, finishTransaction,
                        finishCallback, mPlayer, mMixedHandler, mPipHandler, mSplitHandler,
                        mPinnedLayerHandler, /*replacingPip*/ false);
            }
        }

        // Split-screen is only interested in the recents transition finishing (and merging), so
        // just wrap finish and start recents animation directly.
        Transitions.TransitionFinishCallback finishCB = (wct) -> {
            mInFlightSubAnimations = 0;
            // If pair-to-pair switching, the post-recents clean-up isn't needed.
            wct = wct != null ? wct : new WindowContainerTransaction();
            if (mAnimType != ANIM_TYPE_PAIR_TO_PAIR) {
                // We've dispatched to the mLeftoversHandler to handle the rest of the transition
                // and called onRecentsInSplitAnimationStart(), but if the recents handler is not
                // actually handling the transition, then onRecentsInSplitAnimationFinishing()
                // won't actually get called by the recents handler.  In such cases, we still need
                // to clean up after the changes from the start call.
                boolean splitNotifiedByRecents = mRecentsHandler == mLeftoversHandler;
                if (!splitNotifiedByRecents) {
                    mSplitHandler.onRecentsInSplitAnimationFinishing(
                            mSplitHandler.wctIsReorderingSplitToTop(wct),
                            wct, finishTransaction, mInfo);
                }
            } else {
                // notify pair-to-pair recents animation finish
                mSplitHandler.onRecentsPairToPairAnimationFinish(wct);
            }
            mSplitHandler.onTransitionAnimationComplete();
            finishCallback.onTransitionFinished(wct);
        };
        mInFlightSubAnimations = 1;
        mSplitHandler.onRecentsInSplitAnimationStart(info);
        final boolean handled = mLeftoversHandler.startAnimation(
                mTransition, info, startTransaction, finishTransaction, finishCB);
        if (!handled) {
            mSplitHandler.onRecentsInSplitAnimationCanceled(mInfo);
        }
        return handled;
    }

    /**
     * Called when the recents animation during split is about to finish.
     */
    void onAnimateRecentsDuringSplitFinishing(boolean returnToApp,
            @NonNull WindowContainerTransaction finishWct,
            @NonNull SurfaceControl.Transaction finishT) {
        if (mAnimType != ANIM_TYPE_PAIR_TO_PAIR) {
            mSplitHandler.onRecentsInSplitAnimationFinishing(
                    returnToApp, finishWct, finishT, mInfo);
        }
    }

    /**
     * Called when the recents animation during desktop is about to finish.
     */
    void onAnimateRecentsDuringDesktopFinishing(boolean returnToApp,
            @NonNull WindowContainerTransaction finishWct) {
        // Keep desk behind split-screen tasks to maintain Back target.
        boolean skipReorder = enablePreserveDesktopZOrderOnExit()
                && !enableDesktopFirstPolicySourceAwareLaunchRootBugfix()
                && !returnToApp && mSplitHandler.isPendingEnter(mTransition);
        mDesktopTasksController.onRecentsInDesktopAnimationFinishing(mTransition, finishWct,
                returnToApp, mActiveDeskIdOnStart, skipReorder);
    }

    @Override
    void mergeAnimation(
            @NonNull IBinder transition, @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startT, @NonNull SurfaceControl.Transaction finishT,
            @NonNull IBinder mergeTarget,
            @NonNull Transitions.TransitionFinishCallback finishCallback) {
        switch (mType) {
            case TYPE_RECENTS_DURING_DESKTOP:
                boolean isBubbleTransition = false;
                if (enableRecentsDuringBubblesMixedTransition()
                        && mBubbleFeatureConfig.isPinningEnabled(mDisplayId)) {
                    for (TransitionInfo.Change change : info.getChanges()) {
                        if (change.getTaskInfo() != null
                                && mBubbleHelper.isBubbleTask(change.getTaskInfo())) {
                            isBubbleTransition = true;
                            break;
                        }
                    }
                }
                if (isBubbleTransition) {
                    ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                            "RecentsMixedTransition.mergeAnimation: merging bubble transition");
                    if (startSubAnimation(mTaskViewTransitions, info, startT, finishT)) {
                        finishCallback.onTransitionFinished(null);
                    } else {
                        startT.apply();
                        finishCallback.onTransitionFinished(null);
                    }
                } else {
                    mLeftoversHandler.mergeAnimation(transition, info, startT, finishT, mergeTarget,
                            finishCallback);
                }
                return;
            case TYPE_RECENTS_DURING_KEYGUARD:
                if ((info.getFlags() & TRANSIT_FLAG_KEYGUARD_UNOCCLUDING) != 0) {
                    handoverTransitionLeashes(mInfo, info, startT, finishT);
                    if (animateKeyguard(
                            this, info, startT, finishT, mFinishCB, mKeyguardHandler,
                            mPipHandler)) {
                        finishCallback.onTransitionFinished(null);
                    }
                }
                mLeftoversHandler.mergeAnimation(transition, info, startT, finishT, mergeTarget,
                        finishCallback);
                return;
            case TYPE_RECENTS_DURING_SPLIT:
                if (mSplitHandler.isPendingEnter(transition)) {
                    // Recents -> enter-split means that we are switching from one pair to
                    // another pair.
                    mAnimType = DefaultMixedHandler.MixedTransition.ANIM_TYPE_PAIR_TO_PAIR;
                }
                mLeftoversHandler.mergeAnimation(transition, info, startT, finishT, mergeTarget,
                        finishCallback);
                return;
            default:
                throw new IllegalStateException("Playing a Recents mixed transition with unknown or"
                        + " illegal type: " + mType);
        }
    }

    @Override
    void onTransitionConsumed(
            @NonNull IBinder transition, boolean aborted,
            @Nullable SurfaceControl.Transaction finishT) {
        switch (mType) {
            case TYPE_RECENTS_DURING_DESKTOP:
            case TYPE_RECENTS_DURING_SPLIT:
            case TYPE_RECENTS_DURING_KEYGUARD:
                mLeftoversHandler.onTransitionConsumed(transition, aborted, finishT);
                break;
            default:
                break;
        }

        if (mHasRequestToRemote) {
            mPlayer.getRemoteTransitionHandler().onTransitionConsumed(transition, aborted, finishT);
        }
    }
}
