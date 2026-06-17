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

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.log.assertLogsWtf
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { realAgentIconInteractor }

    private val fakeClickAction by lazy {
        PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
    }

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_flagOff_doesNotUpdate() =
        kosmos.runTest {
            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val stateIcon = UntrustedIconModel(icon, "Add Icon", "test_package")
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            val update = AgentTaskUpdateModel(state = state, event = null)

            assertLogsWtf { runBlocking { underTest.setAgentTask(update) } }
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_updatesStateRepositoryAndTransitionsScene() =
        kosmos.runTest {
            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val stateIcon = UntrustedIconModel(icon, "Add Icon", "test_package")
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            val update = AgentTaskUpdateModel(state = state, event = null)

            val outcome = underTest.setAgentTask(update)

            assertThat(kosmos.iconSceneRepository.icon?.contentDescription).isEqualTo("Add Icon")
            assertThat(kosmos.iconSceneRepository.clickIntent).isEqualTo(fakeClickAction)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

            assertThat(outcome.wasStateChanged).isTrue()
            assertThat(outcome.wasEventShown).isFalse()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_updatesEventRepositoryAndTransitionsScene() =
        kosmos.runTest {
            val event = AgentTaskEventModel("Event Text", background = null, fakeClickAction)
            val update = AgentTaskUpdateModel(state = null, event = event)

            val outcome = underTest.setAgentTask(update)

            assertThat(kosmos.whisperSceneRepository.text).isEqualTo("Event Text")
            assertThat(kosmos.whisperSceneRepository.background).isNull()
            assertThat(kosmos.whisperSceneRepository.clickIntent).isEqualTo(fakeClickAction)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Whisper)

            assertThat(outcome.wasStateChanged).isFalse()
            assertThat(outcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withWhisperBackground_updatesBackgroundRepository() =
        kosmos.runTest {
            val bgIcon = Icon.createWithResource(context, android.R.drawable.ic_menu_edit)
            val background = UntrustedIconModel(bgIcon, contentDescription = null, "test_package")
            val event =
                AgentTaskEventModel(
                    text = "Event Text",
                    background = background,
                    clickAction = fakeClickAction,
                )
            val update = AgentTaskUpdateModel(state = null, event = event)

            val outcome = underTest.setAgentTask(update)

            assertThat(kosmos.whisperSceneRepository.background?.icon).isEqualTo(bgIcon)

            assertThat(outcome.wasStateChanged).isFalse()
            assertThat(outcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withBothStateAndEvent_transitionsToWhisper() =
        kosmos.runTest {
            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val stateIcon =
                UntrustedIconModel(
                    icon,
                    contentDescription = "Add Icon",
                    appPackageName = "test.package",
                )
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            val event = AgentTaskEventModel("Event Text", background = null, fakeClickAction)
            val update = AgentTaskUpdateModel(state = state, event = event)

            val outcome = underTest.setAgentTask(update)
            runCurrent()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Whisper)

            assertThat(outcome.wasStateChanged).isTrue()
            assertThat(outcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun clearAgentTask_resetsRepositoriesAndTransitionsSceneToGone() =
        kosmos.runTest {
            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val stateIcon =
                UntrustedIconModel(
                    icon,
                    contentDescription = "Add Icon",
                    appPackageName = "test.package",
                )
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            val update = AgentTaskUpdateModel(state = state, event = null)

            underTest.setAgentTask(update)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

            underTest.clearAgentTask()

            assertThat(kosmos.iconSceneRepository.icon).isNull()
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskWithWhisper_returnsToIconSceneAfter5Seconds() =
        kosmos.runTest {
            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val stateIcon =
                UntrustedIconModel(
                    icon,
                    contentDescription = "Add Icon",
                    appPackageName = "test.package",
                )
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            val event = AgentTaskEventModel("Event Text", background = null, fakeClickAction)
            val update = AgentTaskUpdateModel(state = state, event = event)

            underTest.setAgentTask(update)
            runCurrent()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Whisper)

            advanceTimeBy(4.seconds)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Whisper)

            advanceTimeBy(1.seconds)
            runCurrent()
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        }
}
