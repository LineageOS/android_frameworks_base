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

package com.android.systemui.contextualcursor.domain.interactor

import android.view.Display
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon

interface ContextualCursorInteractor {
    data class StatusIconState(
        val isSelected: Boolean,
        val icon: Icon,
        val contentDescription: ContentDescription,
    )

    /** The current state of the contextual cursor status icon. */
    val statusIcon: StatusIconState?

    enum class EntryPointType {
        NONE,
        CURSOR_SHAKE,
        HID_EVENT,
        KEYBOARD_SHORTCUT,
        STATUS_BAR_ICON,
    }

    /**
     * Notifies the contextual cursor module that the user has triggered the feature.
     *
     * @param entryPoint The entry point that triggered the contextual cursor.
     * @param displayId The ID of the display to launch on, defaults to Display.DEFAULT_DISPLAY.
     * @param x The x-coordinate of the cursor when triggered.
     * @param y The y-coordinate of the cursor when triggered.
     */
    fun onUserTrigger(
        entryPoint: EntryPointType,
        displayId: Int = Display.DEFAULT_DISPLAY,
        x: Float = 0f,
        y: Float = 0f,
    )
}
