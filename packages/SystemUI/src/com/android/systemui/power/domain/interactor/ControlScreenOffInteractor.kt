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

package com.android.systemui.power.domain.interactor

import android.content.Context
import android.os.SystemProperties
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.internal.R
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.domain.interactor.DisplayStateInteractor
import com.android.systemui.keyguard.domain.interactor.DozeInteractor
import com.android.systemui.power.data.repository.PowerRepository
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.util.kotlin.BooleanFlowOperators
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Logic for telling PowerManager that System UI wants to control the screen off animation. This is
 * used to play the light reveal animation to AOD.
 *
 * If we don't control the screen off animation, the display is screenshotted and then fades to
 * black.
 */
@SysUISingleton
class ControlScreenOffInteractor
@Inject
constructor(
    @Background val backgroundScope: CoroutineScope,
    val repository: PowerRepository,
    val dozeInteractor: DozeInteractor,
    val context: Context,
    val sceneInteractor: LegacySceneInteractor,
    val displayStateInteractor: DisplayStateInteractor,
    val powerInteractor: PowerInteractor,
) : CoreStartable {
    val forceBlanking = SystemProperties.getBoolean("debug.force_blanking", false)
    val forceNoBlanking = SystemProperties.getBoolean("debug.force_no_blanking", false)

    /**
     * Synchronous snapshot state representing the latest latched decision of whether System UI
     * controls the screen off animation. Updated only while awake.
     */
    var isControlScreenOff: Boolean by mutableStateOf(false)
        private set

    /**
     * True if the device is in a state where System UI can render the screen off animation when the
     * device goes to sleep. This is currently possible if AOD is enabled, and we're idle on
     * lockscreen or Gone (unlocked but not on shade/quick settings).
     *
     * If false, we fall back to allowing display manager to screenshot the contents of display and
     * fade to black. This is preferable if we're on Shade/QS, or in transition between scenes,
     * since otherwise the UI elements remain in motion alongside the light reveal scrim, which is
     * chaotic.
     */
    val controlScreenOff =
        if (getDisplayNeedsBlanking()) {
                // If the display needs blanking, the animation is not supported. These are build
                // properties
                // so they will never change.
                flowOf(false)
            } else {
                BooleanFlowOperators.allOf(
                        dozeInteractor.aodEnabled,
                        displayStateInteractor.isDefaultDisplayOff.map { off -> !off },
                    )
                    .flatMapLatest { preconditionsMet ->
                        if (preconditionsMet) {
                            combine(
                                    powerInteractor.isAwake,
                                    sceneInteractor.transitionStateFlow,
                                    ::Pair,
                                )
                                .filter { (isAwake, transitionState) ->
                                    // This value should only be updated while awake - once we
                                    // decide whether to
                                    // control screen off for a given sleep transition, don't change
                                    // our mind.
                                    isAwake
                                }
                                .map { (_, transitionState) ->
                                    // Only play the animation while idle on a supported scene. The
                                    // light reveal
                                    // looks chaotic when played over a transition in progress.
                                    transitionState.isIdle(Scenes.Lockscreen) ||
                                        transitionState.isIdle(Scenes.Occluded) ||
                                        transitionState.isIdle(Scenes.Gone)
                                }
                        } else {
                            flowOf(false)
                        }
                    }
            }
            .distinctUntilChanged()

    override fun start() {
        backgroundScope.launch {
            controlScreenOff.collect {
                isControlScreenOff = it
                powerInteractor.setControlScreenOff(it)
            }
        }
    }

    fun getDisplayNeedsBlanking(): Boolean {
        return forceBlanking ||
            !forceNoBlanking && context.resources.getBoolean(R.bool.config_displayBlanksAfterDoze)
    }
}
