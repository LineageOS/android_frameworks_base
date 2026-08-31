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

package com.android.systemui.agenticon.ui.viewmodel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.agentIconUiStateInteractor
import com.android.systemui.agenticon.domain.interactor.defaultAgentIcon
import com.android.systemui.agenticon.domain.interactor.fakeIconSceneInteractor
import com.android.systemui.agenticon.domain.interactor.fakeShortWhisperSceneInteractor
import com.android.systemui.agenticon.domain.interactor.iconSceneInteractor
import com.android.systemui.agenticon.domain.interactor.shortWhisperSceneInteractor
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.AvailableUi
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { agentIconViewModel }

    @Before
    fun setUp() {
        kosmos.iconSceneInteractor = kosmos.fakeIconSceneInteractor
        kosmos.shortWhisperSceneInteractor = kosmos.fakeShortWhisperSceneInteractor
    }

    @Test
    fun restingScene_whenIconIsNotNull_returnsIconScene() = kosmos.runTest {
        fakeIconSceneInteractor.icon = defaultAgentIcon

        assertThat(underTest.restingScene()).isEqualTo(AgentIconStl.Scenes.Icon)
    }

    @Test
    fun restingScene_whenIconIsNull_returnsGoneScene() = kosmos.runTest {
        fakeIconSceneInteractor.icon = null

        assertThat(underTest.restingScene()).isEqualTo(AgentIconStl.Scenes.Gone)
    }

    @Test
    fun registerSurface_delegatesToInteractor() = kosmos.runTest {
        underTest.unregisterSurface(AgentIconLocation.TEST)
        runCurrent()
        assertThat(agentIconUiStateInteractor.availableUi.value).isEqualTo(AvailableUi.NONE)

        underTest.registerSurface(AgentIconLocation.STATUS_BAR)
        runCurrent()

        assertThat(agentIconUiStateInteractor.availableUi.value)
            .isEqualTo(AgentIconLocation.STATUS_BAR.supportedUi)
    }

    @Test
    fun unregisterSurface_delegatesToInteractor() = kosmos.runTest {
        underTest.unregisterSurface(AgentIconLocation.TEST)
        runCurrent()

        assertThat(agentIconUiStateInteractor.availableUi.value).isEqualTo(AvailableUi.NONE)
    }

    @Test
    fun contentDescription_whenIconScene_returnsIconContentDescription() = kosmos.runTest {
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeShortWhisperSceneInteractor.contentDescription = "Test Whisper"
        underTest.stlState.snapTo(AgentIconStl.Scenes.Icon)

        assertThat(underTest.contentDescription).isEqualTo(defaultAgentIcon.contentDescription)
    }

    @Test
    fun contentDescription_whenShortWhisperScene_returnsWhisperContentDescription() =
        kosmos.runTest {
            fakeIconSceneInteractor.icon = defaultAgentIcon
            fakeShortWhisperSceneInteractor.contentDescription = "Test Whisper"
            underTest.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)

            assertThat(underTest.contentDescription).isEqualTo("Test Whisper")
        }

    @Test
    fun contentDescription_whenGoneScene_returnsNull() = kosmos.runTest {
        fakeIconSceneInteractor.icon = defaultAgentIcon
        fakeShortWhisperSceneInteractor.contentDescription = "Test Whisper"
        underTest.stlState.snapTo(AgentIconStl.Scenes.Gone)

        assertThat(underTest.contentDescription).isNull()
    }
}
