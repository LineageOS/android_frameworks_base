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

package com.android.systemui.media.dialog

import android.content.Context
import android.util.Log
import com.android.systemui.display.data.repository.DisplayRepository
import com.android.systemui.display.data.repository.FocusedDisplayRepository
import javax.inject.Inject

private const val TAG = "FocusedDisplayContext"

/** Extracts display context based on the currently focused display. */
class FocusedDisplayContext
@Inject
constructor(
    private val context: Context,
    private val focusedDisplayRepository: FocusedDisplayRepository,
    private val displayRepository: DisplayRepository,
) {
    /** Returns a [Context] updated with the currently focused display. */
    fun getDisplayContext(): Context {
        val displayId = focusedDisplayRepository.focusedDisplayId.value
        val display = displayRepository.getDisplay(displayId)
        return if (display != null) {
            context.createDisplayContext(display)
        } else {
            Log.e(TAG, "There is no display with id $displayId, using default context.")
            context
        }
    }
}
