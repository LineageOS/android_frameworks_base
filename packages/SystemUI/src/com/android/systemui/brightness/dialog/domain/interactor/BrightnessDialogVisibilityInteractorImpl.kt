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

package com.android.systemui.brightness.dialog.domain.interactor

import android.view.accessibility.AccessibilityManager
import com.android.systemui.accessibility.data.repository.AccessibilityRepository
import com.android.systemui.brightness.dialog.data.repository.BrightnessDialogVisibilityRepository
import com.android.systemui.brightness.dialog.shared.model.BrightnessDialogVisibilityModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.volume.dialog.data.VolumeDialogVisibilityRepository
import com.android.systemui.volume.dialog.shared.model.VolumeDialogVisibilityModel
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.launch

@SysUISingleton
class BrightnessDialogVisibilityInteractorImpl
@Inject
constructor(
    @param:Background private val backgroundScope: CoroutineScope,
    private val repository: BrightnessDialogVisibilityRepository,
    private val shadeInteractor: ShadeInteractor,
    private val volumeDialogVisibilityRepository: VolumeDialogVisibilityRepository,
    private val accessibilityRepository: AccessibilityRepository,
) : HydratedActivatable(), BrightnessDialogVisibilityInteractor {

    override val state: BrightnessDialogVisibilityModel
        get() = repository.visibility

    private var timeoutJob: Job? = null

    override suspend fun onActivated() {
        try {
            coroutineScope {
                launch {
                    repository.showDialogExternalRequests.collect { request ->
                        if (shadeInteractor.isQsExpanded.value) return@collect

                        show(request.triggeredByKeyPress, request.triggerWindowToken)
                    }
                }

                // Listen for changes to QS shade and volume dialog to hide
                combine(
                        shadeInteractor.isQsExpanded,
                        volumeDialogVisibilityRepository.dialogVisibility,
                    ) { isQsExpanded, volumeVisibility ->
                        if (
                            isQsExpanded || volumeVisibility is VolumeDialogVisibilityModel.Visible
                        ) {
                            hide()
                        }
                    }
                    .launchIn(this)
            }
        } finally {
            hide()
        }
    }

    override fun show(triggeredByBrightnessKey: Boolean, triggerWindowToken: android.os.IBinder?) {
        repository.showDialog(triggeredByBrightnessKey, triggerWindowToken)
        if (triggeredByBrightnessKey) {
            scheduleTimeout()
        } else {
            cancelTimeout()
        }
    }

    override fun hide() {
        repository.hideDialog()
        cancelTimeout()
    }

    override fun onUserInteraction(isPressed: Boolean) {
        val state = state
        if (state is BrightnessDialogVisibilityModel.Visible && state.triggeredByBrightnessKey) {
            if (isPressed) {
                cancelTimeout()
            } else {
                scheduleTimeout()
            }
        }
    }

    /** Schedules or resets the dismissal timeout. */
    private fun scheduleTimeout() {
        cancelTimeout()
        timeoutJob =
            backgroundScope.launch {
                val timeout =
                    accessibilityRepository.getRecommendedTimeout(
                        DEFAULT_TIMEOUT,
                        AccessibilityManager.FLAG_CONTENT_CONTROLS,
                    )
                delay(timeout)
                hide()
            }
    }

    /** Cancels any active dismissal timeout. */
    private fun cancelTimeout() {
        timeoutJob?.cancel()
        timeoutJob = null
    }

    companion object {
        private val DEFAULT_TIMEOUT = 3.seconds
    }
}
