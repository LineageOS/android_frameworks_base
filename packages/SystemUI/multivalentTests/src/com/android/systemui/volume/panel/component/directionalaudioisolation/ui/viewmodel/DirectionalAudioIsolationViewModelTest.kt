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

package com.android.systemui.volume.panel.component.directionalaudioisolation.ui.viewmodel

import android.content.applicationContext
import android.testing.TestableLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.uiEventLogger
import com.android.internal.logging.uiEventLoggerFake
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.testScope
import com.android.systemui.statusbar.quickactions.av.domain.interactor.DesktopEffectInteractor
import com.android.systemui.statusbar.quickactions.av.shared.model.DesktopEffectModel
import com.android.systemui.testKosmosNew
import com.android.systemui.user.data.repository.userRepository
import com.android.systemui.volume.panel.ui.VolumePanelUiEvent
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class DirectionalAudioIsolationViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val desktopEffectInteractor: DesktopEffectInteractor = mock()
    private val effectsFlow = MutableStateFlow(DesktopEffectModel())
    private lateinit var underTest: DirectionalAudioIsolationViewModel

    @Before
    fun setUp() {
        whenever(desktopEffectInteractor.model).thenReturn(effectsFlow)
        whenever(desktopEffectInteractor.effectsForUser(any())).thenReturn(effectsFlow)
        underTest =
            DirectionalAudioIsolationViewModel(
                context = kosmos.applicationContext,
                coroutineScope = kosmos.applicationCoroutineScope,
                userRepository = kosmos.userRepository,
                desktopEffectInteractor = desktopEffectInteractor,
                uiEventLogger = kosmos.uiEventLogger,
            )
    }

    @Test
    fun buttonViewModel_mapsActiveStateCorrectly() =
        kosmos.testScope.runTest {
            effectsFlow.value = DesktopEffectModel(directionalAudioIsolation = true)
            val buttonViewModel by collectLastValue(underTest.buttonViewModel)

            assertThat(buttonViewModel?.isActive).isTrue()
        }

    @Test
    fun buttonViewModel_mapsInactiveStateCorrectly() =
        kosmos.testScope.runTest {
            effectsFlow.value = DesktopEffectModel(directionalAudioIsolation = false)
            val buttonViewModel by collectLastValue(underTest.buttonViewModel)

            assertThat(buttonViewModel?.isActive).isFalse()
        }

    @Test
    fun setIsDirectionalAudioIsolationEnabled_togglesInteractor() =
        kosmos.testScope.runTest {
            val userId = kosmos.userRepository.getSelectedUserInfo().id
            underTest.setIsDirectionalAudioIsolationEnabled(true)

            verify(desktopEffectInteractor)
                .setDirectionalAudioIsolation(userId = userId, newValue = true)
            val log = kosmos.uiEventLoggerFake.logs.first()
            assertThat(log.eventId)
                .isEqualTo(VolumePanelUiEvent.VOLUME_PANEL_DIRECTIONAL_AUDIO_ISOLATION_CLICKED.id)
            assertThat(log.position).isEqualTo(VolumePanelUiEvent.BUTTON_ENABLED)
        }
}
