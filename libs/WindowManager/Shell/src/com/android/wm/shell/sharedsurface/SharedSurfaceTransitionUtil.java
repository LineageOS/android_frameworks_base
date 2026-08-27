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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.graphics.Rect;
import android.util.Pair;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.sharedsurface.CommonAnimator;
import android.window.sharedsurface.SharedSurfaceProviderInfo;

import java.util.List;

public class SharedSurfaceTransitionUtil {

    private static final float MAXIMUM_CORNER_RADIUS = 1000f;
    private static final float MINIMUM_SCALE = 0.001f;
    private static float sanitizeAlpha(float alpha) {
        if (Float.isNaN(alpha) || alpha < 0.0f) {
            return 0.0f;
        } else if (alpha > 1.0f || Float.isInfinite(alpha)) {
            return 1.0f;
        }
        return alpha;
    }

    private static float sanitizeCornerRadius(float radius) {
        if (Float.isNaN(radius) || radius < 0.0f) {
            return 0.0f;
        } else if (Float.isInfinite(radius) || radius > MAXIMUM_CORNER_RADIUS) {
            return MAXIMUM_CORNER_RADIUS;
        }
        return radius;
    }

    private static float sanitizeScale(float scale) {
        if (Float.isNaN(scale) || Float.isInfinite(scale)) {
            return 1.0f;
        }
        return Math.max(MINIMUM_SCALE, scale);
    }

    static class FrameTransform {
        volatile float mPositionX;
        volatile float mPositionY;
        volatile float mScaleX = 1.0f;
        volatile float mScaleY = 1.0f;
        volatile float mAlpha;
        volatile float mCornerRadius = -1.0f;
        @Nullable CommonAnimator mAnimatorX;
        @Nullable CommonAnimator mAnimatorY;

        FrameTransform(boolean isOpening) {
            mAlpha = isOpening ? 1.0f : 0.0f;
        }

        void setAlpha(float alpha) {
            mAlpha = sanitizeAlpha(alpha);
        }

        void setCornerRadius(float cornerRadius) {
            mCornerRadius = sanitizeCornerRadius(cornerRadius);
        }

        void setScaleX(float scale) {
            mScaleX = sanitizeScale(scale);
        }

        void setScaleY(float scale) {
            mScaleY = sanitizeScale(scale);
        }

        @Override
        public String toString() {
            return "FrameTransform posX= " + mPositionX + " posY= " + mPositionY
                    + " scaleX= " + mScaleX + " scaleY= " + mScaleY + " alpha= " + mAlpha
                    + " cornerRadius= " + mCornerRadius;
        }
    }

    static @Nullable Pair<TransitionInfo.Change, TransitionInfo.Change> findSharedChange(
            @NonNull TransitionInfo info) {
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
            } else if (tmpInfo.mPivotToken == null
                    || tmpInfo.mISharedAnimationProvider == null) {
                break;
            }
            sharedSurfaceProviderInfo = tmpInfo;
            providerChange = change;
            break;
        }
        if (providerChange == null || sharedSurfaceProviderInfo == null) {
            return null;
        }
        final TransitionInfo.Change pivotChange =
                info.getChange(sharedSurfaceProviderInfo.mPivotToken);
        if (pivotChange == null) {
            return null;
        }
        return new Pair<>(providerChange, pivotChange);
    }

    static void updateAnimation(float startWidth, float startHeight,
            SurfaceControl taskLeash, SurfaceControl canvas, SurfaceControl.Transaction transaction,
            Rect cropRect, FrameTransform frameTransform, boolean isFirstUpdate) {
        if (transaction == null) {
            return;
        }
        final float uniformScale = Math.max(frameTransform.mScaleX, frameTransform.mScaleY);
        if (taskLeash.isValid()) {
            if (isFirstUpdate) {
                transaction.setAlpha(taskLeash, 1);
            }
            transaction.setScale(taskLeash, uniformScale, uniformScale);

            // Calculate a symmetric crop rectangle centered within the unscaled surface bounds so
            // that the inside activity remains centered as the aspect ratio changes during
            // scaling.
            int croppedWidth = (int) (startWidth * (frameTransform.mScaleX / uniformScale));
            int croppedHeight = (int) (startHeight * (frameTransform.mScaleY / uniformScale));
            int left = (int) ((startWidth - croppedWidth) / 2f);
            int top = (int) ((startHeight - croppedHeight) / 2f);
            cropRect.set(left, top, left + croppedWidth, top + croppedHeight);

            // Because the visible crop starts at (left, top), the top-left visible corner of the
            // leash is offset by (left * uniformScale, top * uniformScale) relative to the surface
            // origin. Subtract this offset so the visible corner lands at (mPositionX, mPositionY).
            float offsetX = left * uniformScale;
            float offsetY = top * uniformScale;
            transaction.setPosition(taskLeash,
                    frameTransform.mPositionX - offsetX, frameTransform.mPositionY - offsetY);

            transaction.setCrop(taskLeash, cropRect);
            if (frameTransform.mCornerRadius >= 0) {
                transaction.setCornerRadius(taskLeash,
                        frameTransform.mCornerRadius / uniformScale);
            }
        }
        if (canvas.isValid()) {
            if (isFirstUpdate) {
                transaction.setVisibility(canvas, true);
            }
            transaction.setAlpha(canvas, frameTransform.mAlpha);
            // Position the canvas at (0, 0) since the Task leash is cropped symmetrically and
            // its origin offset already compensates for the centering.
            transaction.setPosition(canvas, 0, 0);
        }
    }
}
