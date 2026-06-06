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

import android.annotation.NonNull;
import android.graphics.PointF;
import android.graphics.RectF;
import android.view.SurfaceControl;
import android.window.WindowAnimationState;

/**
 * Holds the visual state for a specific window during animation and applies updates to it.
 * Tied to individual animation instances.
 */
public class AnimatingSurfaceControl {
    private final SurfaceControl mLeash;

    private final WindowAnimationState mCurrentState = new WindowAnimationState();
    private final WindowAnimationState mPrevState = new WindowAnimationState();

    private boolean mIgnoreVelocityEstimation = false;

    public AnimatingSurfaceControl(@NonNull SurfaceControl leash) {
        mLeash = leash;
        long now = System.nanoTime();

        mCurrentState.timestamp = now;
        mCurrentState.scale = 1.0f;
        mCurrentState.alpha = 1.0f;
        mCurrentState.bounds = new RectF();
        mCurrentState.velocityPxPerMs = new PointF();

        mPrevState.timestamp = 0;
        mPrevState.bounds = new RectF();
        mPrevState.velocityPxPerMs = new PointF();
    }

    /**
     * Get the instant state of the animating surface
     *
     * @return {@link WindowAnimationState}
     */
    @NonNull
    public WindowAnimationState getState() {
        return mCurrentState;
    }

    /**
     * Updates the animation state with the current timestamp.
     */
    public void updateAnimationState(long timestampNanos) {
        if (timestampNanos == mCurrentState.timestamp) {
            return;
        }
        if (!mIgnoreVelocityEstimation && mCurrentState.timestamp != 0) {
            long timeDelta = timestampNanos - mCurrentState.timestamp;
            if (timeDelta > 0) {
                float dx = mCurrentState.bounds.left - mPrevState.bounds.left;
                float dy = mCurrentState.bounds.top - mPrevState.bounds.top;
                float vx = dx * 1000000.0f / timeDelta;
                float vy = dy * 1000000.0f / timeDelta;
                mCurrentState.velocityPxPerMs.set(vx, vy);
            }
        }

        copyState(mCurrentState, mPrevState);
        mCurrentState.timestamp = timestampNanos;
    }

    /**
     * Updates the position of the window.
     */
    public void setPosition(float x, float y, @NonNull SurfaceControl.Transaction t) {
        t.setPosition(mLeash, x, y);
        mCurrentState.bounds.offsetTo(x, y);
    }

    /**
     * Sets the velocity manually and ignores future estimation.
     */
    public void setVelocity(float vx, float vy) {
        mCurrentState.velocityPxPerMs.set(vx, vy);
        mIgnoreVelocityEstimation = true;
    }

    /**
     * Updates the corner radius.
     */
    public void setCornerRadius(float radius, @NonNull SurfaceControl.Transaction t) {
        t.setCornerRadius(mLeash, radius);

        mCurrentState.topLeftRadius = radius;
        mCurrentState.topRightRadius = radius;
        mCurrentState.bottomLeftRadius = radius;
        mCurrentState.bottomRightRadius = radius;
    }

    /**
     * Updates the alpha.
     */
    public void setAlpha(float alpha, @NonNull SurfaceControl.Transaction t) {
        t.setAlpha(mLeash, alpha);
        mCurrentState.alpha = alpha;
    }

    private void copyState(WindowAnimationState src, WindowAnimationState dst) {
        dst.timestamp = src.timestamp;
        dst.bounds.set(src.bounds);
        dst.scale = src.scale;
        dst.velocityPxPerMs.set(src.velocityPxPerMs);
        dst.topLeftRadius = src.topLeftRadius;
        dst.topRightRadius = src.topRightRadius;
        dst.bottomLeftRadius = src.bottomLeftRadius;
        dst.bottomRightRadius = src.bottomRightRadius;
        dst.alpha = src.alpha;
    }
}
