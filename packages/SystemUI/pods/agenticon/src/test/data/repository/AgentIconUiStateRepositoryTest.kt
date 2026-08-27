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

@file:Suppress("FunctionName")

package com.android.systemui.agenticon.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.shared.model.AvailableUi
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconUiStateRepositoryTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()
    private val underTest = AgentIconUiStateRepository()

    @Test
    fun initialState_availableUiIsNone() = kosmos.runTest {
        assertThat(underTest.availableUi.value).isEqualTo(AvailableUi.NONE)
    }

    @Test
    fun registerStatusBar_availableUiIsShortWhisper() = kosmos.runTest {
        underTest.registerSurface(AgentIconLocation.STATUS_BAR)

        assertThat(underTest.availableUi.value).isEqualTo(AvailableUi.SHORT_WHISPER)
    }

    @Test
    fun registerShade_availableUiIsIcon() = kosmos.runTest {
        underTest.registerSurface(AgentIconLocation.SHADE)

        assertThat(underTest.availableUi.value).isEqualTo(AvailableUi.ICON)
    }

    @Test
    fun registerLockScreen_availableUiIsIcon() = kosmos.runTest {
        underTest.registerSurface(AgentIconLocation.LOCK_SCREEN)

        assertThat(underTest.availableUi.value).isEqualTo(AvailableUi.ICON)
    }

    @Test
    fun multipleSurfaces_referenceCountingWorks() = kosmos.runTest {
        underTest.registerSurface(AgentIconLocation.STATUS_BAR)
        underTest.registerSurface(AgentIconLocation.SHADE)

        assertThat(underTest.availableUi.value).isEqualTo(AvailableUi.SHORT_WHISPER)

        // Unregister StatusBar: UI still active via Shade (ICON capability)
        underTest.unregisterSurface(AgentIconLocation.STATUS_BAR)

        assertThat(underTest.availableUi.value).isEqualTo(AvailableUi.ICON)

        // Unregister Shade: no UI active (NONE)
        underTest.unregisterSurface(AgentIconLocation.SHADE)

        assertThat(underTest.availableUi.value).isEqualTo(AvailableUi.NONE)
    }

    @Test
    fun duplicateRegistrations_requiresMatchingUnregistrations() = kosmos.runTest {
        underTest.registerSurface(AgentIconLocation.STATUS_BAR)
        underTest.registerSurface(AgentIconLocation.STATUS_BAR)

        underTest.unregisterSurface(AgentIconLocation.STATUS_BAR)
        // Still active because of second registration
        assertThat(underTest.availableUi.value).isEqualTo(AvailableUi.SHORT_WHISPER)

        underTest.unregisterSurface(AgentIconLocation.STATUS_BAR)
        // Now fully inactive
        assertThat(underTest.availableUi.value).isEqualTo(AvailableUi.NONE)
    }

    @Test
    fun unregisterNonRegisteredSurface_doesNotGoNegative() = kosmos.runTest {
        underTest.unregisterSurface(AgentIconLocation.STATUS_BAR)
        assertThat(underTest.availableUi.value).isEqualTo(AvailableUi.NONE)

        underTest.registerSurface(AgentIconLocation.STATUS_BAR)
        assertThat(underTest.availableUi.value).isEqualTo(AvailableUi.SHORT_WHISPER)

        underTest.unregisterSurface(AgentIconLocation.STATUS_BAR)
        assertThat(underTest.availableUi.value).isEqualTo(AvailableUi.NONE)
    }
}
