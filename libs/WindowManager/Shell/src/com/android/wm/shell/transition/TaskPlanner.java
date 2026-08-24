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

import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.view.WindowManager.TRANSIT_CLOSE;
import static android.view.WindowManager.TRANSIT_OPEN;
import static android.view.WindowManager.TRANSIT_TO_BACK;
import static android.view.WindowManager.TRANSIT_TO_FRONT;
import static android.window.TransitionInfo.FLAG_TRANSLUCENT;

import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_MIXPATCHER;

import android.animation.ValueAnimator;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.SurfaceControl;
import android.view.animation.Animation;
import android.window.TransitionInfo;
import android.window.WindowAnimationState;

import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.policy.TransitionAnimation;
import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.animation.SizeChangeAnimation;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.shared.TransitionUtil;
import com.android.wm.shell.shared.animation.Interpolators;

/**
 * An isolated planner that specifically handles simple Task Open, Close, ToFront and ToBack
 * animations.
 */
public class TaskPlanner implements ITransitionPlanner {

    private final TransactionPool mTransactionPool;
    private final DisplayController mDisplayController;
    private final ShellExecutor mMainExecutor;
    private final ShellExecutor mAnimExecutor;
    private final TransitionAnimation mTransitionAnimation;
    private final CounterRotatorHelper mRotator;
    private final TransitionAnimationHelper.RoundedContentTracker mRoundedContentBounds;

    private static final int SIZE_CHANGE_ANIMATION_DURATION = 400;

    public TaskPlanner(Context context, TransactionPool pool,
            DisplayController displayController, DisplayInsetsController displayInsetsController,
            ShellExecutor mainExecutor, ShellExecutor animExecutor) {
        this(context, pool, displayController, displayInsetsController, mainExecutor, animExecutor,
                new TransitionAnimation(context, false, "TaskPlanner"));
    }

    @VisibleForTesting
    TaskPlanner(Context context, TransactionPool pool,
            DisplayController displayController, DisplayInsetsController displayInsetsController,
            ShellExecutor mainExecutor, ShellExecutor animExecutor,
            TransitionAnimation transitionAnimation) {
        mTransactionPool = pool;
        mDisplayController = displayController;
        mMainExecutor = mainExecutor;
        mAnimExecutor = animExecutor;
        mTransitionAnimation = transitionAnimation;
        mRotator = new CounterRotatorHelper();
        mRoundedContentBounds = new TransitionAnimationHelper.RoundedContentTracker(
                displayController, displayInsetsController);
        mRoundedContentBounds.init();
    }

    @Override
    public void plan(@NonNull AnimationPlan plan, @NonNull TransitionInfo fullInfo,
            @NonNull IBinder transition, @NonNull TransitionInfo plannableInfo,
            @NonNull SurfaceControl.Transaction startTransaction) {

        int topFullscreenOccluderIdx = PlannerAnimationHelper.findTopFullscreenOccluderIdx(
                plannableInfo);

        TransitionWindowAnimation transitionWindowAnimation = null;

        for (int i = plannableInfo.getChanges().size() - 1; i >= 0; --i) {
            final TransitionInfo.Change change = plannableInfo.getChanges().get(i);
            if (!canPlanAnimationFor(change, plannableInfo)) {
                continue;
            }
            WindowAnimation winAnim = null;
            final boolean isAlreadyAnimating = plan.isDetached(change.getContainer());
            if (change.getMode() == TRANSIT_CHANGE || isAlreadyAnimating) {
                final WindowAnimationState startState =
                        TransitionUtil.getStartAnimState(change, SystemClock.uptimeMillis());

                final Rect endBounds = change.getEndAbsBounds();
                final boolean boundsChanged = !startState.bounds.equals(new RectF(endBounds));
                final boolean hasVelocity = startState.velocityPxPerMs.x != 0f
                        || startState.velocityPxPerMs.y != 0f;
                final boolean needsPropertyAnimation = startState.scale != 1f
                        || startState.alpha != 1f
                        || hasVelocity;

                if (boundsChanged || needsPropertyAnimation || isAlreadyAnimating) {
                    winAnim = buildSizeChangeAnimationFromChange(change, startState,
                            startTransaction, boundsChanged);
                } else {
                    plan.setAnimation(change.getContainer(), new NoAnimation());
                    continue;
                }
            } else {
                int originalIndex = plannableInfo.getChanges().indexOf(change);
                boolean isCovered =
                        topFullscreenOccluderIdx >= 0 && originalIndex > topFullscreenOccluderIdx;
                final int type = TransitionAnimationHelper.getTransitionTypeFromInfo(plannableInfo);
                Animation a = loadSimpleTaskAnimation(type, change, isCovered);

                ProtoLog.v(WM_SHELL_MIXPATCHER,
                        "TaskPlanner| Loaded animation %s for change=%s type=%d covered=%b",
                        a, change, type, isCovered);

                if (a == null) {
                    plan.setAnimation(change.getContainer(), new NoAnimation());
                    continue;
                }

                winAnim = PlannerAnimationHelper.setupWindowAnimation(
                        a, change, plannableInfo, mDisplayController, mRotator,
                        mTransactionPool, mMainExecutor, mRoundedContentBounds, startTransaction);
            }

            if (transitionWindowAnimation == null) {
                transitionWindowAnimation = new TransitionWindowAnimation(mMainExecutor,
                        mAnimExecutor, mTransactionPool);
            }
            transitionWindowAnimation.addWindowAnimation(winAnim);
            plan.setAnimation(change.getContainer(), transitionWindowAnimation);
        }
    }

