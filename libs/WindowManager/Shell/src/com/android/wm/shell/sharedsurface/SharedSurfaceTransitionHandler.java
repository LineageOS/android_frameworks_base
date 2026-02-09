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

import android.animation.Animator;
import android.animation.ValueAnimator;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.graphics.Rect;
import android.os.IBinder;
import android.util.SparseArray;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.TransitionRequestInfo;
import android.window.WindowContainerTransaction;
import android.window.sharedsurface.CommonAnimator;
import android.window.sharedsurface.SharedAnimationParams;
import android.window.sharedsurface.SharedSurfaceProviderInfo;

import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.protolog.ShellProtoLogGroup;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.transition.Transitions;

import java.util.List;

/**
 * Transition handler that handles shared surface animations.
 */
public class SharedSurfaceTransitionHandler implements Transitions.TransitionHandler {
    private final ShellExecutor mMainExecutor;
    private final ShellExecutor mAnimExecutor;
    private final TransactionPool mTransactionPool;
    private final Transitions.TransitionHandler mFallbackHandler;

    private long mMaxAnimationDurationMs = SharedAnimationParams.MAXIMUM_ANIMATION_DURATION_MS;

    public SharedSurfaceTransitionHandler(
            ShellExecutor mainExecutor,
            ShellExecutor animExecutor,
            TransactionPool transactionPool,
            Transitions.TransitionHandler fallbackTransitionHandler) {
        mMainExecutor = mainExecutor;
        mAnimExecutor = animExecutor;
        mTransactionPool = transactionPool;
        mFallbackHandler = fallbackTransitionHandler;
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
    public boolean startAnimation(@NonNull IBinder transition, @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startTransaction,
            @NonNull SurfaceControl.Transaction finishTransaction,
            @NonNull Transitions.TransitionFinishCallback transitionFinishCallback) {
        TransitionInfo.Change providerChange = null;
        SharedSurfaceProviderInfo sharedSurfaceProviderInfo = null;
        final List<TransitionInfo.Change> changes = info.getChanges();
        for (int i = changes.size() - 1; i >= 0; --i) {
            final TransitionInfo.Change change = changes.get(i);
            final TransitionInfo.AnimationOptions options = change.getAnimationOptions();
            if (options == null) {
                continue;
            }
            final SharedSurfaceProviderInfo tmpInfo = options.getSharedSurfaceProviderInfo();
            if (tmpInfo == null) {
                continue;
            } else if (tmpInfo.mPivotToken == null || tmpInfo.mISharedAnimationProvider == null) {
                break;
            }
            sharedSurfaceProviderInfo = tmpInfo;
            providerChange = change;
            break;
        }
        if (providerChange == null || sharedSurfaceProviderInfo == null) {
            return false;
        }
        final TransitionInfo.Change pivotChange =
                info.getChange(sharedSurfaceProviderInfo.mPivotToken);
        if (pivotChange == null) {
            return false;
        }
        final SharedAnimationState state = new SharedAnimationState(transition, info,
                providerChange, transitionFinishCallback,
                mMainExecutor, mAnimExecutor, mMaxAnimationDurationMs);
        if (!prepareSharedAnimation(state, startTransaction, finishTransaction)) {
            return false;
        }
        startTransaction.show(pivotChange.getLeash());
        return true;
    }

    @Nullable
    @Override
    public WindowContainerTransaction handleRequest(@NonNull IBinder transition,
            @NonNull TransitionRequestInfo request) {
        return null;
    }

    private boolean prepareSharedAnimation(@NonNull SharedAnimationState state,
            SurfaceControl.Transaction startTransaction,
            SurfaceControl.Transaction finishTransaction) {
        return state.requestSharedSurface(startTransaction,
                () -> onClientReady(state, startTransaction, finishTransaction));
    }

    private void onClientReady(SharedAnimationState state,
            SurfaceControl.Transaction startTransaction,
            SurfaceControl.Transaction finishTransaction) {
        if (state.mHandlerInfo == null) {
            startInternalFallbackAnimation(state.mTransition, state.mInfo,
                    startTransaction, finishTransaction,
                    state.mFinishCallback);
            return;
        }

        final SharedAnimationParams params = state.mProviderInfo.mSharedAnimationParams;
        final Rect startBounds = state.getStartBounds();
        final SurfaceControl taskLeash = state.mChange.getLeash();

        mMainExecutor.executeDelayed(state::forceFinish, mMaxAnimationDurationMs);

        final SparseArray<CommonAnimator> commonAnimators = params.createAnimators();
        final SharedSurfaceTransitionUtil.FrameTransform frameTransform =
                state.createAnimation(commonAnimators);

        final Rect cropRect = new Rect();
        final float startWidth = startBounds.width();
        final float startHeight = startBounds.height();
        final boolean[] firstUpdate = {false};
        state.mVaAnimator.addUpdateListener(listener -> {
            boolean isFirst = !firstUpdate[0];
            final SurfaceControl.Transaction transaction = mTransactionPool.acquire();
            SharedSurfaceTransitionUtil.updateAnimation(startWidth, startHeight,
                    taskLeash, state.mCanvas, transaction, cropRect, frameTransform, isFirst);
            mTransactionPool.release(transaction);
            if (isFirst) {
                firstUpdate[0] = true;
            }
        });
        final CommonAnimator[] animatorsSnapshot = state.mSharedAnimators
                .toArray(new CommonAnimator[0]);
        state.mVaAnimator.addListener(new Animator.AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                state.mMainExecutor.execute(() -> {
                    if (state.mAnimFinished) {
                        return;
                    }
                    state.mAnimFinished = true;
                    state.performCleanupOnMain();
                });
            }

            @Override
            public void onAnimationStart(@NonNull Animator animation) {
                for (CommonAnimator commonAnimator : animatorsSnapshot) {
                    commonAnimator.start();
                }
            }

            @Override
            public void onAnimationCancel(@NonNull Animator animation) {}

            @Override
            public void onAnimationRepeat(@NonNull Animator animation) {}
        });
        state.mAnimExecutor.execute(state.mVaAnimator::start);
    }

    private void startInternalFallbackAnimation(
            @NonNull IBinder transition,
            @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startTransaction,
            @NonNull SurfaceControl.Transaction finishTransaction,
            @NonNull Transitions.TransitionFinishCallback finishCallback) {
        ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                "Falling back to fallback transition handler");

        boolean handled = mFallbackHandler.startAnimation(
                transition, info, startTransaction, finishTransaction, finishCallback);

        if (!handled) {
            ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                    "Fallback transition handler also failed to handle transition!");
            finishCallback.onTransitionFinished(null /* wct */);
        }
    }
}
