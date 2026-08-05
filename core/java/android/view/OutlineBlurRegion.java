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

package android.view;

import static com.android.graphics.surfaceflinger.flags.Flags.FLAG_BLUR_OUTLINE_REGIONS;

import android.annotation.FlaggedApi;
import android.annotation.FloatRange;
import android.annotation.NonNull;
import android.graphics.Outline;
import android.graphics.Rect;

/**
 * Defines a blur region using an {@link Outline}.
 */
@FlaggedApi(FLAG_BLUR_OUTLINE_REGIONS)
public final class OutlineBlurRegion extends BlurRegion {
    @NonNull
    private final Outline mOutline = new Outline();

    /**
     * Constructs a new {@code OutlineBlurRegion} with default parameters.
     *
     * <p>The default outline is empty.
     * <p>The default alpha is 1.0f and the default blur radius is 0.0f.
     */
    public OutlineBlurRegion() {
        super();
    }

    /**
     * Constructs a new {@code OutlineBlurRegion} with the specified outline, alpha, and
     * blur radius.
     *
     * @param outline the outline defining the shape of the region
     * @param alpha alpha value of the region [0.0 - 1.0]
     * @param blurRadius the blur radius in pixels
     * @throws IllegalArgumentException if {@code outline} is {@code null}
     */
    public OutlineBlurRegion(@NonNull Outline outline,
            @FloatRange(from = 0.0, to = 1.0) float alpha,
            @FloatRange(from = 0.0) float blurRadius) {
        super(alpha, blurRadius);
        if (outline == null) {
            throw new IllegalArgumentException("outline must not be null");
        }
        mOutline.set(outline);
        updateOutline();
    }

    /**
     * Copy constructor.
     *
     * @param other region to copy, must not be {@code null}
     * @throws IllegalArgumentException if {@code other} is {@code null}
     */
    private OutlineBlurRegion(@NonNull OutlineBlurRegion other) {
        super(other);
        if (other == null) {
            throw new IllegalArgumentException("OutlineBlurRegion is null");
        }
        mOutline.set(other.mOutline);
        updateOutline();
    }

    @Override
    @NonNull
    public OutlineBlurRegion copy() {
        return new OutlineBlurRegion(this);
    }

    /**
     * Returns the outline defining this blur region.
     *
     * @return {@link Outline} defining the shape
     */
    @NonNull
    public Outline getOutline() {
        return mOutline;
    }

    /**
     * Sets the outline defining this blur region.
     *
     * @param outline the outline defining the shape
     * @throws IllegalArgumentException if {@code outline} is {@code null}
     */
    public void setOutline(@NonNull Outline outline) {
        if (outline == null) {
            throw new IllegalArgumentException("outline must not be null");
        }
        mOutline.set(outline);
        updateOutline();
    }

    private void updateOutline() {
        if (mOutline.mMode == Outline.MODE_ROUND_RECT) {
            Rect r = mOutline.mRect;
            nUpdateOutline(mNativePtr, r.left, r.top, r.right, r.bottom,
                    mOutline.getRadius(), 0);
        } else if (mOutline.mMode == Outline.MODE_PATH && mOutline.mPath != null) {
            nUpdateOutline(mNativePtr, 0, 0, 0, 0, 0, mOutline.mPath.mNativePath);
        } else {
            nUpdateOutline(mNativePtr, 0, 0, 0, 0, 0, 0);
        }
    }

    private static native void nUpdateOutline(long nativePtr,
            float left, float top, float right, float bottom, float radius, long nativePathPtr);
}
