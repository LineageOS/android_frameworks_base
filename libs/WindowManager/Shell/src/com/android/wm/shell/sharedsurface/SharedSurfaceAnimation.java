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
import android.annotation.Nullable;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.WindowAnimationState;
import android.window.WindowContainerToken;
import android.window.sharedsurface.CommonAnimator;

import androidx.annotation.NonNull;

import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.protolog.ShellProtoLogGroup;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.transition.DetachResult;
import com.android.wm.shell.transition.ITransitionAnimation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public class SharedSurfaceAnimation implements ITransitionAnimation {
    private @Nullable IFinishedCallback mOnFinishedCallback;
    private final TransactionPool mTransactionPool;
    private final SharedAnimationState mState;
    private @Nullable SharedSurfaceTransitionUtil.FrameTransform mFrameTransform;
    private boolean mClientReady = false;
    private boolean mStartCalled = false;
    private @Nullable List<WindowAnimationState> mStartFrom;

    SharedSurfaceAnimation(SharedAnimationState state, TransactionPool transactionPool) {
        mState = state;
        mTransactionPool = transactionPool;
    }

    void onClientSurfaceReady() {
        mClientReady = true;
        if (mStartCalled) {
            playOrFinish();
        }
    }

    private void playOrFinish() {
        if (mState.mHandlerInfo == null) {
            notifyFinishAnimation(null);
            return;
        }
        buildWindowAnimation();
        mState.startAnimator();
    }

    // TODO synchronize finish transaction with client.
    private void notifyFinishAnimation(@Nullable SurfaceControl.Transaction finishT) {
        if (mOnFinishedCallback != null) {
            mOnFinishedCallback.onFinished(finishT);
        }
    }

    private void buildWindowAnimation() {
        final ValueAnimator vaAnimator = mState.mVaAnimator;
        mState.mFinishCallback = () -> {
            // Choose a standalone finish transaction because it will be sent to MixedDispatcher.
            final SurfaceControl.Transaction finishT = new SurfaceControl.Transaction();
            if (!mState.isOpening()) {
                final SurfaceControl taskLeash = mState.mChange.getLeash();
                finishT.hide(taskLeash);
                finishT.setCrop(taskLeash, null);
            }
            mState.mMainExecutor.execute(() -> notifyFinishAnimation(finishT));
        };

        final WindowAnimationState startState = mStartFrom != null && mStartFrom.size() == 1
                ? mStartFrom.getFirst() : null;
        mFrameTransform = mState.createAnimation(startState,
                mState.mProviderInfo.mSharedAnimationParams.createAnimators());

        final Rect startBounds = mState.getStartBounds();
        final float startWidth = startBounds.width();
        final float startHeight = startBounds.height();
        final boolean[] firstUpdate = {false};
        final Rect cropRect = new Rect();
        vaAnimator.addUpdateListener(listener -> {
            boolean isFirst = !firstUpdate[0];
            final SurfaceControl.Transaction transaction = mTransactionPool.acquire();
            SharedSurfaceTransitionUtil.updateAnimation(startWidth, startHeight,
                    mState.mChange.getLeash(), mState.mCanvas, transaction, cropRect,
                    Objects.requireNonNull(mFrameTransform), isFirst);
            transaction.apply();
            mTransactionPool.release(transaction);
            if (isFirst) {
                firstUpdate[0] = true;
            }
        });
        final CommonAnimator[] animatorsSnapshot = mState.mSharedAnimators.toArray(
                new CommonAnimator[0]);
        vaAnimator.addListener(new Animator.AnimatorListener() {
            @Override
            public void onAnimationStart(@android.annotation.NonNull Animator animation) {
                for (CommonAnimator commonAnimator : animatorsSnapshot) {
                    commonAnimator.start();
                }
            }

            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                // Unlike legacy animations, onAnimationEnd is left empty because transition
                // completion is managed externally. If interrupted, onAnimationCancel halts the
                // animators in place, freezing the surface at its current intermediate state so an
                // incoming transition can seamlessly resume playing from that exact momentum and
                // position.
            }

            @Override
            public void onAnimationCancel(@NonNull Animator animation) {
                for (CommonAnimator commonAnimator : animatorsSnapshot) {
                    commonAnimator.cancel();
                }
            }

            @Override
            public void onAnimationRepeat(@NonNull Animator animation) { }
        });
    }

    @NonNull
    @Override
    public DetachResult detach(@NonNull List<WindowContainerToken> containers,
            @NonNull SurfaceControl.Transaction startTransaction) {
        if (mState.mChange == null || containers.size() != 1
                || !containers.contains(mState.mChange.getContainer())) {
            ProtoLog.e(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                    "SharedSurfaceAnimation detach: Unexpected container list: %s",
                    containers.toString());
            return new DetachResult(Collections.nCopies(containers.size(), null));
        }
        if (mFrameTransform == null) {
            // Animation hasn't started.
            return new DetachResult(Collections.nCopies(containers.size(), null));
        }
        ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                "SharedSurfaceAnimation detach");

        final WindowAnimationState fillState = new WindowAnimationState();
        fillState.timestamp = System.currentTimeMillis();
        final RectF bounds = new RectF();
        final int startWidth = mState.mChange.getStartAbsBounds().width();
        final int startHeight = mState.mChange.getStartAbsBounds().height();
        final float uniformScale = Math.max(mFrameTransform.mScaleX, mFrameTransform.mScaleY);
        bounds.set(0, 0, startWidth, startHeight);
        bounds.offsetTo(mFrameTransform.mPositionX, mFrameTransform.mPositionY);
        fillState.bounds = bounds;
        fillState.scale = uniformScale;
        fillState.alpha = mFrameTransform.mAlpha;
        fillState.bottomLeftRadius = fillState.bottomRightRadius = fillState.topLeftRadius =
                fillState.topRightRadius = mFrameTransform.mCornerRadius;

        final float xVelocity = mFrameTransform.mAnimatorX != null
                ? mFrameTransform.mAnimatorX.getCurrentVelocity() : 0f;
        final float yVelocity = mFrameTransform.mAnimatorY != null
                ? mFrameTransform.mAnimatorY.getCurrentVelocity() : 0f;
        fillState.velocityPxPerMs = new PointF(xVelocity, yVelocity);

        // Set current animation state to startTransaction to avoid flicker.
        SharedSurfaceTransitionUtil.updateAnimation(startWidth, startHeight,
                mState.mChange.getLeash(), mState.mCanvas, startTransaction, new Rect(),
                mFrameTransform, false /* isFirstUpdate */);

        mState.cancelAnimatorIfAny();
        return new DetachResult(List.of(fillState));
    }

    @Override
    public void start(@NonNull TransitionInfo info, @NonNull List<WindowAnimationState> from,
            @NonNull IFinishedCallback onFinished) {
        ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS, "SharedSurfaceAnimation start");
        if (from.size() == 1 && from.getFirst().bounds != null) {
            mStartFrom = new ArrayList<>(from);
        }
        mOnFinishedCallback = onFinished;
        mStartCalled = true;
        if (mClientReady) {
            playOrFinish();
        }
    }

    @Override
    public void end() {
        ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS, "SharedSurfaceAnimation end");
        mState.forceFinish();
    }

    @NonNull
    @Override
    public String getDebugName() {
        return "SharedSurfaceAnimation";
    }
}
