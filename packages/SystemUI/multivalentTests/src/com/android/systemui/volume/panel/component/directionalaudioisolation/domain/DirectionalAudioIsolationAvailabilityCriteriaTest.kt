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

package com.android.systemui.volume.panel.component.directionalaudioisolation.domain

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.TestableLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.uiEventLogger
import com.android.internal.logging.uiEventLoggerFake
import com.android.systemui.Flags.FLAG_DESKTOP_AV_CONTROLS_BEAMFORMING
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.testScope
import com.android.systemui.statusbar.quickactions.av.domain.interactor.DesktopEffectInteractor
import com.android.systemui.statusbar.quickactions.av.shared.model.DesktopEffectModel
import com.android.systemui.testKosmosNew
import com.android.systemui.volume.panel.ui.VolumePanelUiEvent
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class DirectionalAudioIsolationAvailabilityCriteriaTest : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val kosmos = testKosmosNew()
    private val desktopEffectInteractor: DesktopEffectInteractor = mock()
    private val effectsFlow = MutableStateFlow(DesktopEffectModel())
    private lateinit var underTest: DirectionalAudioIsolationAvailabilityCriteria

    @Before
    fun setUp() {
        mContext.orCreateTestableResources.addOverride(
            com.android.systemui.res.R.bool.config_enableDesktopVCEffects,
            true,
        )
        whenever(desktopEffectInteractor.model).thenReturn(effectsFlow)
        underTest =
            DirectionalAudioIsolationAvailabilityCriteria(
                context = mContext,
                desktopEffectInteractor = desktopEffectInteractor,
                uiEventLogger = kosmos.uiEventLogger,
            )
    }

    @Test
    @EnableFlags(FLAG_DESKTOP_AV_CONTROLS_BEAMFORMING)
    fun flagEnabled_supported_isAvailable_true() =
        kosmos.testScope.runTest {
            effectsFlow.value = DesktopEffectModel(directionalAudioIsolationSupported = true)
            val isAvailable by collectLastValue(underTest.isAvailable())

            assertThat(isAvailable).isTrue()
            assertThat(kosmos.uiEventLoggerFake.logs.map { it.eventId })
                .containsExactly(
                    VolumePanelUiEvent.VOLUME_PANEL_DIRECTIONAL_AUDIO_ISOLATION_SHOWN.id
                )
        }

    @Test
    @EnableFlags(FLAG_DESKTOP_AV_CONTROLS_BEAMFORMING)
    fun flagEnabled_notSupported_isAvailable_false() =
        kosmos.testScope.runTest {
            effectsFlow.value = DesktopEffectModel(directionalAudioIsolationSupported = false)
            val isAvailable by collectLastValue(underTest.isAvailable())

            assertThat(isAvailable).isFalse()
            assertThat(kosmos.uiEventLoggerFake.logs).isEmpty()
        }

    @Test
    @DisableFlags(FLAG_DESKTOP_AV_CONTROLS_BEAMFORMING)
    fun flagDisabled_supported_isAvailable_false() =
        kosmos.testScope.runTest {
            effectsFlow.value = DesktopEffectModel(directionalAudioIsolationSupported = true)
            val isAvailable by collectLastValue(underTest.isAvailable())

            assertThat(isAvailable).isFalse()
            assertThat(kosmos.uiEventLoggerFake.logs).isEmpty()
        }

    @Test
    @DisableFlags(FLAG_DESKTOP_AV_CONTROLS_BEAMFORMING)
    fun flagDisabled_notSupported_isAvailable_false() =
        kosmos.testScope.runTest {
            effectsFlow.value = DesktopEffectModel(directionalAudioIsolationSupported = false)
            val isAvailable by collectLastValue(underTest.isAvailable())

            assertThat(isAvailable).isFalse()
            assertThat(kosmos.uiEventLoggerFake.logs).isEmpty()
        }
}
