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

package com.android.systemui.agenticon.domain.interactor

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.data.repository.agentIconDemoCommandRepository
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentIconModel
import com.android.systemui.demomode.domain.interactor.fakeDemoModeInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.statusbar.commandline.executeShellCommand
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { realAgentIconInteractor }

    @Before
    fun setUp() {
        kosmos.agentIconDemoCommandRepository.start()
    }

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconState_flagDisabled_isGone() =
        kosmos.runTest {
            fakeDemoModeInteractor.isInDemoMode = true
            executeShellCommand(arrayOf("agenticon", "--icon", "cake"))

            assertThat(underTest.agentIconState).isEqualTo(AgentIconModel.Gone)
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconState_flagEnabled_demoModeDisabled_isGone() =
        kosmos.runTest {
            fakeDemoModeInteractor.isInDemoMode = false
            executeShellCommand(arrayOf("agenticon", "--icon", "cake"))

            assertThat(underTest.agentIconState).isEqualTo(AgentIconModel.Gone)
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconState_flagEnabled_demoModeEnabled_matchesDemoState() =
        kosmos.runTest {
            fakeDemoModeInteractor.isInDemoMode = true
            executeShellCommand(arrayOf("agenticon", "--icon", "cake"))

            assertThat(underTest.agentIconState).isInstanceOf(AgentIconModel.IconOnly::class.java)
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun agentIconState_demoModeTurnedOff_backToOriginalState() =
        kosmos.runTest {
            fakeDemoModeInteractor.isInDemoMode = true
            executeShellCommand(arrayOf("agenticon", "--icon", "cake"))
            assertThat(underTest.agentIconState).isInstanceOf(AgentIconModel.IconOnly::class.java)

            fakeDemoModeInteractor.isInDemoMode = false

            assertThat(underTest.agentIconState).isEqualTo(AgentIconModel.Gone)
        }
}
