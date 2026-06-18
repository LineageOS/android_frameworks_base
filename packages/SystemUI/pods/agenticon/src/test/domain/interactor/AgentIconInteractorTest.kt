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
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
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

    private val package1DefaultIcon =
        UntrustedIconModel(
            Icon.createWithResource("android", android.R.drawable.ic_menu_add),
            "Default Icon 1",
            PACKAGE_ONE,
        )
    private val package1DefaultState by lazy {
        AgentDefaultStateModel(PACKAGE_ONE, package1DefaultIcon, fakeClickAction)
    }

    private val package1DefaultIconModified =
        UntrustedIconModel(
            Icon.createWithResource("android", android.R.drawable.ic_menu_delete),
            "Default Icon 1 Modified",
            PACKAGE_ONE,
        )
    private val package1DefaultStateModified by lazy {
        AgentDefaultStateModel(PACKAGE_ONE, package1DefaultIconModified, fakeClickAction)
    }

    val package2DefaultIcon =
        UntrustedIconModel(
            Icon.createWithResource("android", android.R.drawable.ic_menu_edit),
            "Default Icon 2",
            PACKAGE_TWO,
        )

    private val package2DefaultState by lazy {
        AgentDefaultStateModel(PACKAGE_TWO, package2DefaultIcon, fakeClickAction)
    }

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_flagOff_logsWtf() =
        kosmos.runTest {
            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val stateIcon = UntrustedIconModel(icon, "Add Icon", "test_package")
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            val update = AgentTaskUpdateModel(state = state, event = null)

            assertLogsWtf { runBlocking { underTest.setAgentTask(update) } }
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_butNoDefault_returnsError_doesNotUpdate() =
        kosmos.runTest {
            underTest.setDefaultAgentState(null)

            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val stateIcon = UntrustedIconModel(icon, "Add Icon", "test_package")
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            val update = AgentTaskUpdateModel(state = state, event = null)

            val rawOutcome = underTest.setAgentTask(update)
            assertThat(rawOutcome).isInstanceOf(SetAgentTaskResultModel.Error::class.java)

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
            assertThat(iconSceneRepository.icon).isNull()
            assertThat(iconSceneRepository.clickIntent).isNull()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_updatesStateRepositoryAndTransitionsScene() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)

            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val stateIcon = UntrustedIconModel(icon, "Add Icon", "test_package")
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            val update = AgentTaskUpdateModel(state = state, event = null)

            val rawOutcome = underTest.setAgentTask(update)
            assertThat(rawOutcome).isInstanceOf(SetAgentTaskResultModel.Outcome::class.java)
            val outcome = rawOutcome as SetAgentTaskResultModel.Outcome

            assertThat(iconSceneRepository.icon?.contentDescription).isEqualTo("Add Icon")
            assertThat(iconSceneRepository.clickIntent).isEqualTo(fakeClickAction)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

            assertThat(outcome.wasStateChanged).isTrue()
            assertThat(outcome.wasEventShown).isFalse()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_updatesEventRepositoryAndTransitionsScene() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)

            val event =
                AgentTaskEventModel("Event Text", background = null, clickAction = fakeClickAction)
            val update = AgentTaskUpdateModel(state = null, event = event)

            val rawOutcome = underTest.setAgentTask(update)
            assertThat(rawOutcome).isInstanceOf(SetAgentTaskResultModel.Outcome::class.java)
            val outcome = rawOutcome as SetAgentTaskResultModel.Outcome

            assertThat(whisperSceneRepository.text).isEqualTo("Event Text")
            assertThat(whisperSceneRepository.background).isNull()
            assertThat(whisperSceneRepository.clickIntent).isEqualTo(fakeClickAction)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Whisper)

            assertThat(outcome.wasStateChanged).isFalse()
            assertThat(outcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withWhisperBackground_updatesBackgroundRepository() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)

            val bgIcon = Icon.createWithResource(context, android.R.drawable.ic_menu_edit)
            val background = UntrustedIconModel(bgIcon, contentDescription = null, "test_package")
            val event =
                AgentTaskEventModel(
                    text = "Event Text",
                    background = background,
                    clickAction = fakeClickAction,
                )
            val update = AgentTaskUpdateModel(state = null, event = event)

            val rawOutcome = underTest.setAgentTask(update)
            assertThat(rawOutcome).isInstanceOf(SetAgentTaskResultModel.Outcome::class.java)
            val outcome = rawOutcome as SetAgentTaskResultModel.Outcome

            assertThat(whisperSceneRepository.background?.icon).isEqualTo(bgIcon)

            assertThat(outcome.wasStateChanged).isFalse()
            assertThat(outcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withBothStateAndEvent_transitionsToWhisper() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)

            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val stateIcon =
                UntrustedIconModel(
                    icon,
                    contentDescription = "Add Icon",
                    appPackageName = "test.package",
                )
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            val event =
                AgentTaskEventModel("Event Text", background = null, clickAction = fakeClickAction)
            val update = AgentTaskUpdateModel(state = state, event = event)

            val rawOutcome = underTest.setAgentTask(update)
            assertThat(rawOutcome).isInstanceOf(SetAgentTaskResultModel.Outcome::class.java)
            val outcome = rawOutcome as SetAgentTaskResultModel.Outcome
            runCurrent()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Whisper)

            assertThat(outcome.wasStateChanged).isTrue()
            assertThat(outcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun clearAgentTask_resetsRepositoriesAndTransitionsBackToDefaultIcon() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)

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
            assertThat(iconSceneRepository.icon).isEqualTo(stateIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

            underTest.clearAgentTask()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskWithWhisper_returnsToIconSceneAfter5Seconds() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)

            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
            val stateIcon =
                UntrustedIconModel(
                    icon,
                    contentDescription = "Add Icon",
                    appPackageName = "test.package",
                )
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            val event =
                AgentTaskEventModel("Event Text", background = null, clickAction = fakeClickAction)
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

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_flagOff_logsWtf() =
        kosmos.runTest {
            assertLogsWtf { runBlocking { underTest.setDefaultAgentState(package1DefaultState) } }
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_fromNullToNonNull_initializesWithDefaultState() =
        kosmos.runTest {
            assertThat(agentIconRepository.defaultState).isNull()
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)

            underTest.setDefaultAgentState(package1DefaultState)
            runCurrent()

            assertThat(agentIconRepository.defaultState).isEqualTo(package1DefaultState)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_toNull_clearsStateAndTransitionsToGone() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)
            runCurrent()
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

            underTest.setDefaultAgentState(null)
            runCurrent()

            assertThat(agentIconRepository.defaultState).isNull()
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
            assertThat(iconSceneRepository.icon).isNull()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_toNull_whenShowingOnDemandTaskState_clearsAllAndTransitionsToGone() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)
            runCurrent()

            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
            val stateIcon = UntrustedIconModel(icon, "On Demand", "package.one")
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
            runCurrent()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(stateIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

            // WHEN the default state disappears
            underTest.setDefaultAgentState(null)
            runCurrent()

            // THEN we no longer show the on-demand icon OR the old default icon
            assertThat(agentIconRepository.defaultState).isNull()
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
            assertThat(iconSceneRepository.icon).isNull()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_toNull_whenShowingOnDemandTaskEvent_clearsAllAndTransitionsToGone() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)
            runCurrent()

            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
            val stateIcon = UntrustedIconModel(icon, "On Demand", "package.one")
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            underTest.setAgentTask(
                AgentTaskUpdateModel(
                    state = state,
                    event =
                        AgentTaskEventModel(
                            text = "On-demand task",
                            background = null,
                            clickAction = fakeClickAction,
                        ),
                )
            )
            runCurrent()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Whisper)
            assertThat(whisperSceneRepository.text).isEqualTo("On-demand task")
            assertThat(iconSceneRepository.icon).isEqualTo(stateIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

            // WHEN the default state disappears
            underTest.setDefaultAgentState(null)
            runCurrent()

            // THEN we no longer show the on-demand whisper
            assertThat(agentIconRepository.defaultState).isNull()
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
            assertThat(whisperSceneRepository.text).isNull()
            assertThat(iconSceneRepository.icon).isNull()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_agentPackageChanged_clearsOnDemandAndShowsNewDefault() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)
            runCurrent()

            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
            val stateIcon = UntrustedIconModel(icon, "On Demand 1", PACKAGE_ONE)
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
            runCurrent()
            assertThat(iconSceneRepository.icon).isEqualTo(stateIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

            // WHEN the default agent changes to a different package
            val defaultState = package2DefaultState
            underTest.setDefaultAgentState(defaultState)
            runCurrent()

            // THEN the on-demand icon is gone, and is replaced by the new default icon
            assertThat(agentIconRepository.defaultState).isEqualTo(defaultState)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package2DefaultIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_sameAgentPackageButIconChanged_wasShowingDefault_updatesIcon() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)
            runCurrent()
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)

            underTest.setDefaultAgentState(package1DefaultStateModified)
            runCurrent()

            assertThat(agentIconRepository.defaultState).isEqualTo(package1DefaultStateModified)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIconModified)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_sameAgentPackageButIconChanged_wasShowingOnDemand_stillShowsOnDemandIcon() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)
            runCurrent()

            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
            val stateIcon = UntrustedIconModel(icon, "On Demand 1", "package.one")
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
            runCurrent()
            assertThat(iconSceneRepository.icon).isEqualTo(stateIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

            // WHEN the default state icon changes but we have an on-demand icon
            underTest.setDefaultAgentState(package1DefaultStateModified)
            runCurrent()

            // THEN the default state is updated
            assertThat(agentIconRepository.defaultState).isEqualTo(package1DefaultStateModified)
            // BUT the actual icon showing is still the on-demand icon
            assertThat(iconSceneRepository.icon).isEqualTo(stateIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()
        }

    companion object {
        private const val PACKAGE_ONE = "package.one"
        private const val PACKAGE_TWO = "package.two"
    }
}
