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
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.graphics.Rect;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.ArraySet;
import android.util.MathUtils;
import android.util.SparseArray;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.sharedsurface.CommonAnimator;
import android.window.sharedsurface.ISharedAnimationProvider;
import android.window.sharedsurface.ISharedAnimationReady;
import android.window.sharedsurface.SharedAnimationFilter;
import android.window.sharedsurface.SharedAnimationParams;
import android.window.sharedsurface.SharedSurfaceHandlerInfo;
import android.window.sharedsurface.SharedSurfaceProviderInfo;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.protolog.ShellProtoLogGroup;
import com.android.wm.shell.shared.TransitionUtil;
import com.android.wm.shell.transition.Transitions;

import java.util.NoSuchElementException;

final class SharedAnimationState {

    /**
     * Max duration to wait for client to finish draw it's shared surface on canvas.
     * @hide
     */
    private static final long SHARING_CANVAS_MS_TIMEOUT = 500;

    private static final long DEFAULT_ANIMATION_DURATION_MS = 300;

    final IBinder mTransition;
    final TransitionInfo mInfo;
    final TransitionInfo.Change mChange;
    final SharedSurfaceProviderInfo mProviderInfo;
    final Transitions.TransitionFinishCallback mFinishCallback;
    boolean mProviderInfoHandled = false;
    final SurfaceControl mCanvas;
    @Nullable
    SharedSurfaceHandlerInfo mHandlerInfo;

    // Animation tracking members
    final ArraySet<CommonAnimator> mSharedAnimators = new ArraySet<>();
    boolean mAnimFinished = false;
    final ValueAnimator mVaAnimator = ValueAnimator.ofFloat(0.0f, 1.0f);
    final ShellExecutor mMainExecutor;
    final ShellExecutor mAnimExecutor;

    SharedAnimationState(IBinder transition, TransitionInfo info,
            TransitionInfo.Change change,
            Transitions.TransitionFinishCallback transitionFinishCallback,
            ShellExecutor mainExecutor,
            ShellExecutor animExecutor, long maxAnimationDurationMs) {
        mTransition = transition;
        mInfo = info;
        mChange = change;
        mFinishCallback = transitionFinishCallback;
        mProviderInfo = change.getAnimationOptions().getSharedSurfaceProviderInfo();
        mCanvas = buildCanvasSurface(change);
        mMainExecutor = mainExecutor;
        mAnimExecutor = animExecutor;
        mVaAnimator.setDuration(maxAnimationDurationMs);
    }

    @VisibleForTesting
    SharedAnimationState(IBinder transition, TransitionInfo info,
            TransitionInfo.Change change, SharedSurfaceProviderInfo providerInfo,
            Transitions.TransitionFinishCallback transitionFinishCallback,
            ShellExecutor mainExecutor,
            ShellExecutor animExecutor,
            SurfaceControl canvas,
            long maxAnimationDurationMs) {
        mTransition = transition;
        mInfo = info;
        mChange = change;
        mProviderInfo = providerInfo;
        mFinishCallback = transitionFinishCallback;
        mMainExecutor = mainExecutor;
        mAnimExecutor = animExecutor;
        mVaAnimator.setDuration(maxAnimationDurationMs);
        mCanvas = canvas;
    }

    boolean isOpening() {
        return TransitionUtil.isOpeningMode(mChange.getMode());
    }

    Rect getStartBounds() {
        return mChange.getStartAbsBounds();
    }

    Rect getEndBounds() {
        return mHandlerInfo != null ? mHandlerInfo.getSharedSurfaceBounds() : new Rect();
    }

    void onTransitionFinished() {
        mFinishCallback.onTransitionFinished(null /* wct */);
    }

    void performCleanupOnMain() {
        mSharedAnimators.clear();
        if (mHandlerInfo != null) {
            mHandlerInfo.onRemoveSharingSurface();
        }
        removeLeash(mCanvas);
        onTransitionFinished();
    }

    void forceFinish() {
        if (mAnimFinished) {
            return;
        }
        mAnimFinished = true;
        mAnimExecutor.execute(() -> {
            if (mVaAnimator.isStarted() || mVaAnimator.isRunning()) {
                mVaAnimator.cancel();
            }
            mMainExecutor.execute(this::performCleanupOnMain);
        });
    }

    void trackAnimator(CommonAnimator commonAnimator) {
        commonAnimator.addEndListener(() -> mMainExecutor.execute(() -> {
            final boolean remove = mSharedAnimators.remove(commonAnimator);
            if (remove && mSharedAnimators.isEmpty() && !mAnimFinished) {
                forceFinish();
            }
        }));
        mSharedAnimators.add(commonAnimator);
    }

