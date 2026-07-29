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
package com.android.wm.shell.hierarchy.modes

import com.android.wm.shell.hierarchy.modes.PresentationState.EnterStateParams
import com.android.wm.shell.hierarchy.modes.PresentationState.ExitStateParams

/** Interface to the available capabilities on each display on this form factor. */
interface FormFactorCapabilities {
    /** Gets the mode instance of the specified class if supported by this form factor. */
    fun <T : Mode> getMode(modeClass: Class<T>): T? = null

    /**
     * Returns the list of available modes for a display. This list is used to notify modes when
     * displays are added/removed to allow them to prepopulate the hierarchy with necessary
     * containers for that display.
     */
    fun getAvailableModesForDisplay(displayId: Int): List<Mode> {
        return mutableListOf()
    }

    /**
     * Returns the list of available states for a display. This list is used to notify states when
     * displays are added/removed to allow them to prepopulate the hierarchy with necessary surfaces
     * for that display.
     *
     * NOTE: This does not include the Mode's default presentation states.
     */
    fun getAvailableStatesForDisplay(displayId: Int): List<PresentationState>

    /** Request to enter a state. */
    fun enterState(state: PresentationState, request: EnterStateParams)

    /** Request to exit a state. */
    fun exitState(state: PresentationState, request: ExitStateParams)
}
