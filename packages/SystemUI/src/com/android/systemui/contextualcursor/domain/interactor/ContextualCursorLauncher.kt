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

interface ContextualCursorLauncher {
    /**
     * Launches contextual cursor with the entry point.
     *
     * @param entryPoint The entry point to trigger the launch action.
     * @param displayId The ID of the display to launch on, defaults to Display.DEFAULT_DISPLAY.
     */
    fun launch(entryPoint: EntryPointType, displayId: Int = Display.DEFAULT_DISPLAY)
}

enum class EntryPointType {
    NONE,
    CURSOR_SHAKE,
    KEYBOARD_SHORTCUT,
    STATUS_BAR_ICON,
}
