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

package com.android.systemui.brightness.dialog.shared.model

/** Represents if the brightness dialog is currently visible. */
sealed interface BrightnessDialogVisibilityModel {
    data class Visible(
        val triggeredByBrightnessKey: Boolean,
        /**
         * The IBinder window token that triggered the dialog, if available. This is used to launch
         * the dialog within the bounds of the window.
         */
        val triggerWindowToken: android.os.IBinder?,
    ) : BrightnessDialogVisibilityModel

    data object Invisible : BrightnessDialogVisibilityModel
}
