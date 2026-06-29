/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.statusbar.phone

import android.app.Dialog
import android.content.res.Configuration
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.MotionEvent
import android.view.View
import com.android.systemui.animation.back.BackAnimationSpec
import com.android.systemui.animation.back.floatingSystemSurfacesForSysUi

/**
 * A delegate class that should be implemented in place of subclassing [Dialog].
 *
 * To use with [SystemUIDialog], implement this interface and then pass an instance of your
 * implementation to [SystemUIDialog.Factory.create].
 */
interface DialogDelegate<T : Dialog> {
    /** Called before [Dialog.onCreate] is called. */
    fun beforeCreate(dialog: T, savedInstanceState: Bundle?) {}

    /** Called after [Dialog.onCreate] is called. */
    fun onCreate(dialog: T, savedInstanceState: Bundle?) {}

    /** Called after [Dialog.onStart] is called. */
    fun onStart(dialog: T) {}

    /** Called after [Dialog.onStop] is called. */
    fun onStop(dialog: T) {}

    /** Called before [Dialog.dismiss] is called. */
    fun beforeDismiss(dialog: T) {}

    /** Called after [Dialog.onWindowFocusChanged] is called. */
    fun onWindowFocusChanged(dialog: T, hasFocus: Boolean) {}

    /** Called after [View.onConfigurationChanged] is called. */
    fun onConfigurationChanged(dialog: T, configuration: Configuration) {}

    fun getWidth(dialog: T): Int = SystemUIDialog.getDefaultDialogWidth(dialog)

    fun getHeight(dialog: T): Int = SystemUIDialog.getDefaultDialogHeight()

    /**
     * Returns whether this dialog should "stash" the taskbar.
     *
     * A stashing dialog typically hides other parts of the UI and prevents them from being
     * interactable while the dialog is showing. If this method returns false, interface elements
     * like a Taskbar may be visible and interactable while the dialog is showing.
     */
    fun shouldStashTaskbar(dialog: T): Boolean = true

    /** Returns whether this dialog should be dismissed when the shade collapses. */
    fun shouldDismissOnShadeCollapse(dialog: T): Boolean = false

    /**
     * Returns whether this dialog should be dismissed when the system broadcasts the
     * ACTION_CLOSE_SYSTEM_DIALOGS intent.
     */
    fun shouldDismissOnAcsd(dialog: T): Boolean = true

    fun getBackAnimationSpec(displayMetricsProvider: () -> DisplayMetrics): BackAnimationSpec =
        BackAnimationSpec.floatingSystemSurfacesForSysUi(displayMetricsProvider)

    fun dispatchTouchEvent(dialog: T, motionEvent: MotionEvent): Boolean = false

    fun onTouchEvent(dialog: T, motionEvent: MotionEvent): Boolean = false
}
