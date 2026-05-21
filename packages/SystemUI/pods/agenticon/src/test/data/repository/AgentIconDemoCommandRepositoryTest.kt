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

package com.android.systemui.agenticon.data.repository

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentIconModel
import com.android.systemui.kosmos.Kosmos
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
class AgentIconDemoCommandRepositoryTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { agentIconDemoCommandRepository }

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun start_flagDisabled_doesNotRegisterCommand() =
        kosmos.runTest {
            underTest.start()

            assertThat(isCommandRegistered(AgentIconCommand.NAME)).isFalse()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun start_flagEnabled_registersCommand() =
        kosmos.runTest {
            underTest.start()

            assertThat(isCommandRegistered(AgentIconCommand.NAME)).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_textParam_setsWhisperTextState() =
        kosmos.runTest {
            underTest.start()

            executeShellCommand(arrayOf(AgentIconCommand.NAME, "--text", "Hello"))

            val state = underTest.demoAgentIconState
            assertThat(state).isInstanceOf(AgentIconModel.WhisperText::class.java)
            assertThat((state as AgentIconModel.WhisperText).text).isEqualTo("Hello")
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_iconCake_setsIconOnlyState() =
        kosmos.runTest {
            underTest.start()

            executeShellCommand(arrayOf(AgentIconCommand.NAME, "--icon", "cake"))

            val state = underTest.demoAgentIconState
            assertThat(state).isInstanceOf(AgentIconModel.IconOnly::class.java)
            assertThat((state as AgentIconModel.IconOnly).icon.icon.resId)
                .isEqualTo(R.drawable.ic_cake)
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_unknownIcon_setsGoneState() =
        kosmos.runTest {
            underTest.start()

            executeShellCommand(arrayOf(AgentIconCommand.NAME, "--icon", "unknown"))

            assertThat(underTest.demoAgentIconState).isEqualTo(AgentIconModel.Gone)
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_noArgs_setsGoneState() =
        kosmos.runTest {
            underTest.start()

            executeShellCommand(arrayOf(AgentIconCommand.NAME))

            assertThat(underTest.demoAgentIconState).isEqualTo(AgentIconModel.Gone)
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun execute_bothParams_textTakesPrecedence() =
        kosmos.runTest {
            underTest.start()

            executeShellCommand(arrayOf(AgentIconCommand.NAME, "--text", "Hello", "--icon", "cake"))

            val state = underTest.demoAgentIconState
            assertThat(state).isInstanceOf(AgentIconModel.WhisperText::class.java)
            assertThat((state as AgentIconModel.WhisperText).text).isEqualTo("Hello")
        }
}
