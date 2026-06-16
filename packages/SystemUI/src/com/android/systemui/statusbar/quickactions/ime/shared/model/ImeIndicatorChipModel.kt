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

package com.android.systemui.statusbar.quickactions.ime.shared.model

import android.view.Display
import com.android.systemui.inputmethod.data.model.InputMethodModel

/** Model used to display an IME indicator chip in the status bar. */
data class ImeIndicatorChipModel(
    val isVisible: Boolean,
    val selectedSubtype: InputMethodModel.Subtype?,

    /**
     * ID of the display where the relevant user's InputMethodPicker with StatusBar Chip entry point
     * is currently shown. [Display.INVALID_DISPLAY] indicates that the relevant user's
     * InputMethodPicker with StatusBarChip entry point is currently not shown.
     */
    // ImeIndicator is a LaunchChip with no associated popups. It launches InputMethodPicker dialog
    // (via InputMethodManager API) that appears as if it were a StatusBar popup, thus needing this
    // as a workaround for chip highlight while Picker is shown, to mimic PopupChip behaviour.
    // TODO: b/518638459 - Migrate ImeIndicator chip to become a PopupChip embedding
    // InputMethodPicker, once the latter is embeddable, then dismantle this workaround.
    val inputMethodPickerDisplayId: Int,
) {
    val isInputMethodPickerShown: Boolean
        get() = inputMethodPickerDisplayId != Display.INVALID_DISPLAY
}
