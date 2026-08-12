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
import android.annotation.Hide;
import android.annotation.NonNull;

import dalvik.annotation.optimization.CriticalNative;

import libcore.util.NativeAllocationRegistry;

/**
 * The abstract base class defining a region on the SurfaceView that should have a blur applied.
 */
public abstract class BlurRegion {

    private static class NoImagePreloadHolder {
        static final NativeAllocationRegistry sRegistry =
                NativeAllocationRegistry.createMalloced(
                        BlurRegion.class.getClassLoader(), nGetFinalizer());
    }

    @Hide
    public final long mNativePtr;

    /**
     * Default constructor.
     */
    @Hide
    protected BlurRegion() {
        mNativePtr = nCreate(1.0f, 0.0f);
        NoImagePreloadHolder.sRegistry.registerNativeAllocation(this, mNativePtr);
    }

    /**
     * Constructs a new {@code BlurRegion} with the specified alpha and blur radius.
     *
     * @param alpha alpha value of the region [0.0 - 1.0]
     * @param blurRadius the blur radius in pixels
     */
    @Hide
    protected BlurRegion(@FloatRange(from = 0.0, to = 1.0) float alpha, float blurRadius) {
        mNativePtr = nCreate(alpha, blurRadius);
        NoImagePreloadHolder.sRegistry.registerNativeAllocation(this, mNativePtr);
    }

    /**
     * Copy constructor.
     *
     * @param other blur region to copy, must not be {@code null}
     * @throws IllegalArgumentException if {@code other} is {@code null}
     */
    @Hide
    protected BlurRegion(@NonNull BlurRegion other) {
        if (other == null) {
            throw new IllegalArgumentException("BlurRegion is null");
        }
        mNativePtr = nCopy(other.mNativePtr);
        NoImagePreloadHolder.sRegistry.registerNativeAllocation(this, mNativePtr);
    }

    /**
     * Returns a deep copy of this blur region.
     *
     * @return deep copy of this blur region
     */
    @NonNull
    public abstract BlurRegion copy();

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        BlurRegion that = (BlurRegion) o;
        return nEquals(mNativePtr, that.mNativePtr);
    }

    @Override
    public int hashCode() {
        return nHashCode(mNativePtr);
    }

    /**
     * Returns the blur radius for this region.
     *
     * @return blur radius in pixels
     */
    public float getBlurRadius() {
        return nGetBlurRadius(mNativePtr);
    }

    /**
     * Sets the blur radius for this region.
     *
     * <p>The default value for blur radius is 0.0f.
     *
     * @param blurRadius blur radius in pixels
     */
    public void setBlurRadius(float blurRadius) {
        nSetBlurRadius(mNativePtr, blurRadius);
    }

    /**
     * Returns the alpha for this region.
     *
     * @return alpha value of the region
     */
    public float getAlpha() {
        return nGetAlpha(mNativePtr);
    }

    /**
     * Sets the alpha for this region.
     *
     * <p>The default value for alpha is 1.0f.
     *
     * @param alpha alpha value of the region [0.0 - 1.0]
     */
    public void setAlpha(@FloatRange(from = 0.0, to = 1.0) float alpha) {
        nSetAlpha(mNativePtr, alpha);
    }

    // ------------------ Regular JNI ------------------------
    private static native long nCreate(float alpha, float blurRadius);
    private static native long nCopy(long nativePtr);
    private static native long nGetFinalizer();

    // ------------------ Critical JNI ------------------------
    @CriticalNative
    private static native boolean nEquals(long nativePtrA, long nativePtrB);
    @CriticalNative
    private static native int nHashCode(long nativePtr);
    @CriticalNative
    private static native float nGetBlurRadius(long nativePtr);
    @CriticalNative
    private static native void nSetBlurRadius(long nativePtr, float blurRadius);
    @CriticalNative
    private static native float nGetAlpha(long nativePtr);
    @CriticalNative
    private static native void nSetAlpha(long nativePtr, float alpha);
}
