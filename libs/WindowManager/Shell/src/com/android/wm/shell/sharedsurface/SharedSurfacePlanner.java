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

import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.os.IBinder;
import android.util.Pair;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.sharedsurface.SharedAnimationParams;

import androidx.annotation.NonNull;

import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.transition.AnimationPlan;
import com.android.wm.shell.transition.ITransitionPlanner;
import com.android.wm.shell.transition.NoAnimation;


/**
 * Distributes shared surface-related animations.
 */
public class SharedSurfacePlanner implements ITransitionPlanner {

    private final ShellExecutor mMainExecutor;
    private final ShellExecutor mAnimExecutor;
    private final TransactionPool mTransactionPool;
    private long mMaxAnimationDurationMs = SharedAnimationParams.MAXIMUM_ANIMATION_DURATION_MS;

    public SharedSurfacePlanner(@NonNull ShellExecutor mainExecutor,
            @NonNull ShellExecutor animExecutor,
            @NonNull TransactionPool transactionPool) {
        mMainExecutor = mainExecutor;
        mAnimExecutor = animExecutor;
        mTransactionPool = transactionPool;
        // Note: Must keep a reference when register to ValueAnimator.
        ValueAnimator.DurationScaleChangeListener animationScaleChangeListener =
                scale -> mMainExecutor.execute(this::updateAnimationScale);
        ValueAnimator.registerDurationScaleChangeListener(animationScaleChangeListener);
    }

    private void updateAnimationScale() {
        final float scale = Math.clamp(ValueAnimator.getDurationScale(), 1, 20);
        final double result = scale * SharedAnimationParams.MAXIMUM_ANIMATION_DURATION_MS;
        mMaxAnimationDurationMs = Math.round(result);
    }

    @Override
    public void plan(@NonNull AnimationPlan plan, @NonNull TransitionInfo info,
            @NonNull IBinder transition, @NonNull TransitionInfo plannableInfo,
            @NonNull SurfaceControl.Transaction startTransaction) {
        final Pair<TransitionInfo.Change, TransitionInfo.Change> sharedPair =
                SharedSurfaceTransitionUtil.findSharedChange(info);
        if (sharedPair == null) {
            return;
        }

        final TransitionInfo.Change providerChange = sharedPair.first;
        if (plannableInfo.getChange(providerChange.getContainer()) == null) {
            return;
        }
        final SharedAnimationState state = new SharedAnimationState(transition, plannableInfo,
                providerChange, null /* transitionFinishCallback */,
                mMainExecutor, mAnimExecutor, mMaxAnimationDurationMs);
        final SharedSurfaceAnimation animation =
                new SharedSurfaceAnimation(state, mTransactionPool);
        // The startTransaction isn't apply by Planner nor SharedSurfaceAnimation
        if (!state.requestSharedSurface(null /* startTransaction */,
                animation::onClientSurfaceReady)) {
            return;
        }
        prepareSharedAnimation(plan, state, animation, startTransaction);
        final TransitionInfo.Change pivotChange = sharedPair.second;
        if (plannableInfo.getChange(pivotChange.getContainer()) != null) {
            plan.setAnimation(pivotChange.getContainer(), new NoAnimation());
            startTransaction.show(pivotChange.getLeash());
        }
    }

    private void prepareSharedAnimation(@NonNull AnimationPlan plan,
            @NonNull SharedAnimationState state,
            @NonNull SharedSurfaceAnimation animation,
            @NonNull SurfaceControl.Transaction startTransaction) {
        final SurfaceControl taskLeash = state.mChange.getLeash();
        final Rect startBounds = state.getStartBounds();
        startTransaction.show(taskLeash);
        startTransaction.setAlpha(taskLeash, state.isOpening() ? 0 : 1);
        startTransaction.setCrop(taskLeash,
                new Rect(0, 0, startBounds.width(), startBounds.height()));
        plan.setAnimation(state.mChange.getContainer(), animation);
    }

    @NonNull
    @Override
    public String getDebugName() {
        return "SharedSurfacePlanner";
    }
}
