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

package com.android.systemui.screencapture.record.camera.data.repository

import com.android.systemui.screencapture.common.ScreenCaptureUiScope
import com.android.systemui.screencapture.record.camera.domain.model.CameraTooltip
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@ScreenCaptureUiScope
class ScreenCaptureCameraTooltipsRepository @Inject constructor() {
    private val _tooltip = MutableStateFlow<CameraTooltip>(CameraTooltip.Invisible)
    val tooltip: StateFlow<CameraTooltip> = _tooltip.asStateFlow()

    fun setTooltip(tooltip: CameraTooltip) {
        _tooltip.value = tooltip
    }
}
