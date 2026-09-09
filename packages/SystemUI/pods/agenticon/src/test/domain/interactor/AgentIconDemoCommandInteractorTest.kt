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

import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.data.repository.iconSceneRepository
import com.android.systemui.agenticon.data.repository.setAgentIconSupported
import com.android.systemui.agenticon.data.repository.shortWhisperSceneRepository
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.AppEgressModel
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.res.R
import com.android.systemui.statusbar.commandline.executeShellCommand
import com.android.systemui.statusbar.commandline.isCommandRegistered
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconDemoCommandInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmosNew().apply { setAgentIconSupported(true) }

    private val Kosmos.underTest by Kosmos.Fixture { agentIconDemoCommandInteractor }

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun start_flagDisabled_doesNotRegisterCommand() = kosmos.runTest {
        underTest.start()

        assertThat(isCommandRegistered(AgentIconCommand.NAME)).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun start_flagEnabled_registersCommand() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()

        assertThat(isCommandRegistered(AgentIconCommand.NAME)).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun start_flagEnabled_featureDisabled_doesNotRegisterCommand() = kosmos.runTest {
        setAgentIconSupported(false)
        enableAgentIconSetting()
        underTest.start()

        assertThat(isCommandRegistered(AgentIconCommand.NAME)).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_textParam_setsWhisperState() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        executeShellCommand(arrayOf(AgentIconCommand.NAME, "--text", "Hello"))

        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Hello")
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_iconCake_setsIconState() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        executeShellCommand(arrayOf(AgentIconCommand.NAME, "--icon", "cake"))

        assertThat(iconSceneRepository.icon?.icon?.resId).isEqualTo(R.drawable.ic_cake)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_unknownIcon_keepsDefaultState() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        executeShellCommand(arrayOf(AgentIconCommand.NAME, "--icon", "unknown"))

        assertThat(iconSceneRepository.icon).isEqualTo(defaultAgentIcon)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_noArgs_keepsDefaultState() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        executeShellCommand(arrayOf(AgentIconCommand.NAME))

        assertThat(iconSceneRepository.icon).isEqualTo(defaultAgentIcon)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_clearParam_goesBackToDefaultState() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        executeShellCommand(arrayOf(AgentIconCommand.NAME, "--text", "Hello", "--icon", "cake"))
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Hello")

        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration)
        runCurrent()
        assertThat(iconSceneRepository.icon?.icon?.resId).isEqualTo(R.drawable.ic_cake)

        executeShellCommand(arrayOf(AgentIconCommand.NAME, "-c"))
        runCurrent()

        assertThat(iconSceneRepository.icon).isEqualTo(defaultAgentIcon)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_bothParams_updatesBothStateAndEvent() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        executeShellCommand(arrayOf(AgentIconCommand.NAME, "--text", "Hello", "--icon", "cake"))

        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Hello")

        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration)
        runCurrent()

        assertThat(iconSceneRepository.icon?.icon?.resId).isEqualTo(R.drawable.ic_cake)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_customBackground_setsScreenRecordBackground() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        executeShellCommand(arrayOf(AgentIconCommand.NAME, "--text", "Hello", "-b", "true"))

        assertThat(shortWhisperSceneRepository.background?.icon?.resId)
            .isEqualTo(R.drawable.ic_screen_record_background)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_animatedBackground_setsAnimatedBackground() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        executeShellCommand(arrayOf(AgentIconCommand.NAME, "--text", "Hello", "-a", "true"))

        assertThat(shortWhisperSceneRepository.background?.icon?.resId)
            .isEqualTo(R.drawable.ic_pill_animated_background)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_bothBackgroundFlags_customBackgroundTakesPrecedence() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        executeShellCommand(
            arrayOf(AgentIconCommand.NAME, "--text", "Hello", "-b", "true", "-a", "true")
        )

        assertThat(shortWhisperSceneRepository.background?.icon?.resId)
            .isEqualTo(R.drawable.ic_screen_record_background)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_iconLoading_setsLoadingState() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        executeShellCommand(arrayOf(AgentIconCommand.NAME, "--icon", "loading"))

        assertThat(iconSceneRepository.icon?.icon?.resId)
            .isEqualTo(R.drawable.ic_agent_task_loading)
        assertThat(iconSceneRepository.shouldLoopAnimation).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_iconLoadingWithLoop_setsLoadingStateWithLoop() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        executeShellCommand(arrayOf(AgentIconCommand.NAME, "--icon", "loading", "--loop", "true"))

        assertThat(iconSceneRepository.icon?.icon?.resId)
            .isEqualTo(R.drawable.ic_agent_task_loading)
        assertThat(iconSceneRepository.shouldLoopAnimation).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun egress_nullPackage_nullUser() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()

        executeShellCommand(arrayOf(AgentIconCommand.NAME, "--egress"))

        assertThat(agentEgressInteractor.egress)
            .isEqualTo(AppEgressModel.Egress(null, UserHandle.USER_NULL))
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_textParam_contextual_setsContextualWhisperState() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        executeShellCommand(arrayOf(AgentIconCommand.NAME, "--text", "Hello", "--contextual"))

        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Hello")
        assertThat(shortWhisperSceneRepository.isShowingTaskWhisper).isFalse()
        assertThat(shortWhisperSceneRepository.instanceId).isNotNull()
    }
}