    private WindowAnimation buildSizeChangeAnimationFromChange(TransitionInfo.Change change,
            WindowAnimationState startState, SurfaceControl.Transaction startTransaction,
            boolean boundsChanged) {
        final SizeChangeAnimation sca = new SizeChangeAnimation(startState,
                change.getEndAbsBounds());
        final SurfaceControl snapshot = boundsChanged ? change.getSnapshot() : null;
        sca.initialize(change.getLeash(), snapshot, startTransaction);
        final ValueAnimator va = sca.buildAnimator(change.getLeash(),
                snapshot,
                (animation) -> { /* cleanups handled in sca.buildAnimator internally
                 */
                });
        va.setDuration(SIZE_CHANGE_ANIMATION_DURATION);
        va.setInterpolator(Interpolators.EMPHASIZED);
        return WindowAnimation.Builder
                .withAnimation(change, va, sca.getAnimation())
                .build();
    }

    /**
     * Simplified version of loadAttributeAnimation from TransitionAnimationHelper for Tasks
     */
    @Nullable
    private Animation loadSimpleTaskAnimation(int type, TransitionInfo.Change change,
            boolean isCoveredByOpaqueFullscreenChange) {
        final int changeMode = change.getMode();
        final int changeFlags = change.getFlags();
        final boolean enter = TransitionUtil.isOpeningType(changeMode);
        final boolean isFreeform = change.getTaskInfo().isFreeform();
        int animAttr = 0;
        boolean translucent = false;

        if (!isCoveredByOpaqueFullscreenChange
                && isFreeform
                && TransitionUtil.isOpeningMode(type)
                && change.getMode() == TRANSIT_TO_BACK) {
            translucent = (changeFlags & FLAG_TRANSLUCENT) != 0;
            animAttr = R.styleable.WindowAnimation_activityCloseExitAnimation;
        } else if (!isCoveredByOpaqueFullscreenChange
                && isFreeform
                && type == TRANSIT_TO_FRONT
                && change.getMode() == TRANSIT_TO_FRONT) {
            translucent = (changeFlags & FLAG_TRANSLUCENT) != 0;
            animAttr = R.styleable.WindowAnimation_activityOpenEnterAnimation;
        } else if (type == TRANSIT_OPEN) {
            translucent = (changeFlags & FLAG_TRANSLUCENT) != 0;
            if (translucent && !enter) {
                animAttr = R.styleable.WindowAnimation_activityCloseExitAnimation;
            } else if (!translucent) {
                animAttr = enter
                        ? R.styleable.WindowAnimation_taskOpenEnterAnimation
                        : R.styleable.WindowAnimation_taskOpenExitAnimation;
            } else {
                animAttr = enter
                        ? R.styleable.WindowAnimation_activityOpenEnterAnimation
                        : R.styleable.WindowAnimation_activityOpenExitAnimation;
            }
        } else if (type == TRANSIT_TO_FRONT) {
            animAttr = enter
                    ? R.styleable.WindowAnimation_taskToFrontEnterAnimation
                    : R.styleable.WindowAnimation_taskToFrontExitAnimation;
        } else if (type == TRANSIT_CLOSE) {
            if ((changeFlags & FLAG_TRANSLUCENT) != 0 && !enter) {
                translucent = true;
            }
            if (!translucent) {
                animAttr = enter
                        ? R.styleable.WindowAnimation_taskCloseEnterAnimation
                        : R.styleable.WindowAnimation_taskCloseExitAnimation;
            } else {
                animAttr = enter
                        ? R.styleable.WindowAnimation_activityCloseEnterAnimation
                        : R.styleable.WindowAnimation_activityCloseExitAnimation;
            }
        } else if (type == TRANSIT_TO_BACK) {
            animAttr = enter
                    ? R.styleable.WindowAnimation_taskToBackEnterAnimation
                    : R.styleable.WindowAnimation_taskToBackExitAnimation;
        }

        if (animAttr != 0) {
            ProtoLog.v(WM_SHELL_MIXPATCHER,
                    "TaskPlanner| Selected attr animation=%d (translucent=%b)",
                    animAttr, translucent);
            return mTransitionAnimation.loadDefaultAnimationAttr(animAttr, translucent);
        }
        return null;
    }


    private boolean canPlanAnimationFor(TransitionInfo.Change change,
            TransitionInfo plannableInfo) {
        if (change.getTaskInfo() == null) return false;
        if (change.getAnimationOptions() != null) {
            return false; // Custom animations handled elsewhere
        }
        if (!TransitionInfo.isIndependent(change, plannableInfo)) return false;
        return true;
    }

    @NonNull
    @Override
    public String getDebugName() {
        return "TaskPlanner";
    }
}
