/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.internal.view;

import static android.os.InputConstants.DEFAULT_DISPATCHING_TIMEOUT_MILLIS;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.hardware.input.InputManager;
import android.os.IBinder;
import android.os.InputConfig;
import android.view.InputApplicationHandle;
import android.view.InputMonitor;
import android.view.InputWindowHandle;
import android.view.SurfaceControl;
import android.view.WindowManager;

/**
 * An internal implementation of an {@link InputMonitor} that uses a spy window.
 *
 * This spy window is a layer container in the SurfaceFlinger hierarchy that does not have any
 * graphical buffer, but can still receive input. It is parented to the DisplayContent so
 * that it can spy on any pointer events that start in the DisplayContent bounds. When the
 * object is constructed, it will add itself to SurfaceFlinger.
 */
@Hide
public class GestureMonitorSpyWindow {
    final InputApplicationHandle mApplicationHandle;
    final InputWindowHandle mWindowHandle;

    // The token, InputChannel, and SurfaceControl are owned by this object.
    final IBinder mMonitorToken;
    final SurfaceControl mInputSurface;

    /**
     * Configures the provided surface for gesture monitoring by setting various properties.
     */
    public static void configureSurfaceForGestureMonitoring(@NonNull SurfaceControl inputSurface) {
        try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
            t.setLayer(inputSurface, InputManager.INPUT_OVERLAY_LAYER_GESTURE_MONITOR);
            t.setPosition(inputSurface, 0, 0);
            t.setCrop(inputSurface, null /* crop to parent surface */);
            t.show(inputSurface);
            t.apply();
        }
    }

    /**
     * Creates a new spy window for gesture monitoring.
     */
    public GestureMonitorSpyWindow(IBinder token, String name, int displayId, int pid, int uid,
            SurfaceControl sc, IBinder inputChannelToken) {
        mMonitorToken = token;
        mInputSurface = sc;

        mApplicationHandle = new InputApplicationHandle(null, name,
                DEFAULT_DISPATCHING_TIMEOUT_MILLIS);
        mWindowHandle = new InputWindowHandle(mApplicationHandle, displayId);

        mWindowHandle.name = name;
        mWindowHandle.token = inputChannelToken;
        mWindowHandle.layoutParamsType = WindowManager.LayoutParams.TYPE_SECURE_SYSTEM_OVERLAY;
        mWindowHandle.dispatchingTimeoutMillis = DEFAULT_DISPATCHING_TIMEOUT_MILLIS;
        mWindowHandle.ownerPid = pid;
        mWindowHandle.ownerUid = uid;
        mWindowHandle.scaleFactor = 1.0f;
        mWindowHandle.replaceTouchableRegionWithCrop(null /* use this surface's bounds */);
        mWindowHandle.inputConfig = InputConfig.NOT_FOCUSABLE | InputConfig.SPY;

        try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
            mWindowHandle.setTrustedOverlay(t, mInputSurface, true);
            t.setInputWindowInfo(mInputSurface, mWindowHandle);
            t.apply();
        }
    }

    /**
     * Removes the spy window from SurfaceFlinger.
     */
    public void remove() {
        try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
            t.hide(mInputSurface);
            t.remove(mInputSurface);
            t.apply();
        }
    }

    /**
     * Dumps the state of the spy window.
     */
    public String dump() {
        return "name='" + mWindowHandle.name + "', InputChannel token="
                + mWindowHandle.token + ", displayId=" + mWindowHandle.displayId;
    }
}
