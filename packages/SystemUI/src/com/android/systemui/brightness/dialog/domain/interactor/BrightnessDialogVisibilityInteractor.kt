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

package com.android.systemui.brightness.dialog.domain.interactor

import com.android.systemui.brightness.dialog.shared.model.BrightnessDialogVisibilityModel
import com.android.systemui.lifecycle.Activatable

/** Interactor for managing the visibility state of the Brightness Dialog. */
interface BrightnessDialogVisibilityInteractor : Activatable {
    /** Current visibility state of the brightness dialog. */
    val state: BrightnessDialogVisibilityModel

    /**
     * Triggers the brightness dialog to become visible. This should be called when the dialog is
     * requested to be shown (e.g., via a key press). It also handles scheduling the dismissal
     * timeout if triggered by the brightness key.
     */
    fun show(triggeredByBrightnessKey: Boolean, triggerWindowToken: android.os.IBinder?)

    /**
     * Triggers the brightness dialog to become invisible. This should be called when the dialog
     * needs to be dismissed
     */
    fun hide()

    /**
     * Should be called when the user interacts with the dialog. Resets the dismissal timeout to
     * keep the dialog visible during user interaction.
     *
     * The `isPressed` parameter indicates the touch event state: passing `true` on contact down
     * cancels the timeout to prevent dismissal while touching, and passing `false` on release
     * contacts reschedules the timeout to start counting down again.
     *
     * @param isPressed True if the user is actively touching the control, false if they have
     *   released contact.
     */
    fun onUserInteraction(isPressed: Boolean)
}
