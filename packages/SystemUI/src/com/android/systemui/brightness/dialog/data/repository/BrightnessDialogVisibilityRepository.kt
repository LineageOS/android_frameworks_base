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

package com.android.systemui.brightness.dialog.data.repository

import com.android.systemui.brightness.dialog.shared.model.BrightnessDialogShowRequest
import com.android.systemui.brightness.dialog.shared.model.BrightnessDialogVisibilityModel
import kotlinx.coroutines.flow.Flow

/** Repository for managing the visibility state of the Brightness Dialog. */
interface BrightnessDialogVisibilityRepository {
    /** Current visibility state of the brightness dialog. */
    val visibility: BrightnessDialogVisibilityModel

    /**
     * Flow of transient requests to show the dialog.
     *
     * This flow emits events that should typically be consumed only once. Consumers should be
     * careful if multiple collectors are active, as each collector will receive every event.
     */
    val showDialogExternalRequests: Flow<BrightnessDialogShowRequest>

    /** Updates the visibility to [BrightnessDialogVisibilityModel.Visible]. */
    fun showDialog(triggeredByBrightnessKey: Boolean, triggerWindowToken: android.os.IBinder?)

    /** Updates the visibility to [BrightnessDialogVisibilityModel.Invisible]. */
    fun hideDialog()
}
