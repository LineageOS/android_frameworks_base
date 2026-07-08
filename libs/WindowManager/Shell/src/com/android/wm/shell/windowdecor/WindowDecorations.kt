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

package com.android.wm.shell.windowdecor

import com.android.wm.shell.shared.annotations.ExternalThread
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandlePositionCallback
import java.util.concurrent.Executor

/**
 * Interface used to notify window decorations about status bar events.
 *
 * This component allows external modules, such as SystemUI, to relay hover state changes to the
 * window decorations managed within the Shell, which can then update the visibility of immersive
 * window controls.
 */
@ExternalThread
interface WindowDecorations {
    /**
     * Notifies that the status bar hover state on a specific display has changed.
     *
     * @param displayId the ID of the display where the hover event occurred
     * @param hovered true if the status bar is currently hovered, false otherwise
     * @param x the absolute X coordinate of the hover event in window coordinates
     * @param y the absolute Y coordinate of the hover event in window coordinates
     */
    fun onStatusBarHoverChanged(displayId: Int, hovered: Boolean, x: Float, y: Float)

    /** Adds a listener to be notified when the position of app handles changes. */
    fun addAppHandlePositionListener(sysuiExecutor: Executor, listener: AppHandlePositionCallback)

    /** Removes a previously registered app handle position listener. */
    fun removeAppHandlePositionListener(listener: AppHandlePositionCallback)
}