    boolean requestSharedSurface(SurfaceControl.Transaction startTransaction,
            Runnable onReadyListener) {
        final ISharedAnimationProvider isp = mProviderInfo.mISharedAnimationProvider;
        final SharedAnimationFilter filter = mProviderInfo.mFilter;
        final Rect startBounds = mChange.getStartAbsBounds();

        final Runnable timeoutRunnable = () -> {
            if (mProviderInfoHandled) {
                return;
            }
            mProviderInfoHandled = true;
            ProtoLog.w(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                    "Timeout waiting for shared animation handler");
            removeLeash(mCanvas);
            onReadyListener.run();
        };

        final IBinder.DeathRecipient deathRecipient = () -> mMainExecutor.execute(() -> {
            if (mProviderInfoHandled) {
                return;
            }
            mProviderInfoHandled = true;
            ProtoLog.w(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                    "Shared animation provider died before handler ready");
            removeLeash(mCanvas);
            onReadyListener.run();
        });

        final ISharedAnimationReady ready = new SharedAnimationReadyCallback(
                timeoutRunnable, deathRecipient, startTransaction, onReadyListener);

        mMainExecutor.executeDelayed(timeoutRunnable, SHARING_CANVAS_MS_TIMEOUT);

        try {
            isp.asBinder().linkToDeath(deathRecipient, 0);
            isp.createSurfaceHandler(filter, mCanvas, startBounds.width(),
                    startBounds.height(), ready);
        } catch (RemoteException re) {
            mMainExecutor.removeCallbacks(timeoutRunnable);
            try {
                isp.asBinder().unlinkToDeath(deathRecipient, 0);
            } catch (NoSuchElementException e) {
                // ignore
            }
            removeLeash(mCanvas);
            return false;
        }
        return true;
    }

    SharedSurfaceTransitionUtil.FrameTransform createAnimation(
            SparseArray<CommonAnimator> commonAnimators) {
        int remainAnimationType = SharedAnimationParams.ANIMATION_GEOMETRIC;
        final SharedSurfaceTransitionUtil.FrameTransform
                frameTransform = new SharedSurfaceTransitionUtil.FrameTransform(isOpening());
        remainAnimationType = deployAnimators(commonAnimators, remainAnimationType,
                frameTransform);

        // Complement missed geometric animation.
        final int geometric = remainAnimationType & SharedAnimationParams.ANIMATION_GEOMETRIC;
        if (geometric != SharedAnimationParams.ANIMATION_UNDEFINED) {
            final SharedAnimationParams supplementParams = new SharedAnimationParams();
            supplementParams.addAnimationInterpolated(geometric, DEFAULT_ANIMATION_DURATION_MS,
                    SharedAnimationParams.INTERPOLATOR_LINEAR);
            final SparseArray<CommonAnimator> supplementParamsAnimators =
                    supplementParams.createAnimators();
            deployAnimators(supplementParamsAnimators, remainAnimationType, frameTransform);
        }
        return frameTransform;
    }

    private int deployAnimators(SparseArray<CommonAnimator> commonAnimators,
            int remainAnimationType, SharedSurfaceTransitionUtil.FrameTransform frameTransform) {
        final SharedSurfaceHandlerInfo handlerInfo = mHandlerInfo;
        for (int i = commonAnimators.size() - 1; i >= 0; --i) {
            final CommonAnimator commonAnimator = commonAnimators.valueAt(i);
            final int animationType = commonAnimators.keyAt(i);
            if (animationType == SharedAnimationParams.ANIMATION_CROSS_FADE) {
                trackAndDeployAnimator(animationType, commonAnimator, frameTransform,
                        handlerInfo != null ? handlerInfo.getInitialAlpha() : 0f,
                        handlerInfo != null ? handlerInfo.getFinalAlpha() : 1f);
            } else if (animationType == SharedAnimationParams.ANIMATION_CORNER_RADIUS) {
                trackAndDeployAnimator(animationType, commonAnimator, frameTransform,
                        handlerInfo != null ? handlerInfo.getInitialCornerRadius() : 0f,
                        handlerInfo != null ? handlerInfo.getFinalCornerRadius() : 0f);
            } else {
                trackAndDeployAnimator(animationType, commonAnimator, frameTransform,
                        0f, 1f);
            }
            remainAnimationType &= ~animationType;
        }
        return remainAnimationType;
    }

    private void trackAndDeployAnimator(int animationType, CommonAnimator commonAnimator,
            SharedSurfaceTransitionUtil.FrameTransform frameTransform,
            float fromValue, float toValue) {
        deployAnimator(animationType, commonAnimator, frameTransform, fromValue, toValue);
        trackAnimator(commonAnimator);
    }

