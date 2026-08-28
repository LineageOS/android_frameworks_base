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

import android.hardware.display.ambientDisplayConfiguration
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.systemui.SysuiTestCase
import com.android.systemui.display.data.repository.displayRepository
import com.android.systemui.kosmos.collectValues
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.fakeSettings
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ControlScreenOffInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val underTest = kosmos.controlScreenOffInteractor

    private val transitionState =
        MutableStateFlow<ObservableTransitionState>(
            ObservableTransitionState.Idle(Scenes.Lockscreen)
        )

    @Before
    fun setUp() {
        kosmos.sceneInteractor.setTransitionState(transitionState)
    }

    @Test
    fun controlScreenOff_falseIfAodDisabledTrueIfEnabled() = kosmos.runTest {
        val values by collectValues(underTest.controlScreenOff)

        displayRepository.setDefaultDisplayOff(false)

        ambientDisplayConfiguration.alwaysOnEnabled = false
        fakeSettings.putInt(Settings.Secure.DOZE_ALWAYS_ON, 0)
        runCurrent()

        assertEquals(listOf(false), values)

        ambientDisplayConfiguration.alwaysOnEnabled = true
        fakeSettings.putInt(Settings.Secure.DOZE_ALWAYS_ON, 1)
        runCurrent()

        assertEquals(listOf(false, true), values)
    }

    @Test
    fun controlScreenOff_falseIfDisplayOff() = kosmos.runTest {
        val values by collectValues(underTest.controlScreenOff)

        displayRepository.setDefaultDisplayOff(false)
        ambientDisplayConfiguration.alwaysOnEnabled = true
        fakeSettings.putInt(Settings.Secure.DOZE_ALWAYS_ON, 1)
        runCurrent()

        assertEquals(listOf(true), values)

        displayRepository.setDefaultDisplayOff(true)
        runCurrent()

        assertEquals(listOf(true, false), values)
    }

    @Test
    fun controlScreenOff_falseInInvalidScenes() = kosmos.runTest {
        val values by collectValues(underTest.controlScreenOff)

        displayRepository.setDefaultDisplayOff(false)
        ambientDisplayConfiguration.alwaysOnEnabled = true
        fakeSettings.putInt(Settings.Secure.DOZE_ALWAYS_ON, 1)
        runCurrent()

        assertEquals(listOf(true), values)

        transitionState.value = ObservableTransitionState.Idle(Scenes.Shade)
        runCurrent()

        assertEquals(listOf(true, false), values)

        transitionState.value = ObservableTransitionState.Idle(Scenes.Occluded)
        runCurrent()

        assertEquals(listOf(true, false, true), values)

        transitionState.value = ObservableTransitionState.Idle(Scenes.Lockscreen)
        runCurrent()

        assertEquals(listOf(true, false, true), values)
    }
}
