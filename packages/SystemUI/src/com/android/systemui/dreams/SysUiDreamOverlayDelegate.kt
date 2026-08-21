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

package com.android.systemui.dreams

import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.android.systemui.dreams.domain.interactor.DreamOverlayInteractor
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Encapsulates the business logic and lifecycle management for [SysUiDreamOverlayService].
 * Decoupled from the Android framework [android.service.dreams.DreamOverlayService] to enable pure
 * unit testing.
 */
class SysUiDreamOverlayDelegate
@Inject
constructor(
    private val dreamOverlayInteractor: DreamOverlayInteractor,
    private val dreamOverlayCallbackController: DreamOverlayCallbackController,
    private val wakeGestureMonitor: WakeGestureMonitor,
    private val dreamOverlayStateController: DreamOverlayStateController,
    private val lifecycleOwner: DreamOverlayLifecycleOwner,
) : LifecycleOwner by lifecycleOwner {

    private var dreamJob: Job? = null

    fun onCreate() {
        lifecycleOwner.currentState = Lifecycle.State.CREATED
    }

    fun onStartDream(
        layoutParams: WindowManager.LayoutParams,
        isPreviewMode: Boolean,
        shouldShowComplications: Boolean,
    ) {
        dreamOverlayStateController.shouldShowComplications = shouldShowComplications
        dreamOverlayCallbackController.onStartDream()
        dreamJob?.cancel()
        dreamJob = lifecycleScope.launch {
            launch {
                wakeGestureMonitor.wakeUpDetected.collect {
                    dreamOverlayInteractor.onPickupDetected()
                }
            }
            launch { dreamOverlayInteractor.syncGestureBlockingWithDreamState(isPreviewMode) }
            launch {
                dreamOverlayInteractor.dreamLifecycleState.collect { targetState ->
                    lifecycleOwner.currentState = targetState
                }
            }
        }
    }

    fun onEndDream() {
        dreamJob?.cancel()
        dreamJob = null
        lifecycleOwner.currentState = Lifecycle.State.CREATED
    }

    fun onWakeRequested() {
        dreamOverlayInteractor.onWakeRequested()
    }

    fun onWakeUp() {
        dreamOverlayCallbackController.onWakeUp()
    }

    fun onComeToFront() {
        dreamOverlayInteractor.onComeToFront()
    }

    fun triggerDreamSwitcherDialog() {
        // Called when dream switcher dialog is triggered
    }

    fun onDestroy() {
        dreamJob?.cancel()
        dreamJob = null
        lifecycleOwner.currentState = Lifecycle.State.DESTROYED
    }
}
