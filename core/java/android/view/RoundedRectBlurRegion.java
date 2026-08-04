/*
 * Copyright (C) 2025 The Android Open Source Project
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

import android.annotation.FloatRange;
import android.annotation.NonNull;
import android.graphics.RectF;

import dalvik.annotation.optimization.CriticalNative;
import dalvik.annotation.optimization.FastNative;

/**
 * Defines a rounded rectangular blur region on the SurfaceView.
 */
public final class RoundedRectBlurRegion extends BlurRegion {

    @NonNull
    private final RectF mRect = new RectF();
    @NonNull
    private final float[] mCornerRadii = new float[8];

    /**
     * Constructs a new {@code RoundedRectBlurRegion} with the default parameters.
     *
     * <p>The default bounds and all corner radii are 0.0f.
     *
     * <p>The default alpha is 1.0f and the default blur radius is 0.0f.
     */
    public RoundedRectBlurRegion() {
        super();
    }

    /**
     * Constructs a new {@code RoundedRectBlurRegion} with the specified rounded rectangle
     * coordinates and corner radii.
     *
     * <p>The {@code cornerRadii} values are ordered [topLeftX, topLeftY, topRightX, topRightY,
     * bottomLeftX, bottomLeftY, bottomRightX, bottomRightY].
     *
     * @param rect bounds of the blur region
     * @param cornerRadii array of 8 floats representing the corner radii
     * @param alpha alpha value of the region [0.0 - 1.0]
     * @param blurRadius the blur radius in pixels
     * @throws IllegalArgumentException if {@code cornerRadii} is {@code null} or
     * its length is not 8 or {@code rect} is {@code null}
     */
    public RoundedRectBlurRegion(@NonNull RectF rect, @NonNull float[] cornerRadii,
            @FloatRange(from = 0.0, to = 1.0) float alpha, float blurRadius) {
        super(alpha, blurRadius);
        if (cornerRadii == null || cornerRadii.length != 8 || rect == null) {
            throw new IllegalArgumentException("cornerRadii must contain exactly 8 values "
                    + " and rect must not be null");
        }
        nSetBounds(mNativePtr, rect.left, rect.top, rect.right, rect.bottom);
        nSetCornerRadii(mNativePtr, cornerRadii);
    }

    /**
     * Copy constructor.
     *
     * @param other region to copy, must not be {@code null}
     * @throws IllegalArgumentException if {@code other} is {@code null}
     */
    private RoundedRectBlurRegion(@NonNull RoundedRectBlurRegion other) {
        super(other);
    }

    @Override
    @NonNull
    public RoundedRectBlurRegion copy() {
        return new RoundedRectBlurRegion(this);
    }

    /**
     * Returns the bounds of the blur region.
     *
     * @return {@link RectF} containing the bounds.
     */
    @NonNull
    public RectF getBounds() {
        nGetBounds(mNativePtr, mRect);
        return mRect;
    }

    /**
     * Sets the bounds of the blur region.
     *
     * <p>The default value is an empty rectangle.
     *
     * @param rect the bounds of the blur region
     * @throws IllegalArgumentException if {@code rect} is {@code null}
     */
    public void setBounds(@NonNull RectF rect) {
        if (rect == null) {
            throw new IllegalArgumentException("rect must not be null");
        }
        nSetBounds(mNativePtr, rect.left, rect.top, rect.right, rect.bottom);
    }

    /**
     * Returns the corner radii for the blur region.
     *
     * @return array of 8 floats representing the corner radii
     */
    @NonNull
    public float[] getCornerRadii() {
        nGetCornerRadii(mNativePtr, mCornerRadii);
        return mCornerRadii;
    }

    /**
     * Sets the corner radii for the blur region.
     *
     * <p>The {@code cornerRadii} values are ordered [topLeftX, topLeftY, topRightX, topRightY,
     * bottomLeftX, bottomLeftY, bottomRightX, bottomRightY].
     *
     * <p>The default value is all zeros.
     *
     * @param cornerRadii array of 8 floats representing the corner radii
     * @throws IllegalArgumentException if {@code cornerRadii} is {@code null} or its length
     * is not 8
     */
    public void setCornerRadii(@NonNull float[] cornerRadii) {
        if (cornerRadii == null || cornerRadii.length != 8) {
            throw new IllegalArgumentException("cornerRadii must contain exactly 8 values");
        }
        nSetCornerRadii(mNativePtr, cornerRadii);
    }

    /**
     * Sets the corner radius for all corners of the blur region.
     *
     * @param cornerRadius radius in pixels.
     */
    public void setCornerRadii(float cornerRadius) {
        nSetUniformCornerRadius(mNativePtr, cornerRadius);
    }

    // ------------------ Fast JNI ------------------------
    @FastNative
    private static native void nGetBounds(long nativePtr, RectF outRect);
    @FastNative
    private static native void nSetCornerRadii(long nativePtr, float[] cornerRadii);
    @FastNative
    private static native void nGetCornerRadii(long nativePtr, float[] outRadii);

    // ------------------ Critical JNI ------------------------
    @CriticalNative
    private static native void nSetBounds(long nativePtr, float left, float top,
            float right, float bottom);
    @CriticalNative
    private static native void nSetUniformCornerRadius(long nativePtr, float cornerRadius);
}
