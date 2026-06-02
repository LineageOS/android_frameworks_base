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

package com.android.systemui.screencapture.record.markup.data.repository

import com.android.systemui.lifecycle.Activatable
import kotlinx.coroutines.flow.Flow

/** Repository for interacting with the Markup Service. */
interface MarkupServiceRepository : Activatable {
    /** Flow indicating if the markup service is available. */
    val isAvailable: Flow<Boolean>

    /** Sets the active color for markup. */
    suspend fun setColor(color: Int)

    /** Shows the markup UI. */
    suspend fun show(displayId: Int, windowType: Int)

    /** Hides the markup UI. */
    suspend fun hide()
}
