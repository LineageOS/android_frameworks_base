/*
 * Copyright (C) 2022 The Android Open Source Project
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
 *
 */

package com.android.systemui.power.data.repository

import android.os.PowerManager
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.power.data.model.PowerButtonLaunchEvent
import com.android.systemui.power.shared.model.DozeScreenStateModel
import com.android.systemui.power.shared.model.ScreenPowerState
import com.android.systemui.power.shared.model.WakeSleepReason
import com.android.systemui.power.shared.model.WakefulnessModel
import com.android.systemui.power.shared.model.WakefulnessState
import com.android.systemui.util.mockito.mock
import com.android.systemui.util.time.SystemClock
import dagger.Binds
import dagger.Module
import javax.inject.Inject
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

@SysUISingleton
class FakePowerRepository @Inject constructor(private val systemClock: SystemClock = mock()) :
    PowerRepository {
    private val _isInteractive = MutableStateFlow(true)
    override val isInteractive: StateFlow<Boolean> = _isInteractive.asStateFlow()

    private val _wakefulness = MutableStateFlow(WakefulnessModel())
    override val wakefulness = _wakefulness.asStateFlow()

    private val _wakefulnessEvents =
        MutableSharedFlow<WakefulnessModel>(
                replay = 1,
                extraBufferCapacity = 3,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )
            .also { it.tryEmit(WakefulnessModel()) }
    override val wakefulnessEvents = _wakefulnessEvents.asSharedFlow()

    private val _screenPowerState = MutableStateFlow(ScreenPowerState.SCREEN_OFF)
    override val screenPowerState = _screenPowerState.asStateFlow()

    override val dozeScreenState = MutableStateFlow(DozeScreenStateModel.UNKNOWN)

    override val powerButtonLaunchEvents =
        MutableSharedFlow<PowerButtonLaunchEvent>(
            replay = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    private val _lastUserTouchTime = MutableStateFlow(0L)
    override val lastUserTouchTime = _lastUserTouchTime.asStateFlow()

    var controlScreenOff: Boolean? = null

    var lastWakeWhy: String? = null
    var lastWakeReason: Int? = null

    var userTouchRegistered = false

    fun setInteractive(value: Boolean) {
        _isInteractive.value = value
    }

    override fun wakeUp(why: String, @PowerManager.WakeReason wakeReason: Int) {
        lastWakeWhy = why
        lastWakeReason = wakeReason
    }

    override fun userTouch(noChangeLights: Boolean) {
        userTouchRegistered = true
        _lastUserTouchTime.value = systemClock.uptimeMillis()
    }

    override fun updateWakefulness(
        rawState: WakefulnessState,
        lastWakeReason: WakeSleepReason,
        lastSleepReason: WakeSleepReason,
        powerButtonLaunchGestureTriggered: Boolean,
        asleepOrWakingFromPreviouslyEnteredDevice: Boolean,
    ) {
        val wakefulness =
            WakefulnessModel(
                rawState,
                lastWakeReason,
                lastSleepReason,
                powerButtonLaunchGestureTriggered,
                asleepOrWakingFromPreviouslyEnteredDevice,
            )

        _wakefulnessEvents.tryEmit(wakefulness)
        _wakefulness.value = wakefulness
    }

    override fun setScreenPowerState(state: ScreenPowerState) {
        _screenPowerState.value = state
    }

    override fun setControlScreenOff(controlScreenOff: Boolean) {
        this.controlScreenOff = controlScreenOff
    }

    override fun onPowerButtonLaunchEvent(event: PowerButtonLaunchEvent) {
        powerButtonLaunchEvents.tryEmit(event)
    }
}

@Module
interface FakePowerRepositoryModule {
    @Binds fun bindFake(fake: FakePowerRepository): PowerRepository
}