    @VisibleForTesting
    void deployAnimator(int animationType, CommonAnimator sharedAnimator,
            SharedSurfaceTransitionUtil.FrameTransform frameTransform,
            float fromValue, float toValue) {
        // Check possible animations.
        final boolean isTranslateX = (animationType
                & SharedAnimationParams.ANIMATION_X_TRANSLATION) != 0;
        final boolean isTranslateY = (animationType
                & SharedAnimationParams.ANIMATION_Y_TRANSLATION) != 0;
        final boolean isScale = (animationType & SharedAnimationParams.ANIMATION_SCALE) != 0;
        final boolean isCrossFade =
                (animationType & SharedAnimationParams.ANIMATION_CROSS_FADE) != 0;
        final boolean isCornerRadius =
                (animationType & SharedAnimationParams.ANIMATION_CORNER_RADIUS) != 0;

        final Rect endBounds = getEndBounds();
        final Rect startBounds = getStartBounds();
        final boolean opening = isOpening();

        final float xScale = ((float) endBounds.width()) / ((float) startBounds.width());
        final float yScale = ((float) endBounds.height()) / ((float) startBounds.height());
        final CommonAnimator.OnUpdateListener updateListener =
                (value, velocity) -> {
                    if (isTranslateX) {
                        frameTransform.mPositionX = opening
                                ? MathUtils.lerp(endBounds.left, startBounds.left, value)
                                : MathUtils.lerp(startBounds.left, endBounds.left, value);
                    }
                    if (isTranslateY) {
                        frameTransform.mPositionY = opening
                                ? MathUtils.lerp(endBounds.top, startBounds.top, value)
                                : MathUtils.lerp(startBounds.top, endBounds.top, value);
                    }
                    if (isScale) {
                        frameTransform.setScaleX(opening
                                ? MathUtils.lerp(xScale, 1.0f, value)
                                : MathUtils.lerp(1.0f, xScale, value));
                        frameTransform.setScaleY(opening
                                ? MathUtils.lerp(yScale, 1.0f, value)
                                : MathUtils.lerp(1.0f, yScale, value));
                    }
                    if (isCrossFade) {
                        frameTransform.setAlpha(MathUtils.lerp(fromValue, toValue, value));
                    }
                    if (isCornerRadius) {
                        frameTransform.setCornerRadius(MathUtils.lerp(fromValue, toValue, value));
                    }
                };
        sharedAnimator.addUpdateListener(updateListener);
    }

    private final class SharedAnimationReadyCallback extends ISharedAnimationReady.Stub {
        private final Runnable mTimeoutRunnable;
        private final IBinder.DeathRecipient mDeathRecipient;
        private @Nullable final SurfaceControl.Transaction mStartTransaction;
        private final Runnable mOnReadyListener;

        SharedAnimationReadyCallback(Runnable timeoutRunnable,
                IBinder.DeathRecipient deathRecipient,
                @Nullable SurfaceControl.Transaction startTransaction,
                Runnable onReadyListener) {
            mTimeoutRunnable = timeoutRunnable;
            mDeathRecipient = deathRecipient;
            mStartTransaction = startTransaction;
            mOnReadyListener = onReadyListener;
        }

        @Override
        public void onHandlerReady(@Nullable SharedSurfaceHandlerInfo info) {
            mMainExecutor.execute(() -> {
                // If already handled (e.g., by timeout or a previous call), just return.
                if (mProviderInfoHandled) {
                    return;
                }
                mProviderInfoHandled = true;
                mMainExecutor.removeCallbacks(mTimeoutRunnable);
                try {
                    mProviderInfo.mISharedAnimationProvider.asBinder()
                            .unlinkToDeath(mDeathRecipient, 0);
                } catch (NoSuchElementException e) {
                    // ignore
                }

                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                        "Receive wait shared animation, info = %s", info);
                if (info == null) {
                    removeLeash(mCanvas);
                    mOnReadyListener.run();
                    return;
                }
                final Rect bounds = info.getSharedSurfaceBounds();
                if (bounds == null || bounds.isEmpty() || !bounds.isValid()) {
                    info.onRemoveSharingSurface();
                    removeLeash(mCanvas);
                    mOnReadyListener.run();
                    return;
                }
                mHandlerInfo = info;
                if (mStartTransaction != null) {
                    final SurfaceControl taskLeash = mChange.getLeash();
                    final Rect startBounds = getStartBounds();
                    mStartTransaction.setAlpha(taskLeash, isOpening() ? 0 : 1);
                    mStartTransaction.setCrop(taskLeash,
                            new Rect(0, 0, startBounds.width(), startBounds.height()));
                    mStartTransaction.apply();
                }
                mOnReadyListener.run();
            });
        }
    }

    static void removeLeash(SurfaceControl canvas) {
        if (canvas == null || !canvas.isValid()) {
            return;
        }
        try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
            t.remove(canvas);
            t.apply();
        }
    }

    private static SurfaceControl buildCanvasSurface(@NonNull TransitionInfo.Change change) {
        final SurfaceControl taskLeash = change.getLeash();
        final SurfaceControl.Builder builder = new SurfaceControl.Builder()
                .setContainerLayer()
                .setName("SharedSurface")
                .setHidden(true)
                .setParent(taskLeash)
                .setCallsite("buildCanvasSurface");
        return builder.build();
    }
}
