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
package android.platform.test.ravenwood;

import android.content.res.Configuration;
import android.os.SystemProperties;
import android.util.DisplayMetrics;
import android.view.Surface;

import com.android.ravenwood.common.RavenwoodInternalUtils;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Keeps track of states associated with "device".
 *
 * We start with a minimum set and add more parapeters as needed. (e.g. app width/height is
 * currently missing we always use display logical width/height as of 2026-08)
 */
public class RavenwoodDeviceState {
    public static final String TAG = RavenwoodInternalUtils.TAG;

    private static final AtomicReference<RavenwoodDeviceState> sInstance = new AtomicReference<>();

    /** Initialize the singleton instance */
    public static  void init() {
        if (!sInstance.compareAndSet(null, new RavenwoodDeviceState())) {
            throw new RuntimeException("RavenwoodDeviceState already initialized!");
        }
    }

    /** Return the singleton instance */
    public static RavenwoodDeviceState getInstance() {
        return Objects.requireNonNull(sInstance.get(), "init() not called");
    }

    private volatile boolean mInTouchMode;
    private volatile int mDisplayLogicalWidth;
    private volatile int mDisplayLogicalHeight;
    private volatile int mDisplayDensityDpi;

    @Configuration.Orientation
    private volatile int mDisplayOrientation;

    @Surface.Rotation
    private volatile int mRotation = Surface.ROTATION_0;

    private RavenwoodDeviceState() {
        mInTouchMode = true; // Note, we override it once we can access the resources.
        mDisplayLogicalWidth = SystemProperties.getInt("ro.ravenwood.display.logical_width", 600);
        mDisplayLogicalHeight = SystemProperties.getInt("ro.ravenwood.display.logical_height", 800);
        mDisplayOrientation = Configuration.ORIENTATION_PORTRAIT;
        mDisplayDensityDpi = DisplayMetrics.DENSITY_DEVICE_STABLE;
    }

    /** Whether in touch mode or not */
    public boolean isInTouchMode() {
        return mInTouchMode;
    }

    /** Set whether in touch mode or not */
    public void setInTouchMode(boolean mInTouchMode) {
        RavenwoodErrorHandler.onWarningDetected(
                "setInTouchMode(" + mInTouchMode + ") called but it's not fully supported!");
        this.mInTouchMode = mInTouchMode;
        // TODO: Propagate the changes
    }

    /** Default display logical width */
    public int getDisplayLogicalWidth() {
        return mDisplayLogicalWidth;
    }

    /** Default display logical height */
    public int getDisplayLogicalHeight() {
        return mDisplayLogicalHeight;
    }

    /** Default display density */
    public int getDisplayDensityDpi() {
        return mDisplayDensityDpi;
    }

    /** Default display orientation */
    @Configuration.Orientation
    public int getDisplayOrientation() {
        return mDisplayOrientation;
    }

    /** Default screen orientation */
    @Surface.Rotation
    public int getRotation() {
        return mRotation;
    }

    /**
     * Set screen rotation. Currently, setting it only changes the screen dimensions but it won't
     * trigger activity recreation, etc.
     * @param rotation
     */
    public void setRotation(@Surface.Rotation int rotation) {
        RavenwoodErrorHandler.onWarningDetected(
                "setRotation(" + rotation + ") called but it's not fully supported!");
        mRotation = rotation;

        // TODO: Update orientation too and propagate the changes
    }
}
