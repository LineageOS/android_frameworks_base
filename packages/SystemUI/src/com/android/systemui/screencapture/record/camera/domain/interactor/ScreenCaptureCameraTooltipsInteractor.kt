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

package com.android.systemui.screencapture.record.camera.domain.interactor

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.domain.interactor.SharedPreferencesInteractor
import com.android.systemui.screencapture.common.ScreenCapture
import com.android.systemui.screencapture.common.ScreenCaptureScope
import com.android.systemui.screencapture.record.camera.data.repository.ScreenCaptureCameraTooltipsRepository
import com.android.systemui.screencapture.record.camera.domain.model.CameraTooltip
import com.android.systemui.screencapture.record.shared.ScreenRecordingLogger
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

private const val FILE_NAME = "screen_capture_prefs"
private const val TOOLTIP_ADJUST_SHOWN = "tooltip_adjust_shown"
private const val TOOLTIP_CHANGE_SHAPE_SHOWN = "tooltip_change_shape_shown"

@ScreenCaptureScope
class ScreenCaptureCameraTooltipsInteractor
@Inject
constructor(
    private val repository: ScreenCaptureCameraTooltipsRepository,
    prefsInteractor: SharedPreferencesInteractor,
    private val logger: ScreenRecordingLogger,
    @param:Background private val backgroundContext: CoroutineContext,
    @param:ScreenCapture private val coroutineScope: CoroutineScope,
) {

    val tooltip: StateFlow<CameraTooltip> =
        combine(
                repository.tooltip.onEach { logger.cameraTooltipRequested(it) },
                prefsInteractor
                    .sharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
                    .flowOn(backgroundContext),
            ) { tooltip, prefs ->
                if (
                    tooltip is CameraTooltip.Adjust &&
                        prefs.getBooleanInBackground(TOOLTIP_ADJUST_SHOWN)
                ) {
                    return@combine CameraTooltip.Invisible
                }

                if (
                    tooltip is CameraTooltip.ChangeShape &&
                        prefs.getBooleanInBackground(TOOLTIP_CHANGE_SHAPE_SHOWN)
                ) {
                    return@combine CameraTooltip.Invisible
                }

                if (tooltip !is CameraTooltip.Invisible) markAsShown(prefs, tooltip)

                tooltip
            }
            .stateIn(coroutineScope, SharingStarted.WhileSubscribed(), CameraTooltip.Invisible)

    fun setTooltip(tooltip: CameraTooltip) {
        repository.updateTooltip { tooltip }
    }

    /** Hides the [tooltip] if it's now visible */
    fun hideTooltip(tooltip: CameraTooltip) {
        repository.updateTooltip { currentTooltip ->
            currentTooltip.takeIf { it != tooltip } ?: CameraTooltip.Invisible
        }
    }

    private suspend fun SharedPreferences.getBooleanInBackground(key: String): Boolean =
        withContext(backgroundContext) { getBoolean(key, false) }

    private suspend fun markAsShown(prefs: SharedPreferences, tooltip: CameraTooltip) {
        val key =
            when (tooltip) {
                is CameraTooltip.Adjust -> TOOLTIP_ADJUST_SHOWN
                is CameraTooltip.ChangeShape -> TOOLTIP_CHANGE_SHAPE_SHOWN
                is CameraTooltip.Invisible -> return
            }
        withContext(backgroundContext) {
            with(prefs) { edit(commit = true) { putBoolean(key, true) } }
        }
        logger.cameraTooltipShown(tooltip)
    }
}
