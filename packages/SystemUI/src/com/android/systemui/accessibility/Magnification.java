/*
 * Copyright (C) 2019 The Android Open Source Project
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

package com.android.systemui.accessibility;

import android.annotation.MainThread;
import android.annotation.Nullable;
import android.view.accessibility.IRemoteMagnificationAnimationCallback;

import com.android.systemui.CoreStartable;

/** Interface for managing magnification connection calls from system process. */
public interface Magnification extends CoreStartable {

    /** Enables window magnification. */
    @MainThread
    void enableWindowMagnification(
            int displayId,
            float scale,
            float centerX,
            float centerY,
            float magnificationFrameOffsetRatioX,
            float magnificationFrameOffsetRatioY,
            @Nullable IRemoteMagnificationAnimationCallback callback);

    /** Sets the scale for window magnification. */
    @MainThread
    void setScaleForWindowMagnification(int displayId, float scale);

    /** Offsets window magnification. */
    @MainThread
    void moveWindowMagnification(int displayId, float offsetX, float offsetY);

    /** Disables window magnification. */
    @MainThread
    void disableWindowMagnification(
            int displayId, @Nullable IRemoteMagnificationAnimationCallback callback);

    /** Called when fullscreen magnification activation changes. */
    @MainThread
    void onFullscreenMagnificationActivationChanged(int displayId, boolean activated);

    /** Shows the magnification button. */
    @MainThread
    void showMagnificationButton(int displayId, int magnificationMode);

    /** Removes the magnification button. */
    @MainThread
    void removeMagnificationButton(int displayId);

    /** Called when magnification scale changes. */
    @MainThread
    void onMagnificationScaleChanged(int userId, int displayId, float scale);

    /** Hides the magnification panel. */
    @MainThread
    void hideMagnificationPanel(int displayId);

    /** Moves window magnification to position. */
    @MainThread
    void moveWindowMagnificationToPosition(
            int displayId,
            float positionX,
            float positionY,
            IRemoteMagnificationAnimationCallback callback);

    /**
     * Returns {@code true} if any magnification controller is currently activated.
     * Otherwise, it returns {@code false}.
     *
     * @param displayId the displayId to check.
     */
    @MainThread
    boolean isAnyMagnificationActivated(int displayId);

    /**
     * Registers a listener to receive changes to magnification on/off status.
     */
    @MainThread
    void registerActivationChangedListener(MagnificationActivationChangedListener listener);

    /**
     * Unregisters a listener to stop receiving changes to magnification on/off status.
     */
    @MainThread
    void unregisterActivationChangedListener(MagnificationActivationChangedListener listener);

    interface MagnificationActivationChangedListener {
        /**
         * Callback for whenever the on/off status changes.
         */
        void onActivationChanged(int displayId);
    }
}
