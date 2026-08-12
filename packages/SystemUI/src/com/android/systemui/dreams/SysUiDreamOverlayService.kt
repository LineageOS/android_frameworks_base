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

import android.content.Context
import android.service.dreams.DreamOverlayService
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.dreams.domain.interactor.DreamOverlayInteractor
import com.android.systemui.util.concurrency.DelayableExecutor
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Refactored Unidirectional Data Flow (UDF) implementation of [DreamOverlayServiceLegacy]. This
 * class is a placeholder for the eventual migration of the legacy service to UDF. For now, it will
 * contain the skeleton for the refactored service.
 */
@SysUISingleton
class SysUiDreamOverlayService
@Inject
constructor(
    context: Context,
    @Main executor: DelayableExecutor,
    private val dreamOverlayInteractor: DreamOverlayInteractor,
    private val dreamOverlayCallbackController: DreamOverlayCallbackController,
    private val wakeGestureMonitor: WakeGestureMonitor,
    private val dreamOverlayStateController: DreamOverlayStateController,
) : DreamOverlayService(executor), LifecycleOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    private var dreamJob: Job? = null

    override fun onCreate() {
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        super.onCreate()
    }

    override fun onStartDream(layoutParams: WindowManager.LayoutParams) {
        dreamOverlayStateController.shouldShowComplications = shouldShowComplications()
        dreamOverlayCallbackController.onStartDream()
        dreamJob?.cancel()
        dreamJob = lifecycleScope.launch {
            launch {
                wakeGestureMonitor.wakeUpDetected.collect {
                    dreamOverlayInteractor.onPickupDetected()
                }
            }
            launch {
                dreamOverlayInteractor.syncGestureBlockingWithDreamState(isDreamInPreviewMode)
            }
            dreamOverlayInteractor.dreamLifecycleState.collect { targetState ->
                lifecycleRegistry.currentState = targetState
            }
        }
    }

    override fun onEndDream() {
        dreamJob?.cancel()
        dreamJob = null
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    override fun onWakeRequested() {
        dreamOverlayInteractor.onWakeRequested()
    }

    override fun onWakeUp() {
        dreamOverlayCallbackController.onWakeUp()
    }

    override fun onComeToFront() {
        dreamOverlayInteractor.onComeToFront()
    }

    override fun triggerDreamSwitcherDialog() {
        // Called when dream switcher dialog is triggered
    }

    override fun onDestroy() {
        dreamJob?.cancel()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }
}
