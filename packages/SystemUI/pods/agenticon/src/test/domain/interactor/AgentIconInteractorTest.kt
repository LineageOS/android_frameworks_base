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
import com.android.systemui.agenticon.data.repository.agentIconRepository
import com.android.systemui.agenticon.data.repository.iconSceneRepository
import com.android.systemui.agenticon.data.repository.shortWhisperSceneRepository
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.log.assertLogsWtf
import com.android.systemui.testKosmosNew
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconInteractorTest : SysuiTestCase() {
    private val kosmos =
        testKosmosNew().apply {
            // Make clickable by default
            setAgentIconClickable(true)
        }

    private val Kosmos.underTest by Kosmos.Fixture { realAgentIconInteractor }

    private val Kosmos.currentUserId: Int
        get() = selectedUserInteractor.getSelectedUserId()

    private val addIcon by lazy {
        UntrustedIconModel(
            Icon.createWithResource(context, android.R.drawable.ic_menu_add),
            "Add Icon",
            "test_package",
        )
    }

    private val editIcon by lazy {
        UntrustedIconModel(
            Icon.createWithResource(context, android.R.drawable.ic_menu_edit),
            "Edit Icon",
            "test_package",
        )
    }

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
        AgentDefaultStateModel(
            PACKAGE_ONE,
            kosmos.currentUserId,
            package1DefaultIcon,
            fakeClickAction,
        )
    }

    private val package1DefaultIconModified =
        UntrustedIconModel(
            Icon.createWithResource("android", android.R.drawable.ic_menu_delete),
            "Default Icon 1 Modified",
            PACKAGE_ONE,
        )
    private val package1DefaultStateModified by lazy {
        AgentDefaultStateModel(
            PACKAGE_ONE,
            kosmos.currentUserId,
            package1DefaultIconModified,
            fakeClickAction,
        )
    }

    private val package2DefaultIcon =
        UntrustedIconModel(
            Icon.createWithResource("android", android.R.drawable.ic_menu_edit),
            "Default Icon 2",
            PACKAGE_TWO,
        )

    private val package2DefaultState by lazy {
        AgentDefaultStateModel(
            PACKAGE_TWO,
            kosmos.currentUserId,
            package2DefaultIcon,
            fakeClickAction,
        )
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_settingDisabled_returnsError() = kosmos.runTest {
        disableAgentIconSetting()
        val state = AgentTaskStateModel(addIcon, fakeClickAction)
        val update = AgentTaskUpdateModel(state = state, event = null)

        val result = underTest.setAgentTask(update)

        assertThat(result).isInstanceOf(SetAgentTaskResultModel.Error::class.java)
        with(result as SetAgentTaskResultModel.Error) {
            assertThat(result.error).contains("SecureSettings.STATUS_BAR_AGENT_ICON_ENABLED")
        }
    }

    /** Regression test for b/542190284. */
    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun receivesSettingEnabledFirst_thenDefaultState_showsDefaultState() = kosmos.runTest {
        // WHEN the setting is enabled but the default state is off
        enableAgentIconSetting()
        underTest.setDefaultAgentState(null)

        // THEN nothing is shown yet
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)

        // WHEN the default state is received
        underTest.setDefaultAgentState(package1DefaultState)

        // THEN we show it
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(agentIconRepository.defaultState).isEqualTo(package1DefaultState)
        assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
    }

    /** Regression test for b/542190284. */
    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun receivesDefaultStateFirst_thenSettingEnabled_showsDefaultState() = kosmos.runTest {
        // WHEN the default state is received while the setting is off
        disableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        // THEN nothing is shown yet
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)

        // WHEN the setting gets enabled
        enableAgentIconSetting()

        // THEN we show the default icon we received earlier
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(agentIconRepository.defaultState).isEqualTo(package1DefaultState)
        assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
    }

    /** Regression test for b/542190284. */
    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun settingDisabled_thenDefaultIconChanges_thenSettingEnabled_usesNewIcon() = kosmos.runTest {
        underTest.setDefaultAgentState(package1DefaultState)
        disableAgentIconSetting()
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)

        // WHEN default icon changes
        underTest.setDefaultAgentState(package1DefaultStateModified)

        // THEN we're still in Gone because the setting is still off
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)

        // WHEN the setting is re-enabled
        enableAgentIconSetting()

        // THEN we switch to the Icon scene
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

        // THEN we have the new icon
        assertThat(agentIconRepository.defaultState).isEqualTo(package1DefaultStateModified)
        assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIconModified)
        assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
    }

    /** Regression test for b/542190284. */
    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun settingDisabled_thenCurrentAssistantChanges_thenSettingEnabled_usesIconFromNewAssistant() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)
            disableAgentIconSetting()
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)

            // WHEN current assistant changes
            underTest.setDefaultAgentState(package2DefaultState)

            // THEN we're still in Gone because the setting is still off
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)

            // WHEN the setting is re-enabled
            enableAgentIconSetting()

            // THEN we switch to the Icon scene
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

            // THEN we have the icon from the new assistant package
            assertThat(agentIconRepository.defaultState).isEqualTo(package2DefaultState)
            assertThat(iconSceneRepository.icon).isEqualTo(package2DefaultIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
        }

    /** Regression test for b/542190284. */
    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun settingDisabled_thenCurrentAssistantChangesAndDoesNotSupportAgentIcon_thenSettingEnabled_stillHidesIcon() =
        kosmos.runTest {
            underTest.setDefaultAgentState(package1DefaultState)
            disableAgentIconSetting()
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)

            // WHEN current assistant changes and doesn't support agent icon
            underTest.setDefaultAgentState(null)

            // THEN we're still in Gone because the setting is still off
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)

            // WHEN the setting is re-enabled
            enableAgentIconSetting()

            // THEN we're still in Gone
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
        }

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_flagOff_logsWtf() = kosmos.runTest {
        val state = AgentTaskStateModel(addIcon, fakeClickAction)
        val update = AgentTaskUpdateModel(state = state, event = null)

        assertLogsWtf { runBlocking { underTest.setAgentTask(update) } }
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_butNoDefault_returnsError_doesNotUpdate() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(null)

        val state = AgentTaskStateModel(addIcon, fakeClickAction)
        val update = AgentTaskUpdateModel(state = state, event = null)

        val result = underTest.setAgentTask(update)
        assertThat(result).isInstanceOf(SetAgentTaskResultModel.Error::class.java)

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
        assertThat(iconSceneRepository.icon).isNull()
        assertThat(iconSceneRepository.clickIntent).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_updatesStateRepositoryAndTransitionsScene() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val state = AgentTaskStateModel(addIcon, fakeClickAction)
        val update = AgentTaskUpdateModel(state = state, event = null)

        val result = underTest.setAgentTask(update)
        assertThat(result).isInstanceOf(SetAgentTaskResultModel.Outcome::class.java)
        val outcome = result as SetAgentTaskResultModel.Outcome

        assertThat(iconSceneRepository.icon?.contentDescription).isEqualTo("Add Icon")
        assertThat(iconSceneRepository.clickIntent).isEqualTo(fakeClickAction)
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

        assertThat(outcome.wasStateChanged).isTrue()
        assertThat(outcome.wasEventShown).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun hasTaskState_setAgentTaskNull_resetsToDefaultIcon() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        // First set to non-default state
        val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
        val stateIcon = UntrustedIconModel(icon, "Add Icon", "test_package")
        val state = AgentTaskStateModel(stateIcon, fakeClickAction)
        val update = AgentTaskUpdateModel(state = state, event = null)
        underTest.setAgentTask(update)

        // WHEN a null update is sent
        val outcome = underTest.setAgentTask(null)

        // THEN the icon goes back to the default icon state
        assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
        assertThat(iconSceneRepository.clickIntent).isEqualTo(package1DefaultState.clickAction)
        assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
        assertThat(outcome).isInstanceOf(SetAgentTaskResultModel.Outcome::class.java)
        outcome as SetAgentTaskResultModel.Outcome
        assertThat(outcome.wasStateChanged).isTrue()
        assertThat(outcome.wasEventShown).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun hasShortTaskWhisper_setAgentTaskNull_resetsToDefaultIcon() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val event =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event Text"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )
        val update = AgentTaskUpdateModel(state = null, event = event)

        val eventUpdateDeferred = testScope.async { underTest.setAgentTask(update) }
        runCurrent()

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

        // WHEN a null update is sent
        val clearUpdateOutcome = underTest.setAgentTask(null)

        // THEN the event update is completed because it was superseded, and the cancellation
        // indicates that it was shown
        assertThat(eventUpdateDeferred.isCompleted).isTrue()
        val firstResult = eventUpdateDeferred.await() as SetAgentTaskResultModel.Outcome
        assertThat(firstResult.wasStateChanged).isFalse()
        assertThat(firstResult.wasEventShown).isTrue()

        // THEN the whisper is hidden
        assertThat(shortWhisperSceneRepository.mainContent).isNull()

        // THEN the default icon state is shown
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isTrue()

        // THEN the clear update gets its outcome
        assertThat(clearUpdateOutcome).isInstanceOf(SetAgentTaskResultModel.Outcome::class.java)
        clearUpdateOutcome as SetAgentTaskResultModel.Outcome
        assertThat(clearUpdateOutcome.wasStateChanged).isFalse()
        assertThat(clearUpdateOutcome.wasEventShown).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun hasStateAndEvent_setAgentTaskNull_resetsToDefaultIcon() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val state = AgentTaskStateModel(icon = addIcon, clickAction = fakeClickAction)
        val event =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event Text"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )
        val update = AgentTaskUpdateModel(state = state, event = event)

        val stateAndEventUpdateDeferred = testScope.async { underTest.setAgentTask(update) }
        runCurrent()

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

        // WHEN a null update is sent
        val clearUpdateOutcome = underTest.setAgentTask(null)

        // THEN the state & event update is completed because it was superseded, and the
        // cancellation indicates that ONLY the event was shown
        assertThat(stateAndEventUpdateDeferred.isCompleted).isTrue()
        val firstResult = stateAndEventUpdateDeferred.await() as SetAgentTaskResultModel.Outcome
        assertThat(firstResult.wasStateChanged).isFalse()
        assertThat(firstResult.wasEventShown).isTrue()

        // THEN the whisper is hidden
        assertThat(shortWhisperSceneRepository.mainContent).isNull()

        // THEN the DEFAULT icon state is shown (not custom task state)
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isTrue()

        // THEN the clear update gets its outcome
        assertThat(clearUpdateOutcome).isInstanceOf(SetAgentTaskResultModel.Outcome::class.java)
        clearUpdateOutcome as SetAgentTaskResultModel.Outcome
        assertThat(clearUpdateOutcome.wasStateChanged).isFalse()
        assertThat(clearUpdateOutcome.wasEventShown).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun hasContextualEvent_setAgentTaskNull_keepsContextualEvent_thenGoesBackToDefaultIcon() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            // Set a custom task state
            val state = AgentTaskStateModel(icon = addIcon, clickAction = fakeClickAction)
            underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
            val attributionCallback = {}

            // Set a contextual event
            val event =
                AgentContextualEventModel(
                    mainContent = EventMainContentModel(text = "Contextual Event Text"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                    attributionCallback = attributionCallback,
                )

            val eventUpdateDeferred = testScope.async { underTest.publishContextualEvent(event) }
            runCurrent()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isEqualTo("Contextual Event Text")
            assertThat(shortWhisperSceneRepository.attributionCallback)
                .isSameInstanceAs(attributionCallback)
            assertThat(eventUpdateDeferred.isCompleted).isFalse()

            // WHEN a null task update is sent
            underTest.setAgentTask(null)

            // THEN the contextual event continues to show
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isEqualTo("Contextual Event Text")

            // WHEN the contextual event times out
            advanceTimeBy(AgentIconInteractor.CONTEXTUAL_WHISPER_DURATION)
            runCurrent()

            // THEN the DEFAULT icon state is shown (not custom task state)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()

            // THEN the contextual event outcome is completed
            assertThat(eventUpdateDeferred.isCompleted).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_updatesEventRepositoryAndTransitionsScene() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val leadingIcon = addIcon
        val trailingIcon = editIcon
        val mainContent =
            EventMainContentModel(
                text = "Event Text",
                leadingIcons = listOf(addIcon),
                trailingIcons = listOf(editIcon),
            )
        val event =
            AgentTaskEventModel(
                mainContent = mainContent,
                background = null,
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
                contentDescription = "content description",
            )
        val update = AgentTaskUpdateModel(state = null, event = event)

        val deferredResult = testScope.async { underTest.setAgentTask(update) }
        runCurrent()

        assertThat(deferredResult.isCompleted).isFalse()

        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")
        assertThat(shortWhisperSceneRepository.mainContent?.leadingIcons)
            .containsExactly(leadingIcon)
        assertThat(shortWhisperSceneRepository.mainContent?.trailingIcons)
            .containsExactly(trailingIcon)
        assertThat(shortWhisperSceneRepository.background).isNull()
        assertThat(shortWhisperSceneRepository.clickAction)
            .isEqualTo(EventClickAction.PendingIntent(fakeClickAction))
        assertThat(shortWhisperSceneRepository.contentDescription).isEqualTo("content description")
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.attributionCallback).isNull()

        advanceTimeBy(AgentIconInteractor.TASK_WHISPER_DURATION)
        runCurrent()

        assertThat(deferredResult.isCompleted).isTrue()
        val result = deferredResult.await()
        assertThat(result).isInstanceOf(SetAgentTaskResultModel.Outcome::class.java)
        val outcome = result as SetAgentTaskResultModel.Outcome
        assertThat(outcome.wasStateChanged).isFalse()
        assertThat(outcome.wasEventShown).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withWhisperBackground_updatesBackgroundRepository() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val bgIcon = Icon.createWithResource(context, android.R.drawable.ic_menu_edit)
        val background = UntrustedIconModel(bgIcon, contentDescription = null, "test_package")
        val event =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event Text"),
                background = background,
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )
        val update = AgentTaskUpdateModel(state = null, event = event)

        underTest.setAgentTask(update)
        runCurrent()

        assertThat(shortWhisperSceneRepository.background?.icon).isEqualTo(bgIcon)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withBothStateAndEvent_transitionsToWhisperFirst_thenState() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val state = AgentTaskStateModel(addIcon, fakeClickAction)
        val event =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event Text"),
                background = null,
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )

        // WHEN there's both a state & event in the same update
        val update = AgentTaskUpdateModel(state = state, event = event)
        val deferredResult = testScope.async { underTest.setAgentTask(update) }
        runCurrent()

        // THEN the whisper shows and the state is not shown yet
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

        // THEN the result hasn't been returned yet
        assertThat(deferredResult.isCompleted).isFalse()

        // WHEN the whisper has expired
        advanceTimeBy(AgentIconInteractor.TASK_WHISPER_DURATION)
        runCurrent()

        // THEN the whisper hides and the state is shown
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(addIcon)

        // THEN the result is returned only after the new state icon is shown, with both event
        // shown & state changed set to true.
        assertThat(deferredResult.isCompleted).isTrue()
        val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
        assertThat(outcome.wasStateChanged).isTrue()
        assertThat(outcome.wasEventShown).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun clearAgentTask_resetsRepositoriesAndTransitionsBackToDefaultIcon() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val state = AgentTaskStateModel(addIcon, fakeClickAction)
        val update = AgentTaskUpdateModel(state = state, event = null)

        underTest.setAgentTask(update)
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(addIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

        underTest.clearAllCustomAgentState(reason = "Test invocation")

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskWithWhisper_returnsToIconSceneAfter5Seconds() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val state = AgentTaskStateModel(addIcon, fakeClickAction)
        val event =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event Text"),
                background = null,
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )
        val update = AgentTaskUpdateModel(state = state, event = event)

        val deferredResult = testScope.async { underTest.setAgentTask(update) }
        runCurrent()

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(deferredResult.isCompleted).isFalse()

        advanceTimeBy(AgentIconInteractor.TASK_WHISPER_DURATION - 1.seconds)
        runCurrent()
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(deferredResult.isCompleted).isFalse()

        advanceTimeBy(1.seconds)
        runCurrent()
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

        assertThat(deferredResult.isCompleted).isTrue()
        val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
        assertThat(outcome.wasEventShown).isTrue()
        assertThat(outcome.wasStateChanged).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskWithWhisper_newWhisperBeforeOldWhisperDisappears_showsNewWhisper() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val update = AgentTaskUpdateModel(event = event, state = null)

            val firstDeferred = testScope.async { underTest.setAgentTask(update) }
            runCurrent()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")
            assertThat(firstDeferred.isCompleted).isFalse()

            advanceTimeBy(AgentIconInteractor.TASK_WHISPER_DURATION - 1.seconds)
            runCurrent()

            // WHEN a new whisper appears before the old one disappears
            val newEvent =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text #2"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val newUpdate = AgentTaskUpdateModel(event = newEvent, state = null)
            val secondDeferred = testScope.async { underTest.setAgentTask(newUpdate) }
            runCurrent()

            // THEN the first result is completed because it was superseded, and the cancellation
            // indicates that it was shown
            assertThat(firstDeferred.isCompleted).isTrue()
            val firstResult = firstDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(firstResult.wasStateChanged).isFalse()
            assertThat(firstResult.wasEventShown).isTrue()

            // THEN the new whisper is immediately shown
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text #2")

            // THEN the new whisper result isn't completed yet
            assertThat(secondDeferred.isCompleted).isFalse()

            // WHEN the old whisper would've expired
            advanceTimeBy(2.seconds)
            runCurrent()

            // THEN we're still showing the new whisper
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text #2")
            assertThat(secondDeferred.isCompleted).isFalse()

            // WHEN the new whisper has shown for 5 seconds (2 seconds + 3 seconds)
            advanceTimeBy(AgentIconInteractor.TASK_WHISPER_DURATION - 2.seconds)
            runCurrent()

            // THEN we finally go back to the icon scene
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultState.icon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()

            // THEN the second result is completed
            assertThat(secondDeferred.isCompleted).isTrue()
            val secondResult = secondDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(secondResult.wasStateChanged).isFalse()
            assertThat(secondResult.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    @Ignore("b/521089999")
    fun setAgentTaskWithWhisper_newStateBeforeWhisperDisappears_staysOnWhisper_andGoesToNewStateAfter() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val state = AgentTaskStateModel(addIcon, fakeClickAction)
            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val update = AgentTaskUpdateModel(state = state, event = event)

            val firstDeferred = testScope.async { underTest.setAgentTask(update) }
            runCurrent()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

            advanceTimeBy(AgentIconInteractor.TASK_WHISPER_DURATION - 1.seconds)
            runCurrent()

            // WHEN a new state is sent before the whisper finishes showing
            val updatedState = AgentTaskStateModel(editIcon, fakeClickAction)
            val secondDeferred = testScope.async {
                underTest.setAgentTask(AgentTaskUpdateModel(state = updatedState, event = null))
            }
            runCurrent()

            // THEN the state call doesn't complete yet because an event is showing
            assertThat(secondDeferred.isCompleted).isFalse()

            // THEN the whisper continues to show
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            // WHEN the whisper expires
            advanceTimeBy(1.seconds)
            runCurrent()

            // THEN the icon is shown, and it's the updated one
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)

            // THEN the whisper result is completed
            assertThat(firstDeferred.isCompleted).isTrue()
            val firstResult = firstDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(firstResult.wasStateChanged).isFalse()
            assertThat(firstResult.wasEventShown).isTrue()

            // THEN the new state result is also completed
            assertThat(secondDeferred.isCompleted).isTrue()
            val secondResult = secondDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(secondResult.wasStateChanged).isTrue()
            assertThat(secondResult.wasEventShown).isFalse()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_eventOnly_newDefaultStateBeforeWhisperDisappears_staysOnWhisper_thenGoesToDefaultState() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val update = AgentTaskUpdateModel(state = null, event = event)

            val deferredResult = testScope.async { underTest.setAgentTask(update) }
            runCurrent()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            advanceTimeBy(AgentIconInteractor.TASK_WHISPER_DURATION - 1.seconds)
            runCurrent()

            // WHEN a new **default** state is sent before the whisper finishes showing
            underTest.setDefaultAgentState(package1DefaultStateModified)

            // THEN the whisper continues to show
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            // WHEN the whisper expires
            advanceTimeBy(1.seconds)
            runCurrent()

            // THEN the new default icon is shown
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIconModified)

            // And the setAgentTask call is completed
            assertThat(deferredResult.isCompleted).isTrue()
            val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcome.wasStateChanged).isFalse()
            assertThat(outcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_stateAndEvent_newDefaultStateReceivedBeforeWhisperDisappears_staysOnWhisper_thenGoesToTaskState() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val state = AgentTaskStateModel(addIcon, fakeClickAction)
            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val update = AgentTaskUpdateModel(state = state, event = event)

            val deferredResult = testScope.async { underTest.setAgentTask(update) }
            runCurrent()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            advanceTimeBy(AgentIconInteractor.TASK_WHISPER_DURATION - 1.seconds)
            runCurrent()

            // WHEN a new **default** state is sent before the whisper finishes showing
            underTest.setDefaultAgentState(package1DefaultStateModified)

            // THEN the whisper continues to show
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            // WHEN the whisper expires
            advanceTimeBy(1.seconds)
            runCurrent()

            // THEN the **task** icon is shown, **not** the default icon
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isNotEqualTo(package1DefaultIconModified)
            assertThat(iconSceneRepository.icon).isEqualTo(addIcon)

            // And the setAgentTask call is completed
            assertThat(deferredResult.isCompleted).isTrue()
            val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcome.wasStateChanged).isTrue()
            assertThat(outcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withBothStateAndEvent_twice_transitionsToSecondWhisperImmediately_andSecondStateAfter() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val state = AgentTaskStateModel(addIcon, fakeClickAction)
            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )

            val firstUpdate = AgentTaskUpdateModel(state = state, event = event)
            val firstDeferred = testScope.async { underTest.setAgentTask(firstUpdate) }
            runCurrent()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            // WHEN a new state+event comes in before the old whisper times out
            advanceTimeBy(2.seconds)
            runCurrent()

            val newState = AgentTaskStateModel(editIcon, fakeClickAction)
            val newEvent =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text #2"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val newUpdate = AgentTaskUpdateModel(state = newState, event = newEvent)
            val secondDeferred = testScope.async { underTest.setAgentTask(newUpdate) }
            runCurrent()

            // THEN the first result is completed because it was superseded
            assertThat(firstDeferred.isCompleted).isTrue()
            val firstResult = firstDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(firstResult.wasStateChanged).isFalse()
            assertThat(firstResult.wasEventShown).isTrue()

            // THEN we immediately switch to the new whisper
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text #2")

            // WHEN 5 seconds has elapsed
            advanceTimeBy(AgentIconInteractor.TASK_WHISPER_DURATION)
            runCurrent()

            // THEN we switch to the new icon
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)

            // THEN the second call completes
            assertThat(secondDeferred.isCompleted).isTrue()
            val secondOutcome = secondDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(secondOutcome.wasStateChanged).isTrue()
            assertThat(secondOutcome.wasEventShown).isTrue()
        }

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_flagOff_logsWtf() = kosmos.runTest {
        assertLogsWtf { runBlocking { underTest.setDefaultAgentState(package1DefaultState) } }
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_fromNullToNonNull_initializesWithDefaultState() = kosmos.runTest {
        enableAgentIconSetting()
        assertThat(agentIconRepository.defaultState).isNull()
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)

        underTest.setDefaultAgentState(package1DefaultState)

        assertThat(agentIconRepository.defaultState).isEqualTo(package1DefaultState)
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_toNull_clearsStateAndTransitionsToGone() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

        underTest.setDefaultAgentState(null)

        assertThat(agentIconRepository.defaultState).isNull()
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
        assertThat(iconSceneRepository.icon).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_toNull_whenShowingOnDemandTaskState_clearsAllAndTransitionsToGone() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val state = AgentTaskStateModel(editIcon, fakeClickAction)
            underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

            // WHEN the default state disappears
            underTest.setDefaultAgentState(null)

            // THEN we no longer show the on-demand icon OR the old default icon
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
            assertThat(agentIconRepository.defaultState).isNull()
            assertThat(iconSceneRepository.icon).isNull()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_toNull_whenShowingOnDemandTaskEvent_clearsAllAndTransitionsToGone() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val state = AgentTaskStateModel(addIcon, fakeClickAction)
            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "On-demand task"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val update = AgentTaskUpdateModel(state = state, event = event)
            testScope.launch { underTest.setAgentTask(update) }
            runCurrent()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("On-demand task")

            // WHEN the default state disappears
            underTest.setDefaultAgentState(null)
            runCurrent()

            // THEN we no longer show the on-demand whisper or icon
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
            assertThat(agentIconRepository.defaultState).isNull()
            assertThat(shortWhisperSceneRepository.mainContent).isNull()
            assertThat(iconSceneRepository.icon).isNull()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_agentPackageChanged_clearsOnDemandAndShowsNewDefault() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
            val stateIcon = UntrustedIconModel(icon, "On Demand 1", PACKAGE_ONE)
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
            assertThat(iconSceneRepository.icon).isEqualTo(stateIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

            // WHEN the default agent changes to a different package
            val defaultState = package2DefaultState
            underTest.setDefaultAgentState(defaultState)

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
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)

            underTest.setDefaultAgentState(package1DefaultStateModified)

            assertThat(agentIconRepository.defaultState).isEqualTo(package1DefaultStateModified)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIconModified)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_sameAgentPackageButIconChanged_wasShowingOnDemand_stillShowsOnDemandIcon() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
            val stateIcon = UntrustedIconModel(icon, "On Demand 1", "package.one")
            val state = AgentTaskStateModel(stateIcon, fakeClickAction)
            underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
            assertThat(iconSceneRepository.icon).isEqualTo(stateIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

            // WHEN the default state icon changes but we have an on-demand icon
            underTest.setDefaultAgentState(package1DefaultStateModified)

            // THEN the default state is updated
            assertThat(agentIconRepository.defaultState).isEqualTo(package1DefaultStateModified)
            // BUT the actual icon showing is still the on-demand icon
            assertThat(iconSceneRepository.icon).isEqualTo(stateIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskState_nullClickAction_clickable_remainsNull() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
        val stateIcon = UntrustedIconModel(icon, "On Demand 1", "package.one")
        val state = AgentTaskStateModel(stateIcon, null)
        underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))

        assertThat(iconSceneRepository.isShowingDefaultState).isFalse()
        assertThat(iconSceneRepository.icon).isEqualTo(stateIcon)
        assertThat(iconSceneRepository.clickIntent).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskEvent_nullClickAction_clickable_replacedByDefaultAction() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val event =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "test"),
                clickAction = null,
            )
        underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = event))

        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("test")
        assertThat(shortWhisperSceneRepository.clickAction)
            .isEqualTo(EventClickAction.PendingIntent(package1DefaultState.clickAction!!))
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskState_nonNullClickAction_notClickable_madeNull() = kosmos.runTest {
        setAgentIconClickable(false)
        enableAgentIconSetting()

        underTest.setDefaultAgentState(package1DefaultState)

        val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_help)
        val stateIcon = UntrustedIconModel(icon, "On Demand 1", "package.one")
        val state = AgentTaskStateModel(stateIcon, fakeClickAction)
        underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))

        assertThat(iconSceneRepository.isShowingDefaultState).isFalse()
        assertThat(iconSceneRepository.icon).isEqualTo(stateIcon)
        assertThat(iconSceneRepository.clickIntent).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskEvent_nonNullClickAction_notClickable_madeNull() = kosmos.runTest {
        setAgentIconClickable(false)
        enableAgentIconSetting()

        underTest.setDefaultAgentState(package1DefaultState)

        val event =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "test"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )
        underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = event))

        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("test")
        assertThat(shortWhisperSceneRepository.clickAction).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun showingDefaultState_disableSetting_clearsUIAndTransitionsToGone() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

        disableAgentIconSetting()

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
        assertThat(iconSceneRepository.icon).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun showingTask_disableSetting_clearsUIAndTransitionsToGone() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)
        val state = AgentTaskStateModel(addIcon, fakeClickAction)
        underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

        disableAgentIconSetting()

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
        assertThat(iconSceneRepository.icon).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun showingEvent_disableSetting_clearsUIAndTransitionsToGone() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)
        val event =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "test"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )
        testScope.launch {
            underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = event))
        }
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        disableAgentIconSetting()

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
        assertThat(shortWhisperSceneRepository.mainContent).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun onSettingEnabledWithDefaultState_disableEnableSetting_restoresDefaultStateIcon() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            disableAgentIconSetting()
            enableAgentIconSetting()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun onSettingEnabledWithCustomAgentTask_disableEnableSetting_restoresDefaultStateIcon() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)
            val state = AgentTaskStateModel(addIcon, fakeClickAction)
            underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))

            disableAgentIconSetting()
            enableAgentIconSetting()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun contextualEvent_takes30seconds_producesResult() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val leadingIcon = addIcon
        val trailingIcon = editIcon

        val event =
            AgentContextualEventModel(
                mainContent =
                    EventMainContentModel(
                        text = "Event Text",
                        leadingIcons = listOf(addIcon),
                        trailingIcons = listOf(editIcon),
                    ),
                background = null,
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
                contentDescription = "content description",
            )

        val deferredResult = testScope.async { underTest.publishContextualEvent(event) }
        runCurrent()

        assertThat(deferredResult.isCompleted).isFalse()

        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")
        assertThat(shortWhisperSceneRepository.mainContent?.leadingIcons)
            .containsExactly(leadingIcon)
        assertThat(shortWhisperSceneRepository.mainContent?.trailingIcons)
            .containsExactly(trailingIcon)
        assertThat(shortWhisperSceneRepository.background).isNull()
        assertThat(shortWhisperSceneRepository.clickAction)
            .isEqualTo(EventClickAction.PendingIntent(fakeClickAction))
        assertThat(shortWhisperSceneRepository.contentDescription).isEqualTo("content description")
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        // WHEN only the time for task whisper has elapsed
        advanceTimeBy(AgentIconInteractor.TASK_WHISPER_DURATION)
        runCurrent()

        // THEN the whisper is not complete yet
        assertThat(deferredResult.isCompleted).isFalse()

        // AND WHEN the remaining time for a contextual whisper has passed
        advanceTimeBy(
            AgentIconInteractor.CONTEXTUAL_WHISPER_DURATION -
                AgentIconInteractor.TASK_WHISPER_DURATION
        )
        runCurrent()

        // THEN the contextual whisper is completed
        assertThat(deferredResult.isCompleted).isTrue()
        val result = deferredResult.await()
        assertThat(result).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun contextualEvent_taskEventComesLater_replaced() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val contextualEvent =
            AgentContextualEventModel(
                mainContent =
                    EventMainContentModel(
                        text = "Contextual event Text",
                        leadingIcons = listOf(addIcon),
                        trailingIcons = listOf(editIcon),
                    ),
                background = null,
                clickAction = EventClickAction.Callback({}),
            )

        val contextualDeferredResult = testScope.async {
            underTest.publishContextualEvent(contextualEvent)
        }
        runCurrent()

        assertThat(contextualDeferredResult.isCompleted).isFalse()

        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Contextual event Text")
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        advanceTimeBy(5.seconds)
        runCurrent()

        val interruptingEvent =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )

        val interruptingEventDeferredResult = testScope.async {
            underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = interruptingEvent))
        }
        runCurrent()

        assertThat(contextualDeferredResult.isCompleted).isTrue()
        assertThat(contextualDeferredResult.await()).isTrue()

        assertThat(interruptingEventDeferredResult.isCompleted).isFalse()

        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event")
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun contextualEvent_contextualEventComesLater_replacedAndNewOneShowsForFullTime() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val contextualEvent =
                AgentContextualEventModel(
                    mainContent =
                        EventMainContentModel(
                            text = "Contextual event Text",
                            leadingIcons = listOf(addIcon),
                            trailingIcons = listOf(editIcon),
                        ),
                    background = null,
                    clickAction = EventClickAction.Callback({}),
                )

            val contextualDeferredResult = testScope.async {
                underTest.publishContextualEvent(contextualEvent)
            }
            runCurrent()
            advanceTimeBy(15.seconds)
            runCurrent()
            assertThat(contextualDeferredResult.isCompleted).isFalse()

            val interruptingEvent =
                AgentContextualEventModel(
                    mainContent =
                        EventMainContentModel(
                            text = "Contextual interrupting event Text",
                            leadingIcons = listOf(addIcon),
                            trailingIcons = listOf(editIcon),
                        ),
                    background = null,
                    clickAction = EventClickAction.Callback({}),
                )

            val interruptingEventDeferredResult = testScope.async {
                underTest.publishContextualEvent(interruptingEvent)
            }
            runCurrent()
            assertThat(contextualDeferredResult.isCompleted).isTrue()
            assertThat(contextualDeferredResult.await()).isTrue()

            assertThat(interruptingEventDeferredResult.isCompleted).isFalse()
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isEqualTo("Contextual interrupting event Text")

            advanceTimeBy(AgentIconInteractor.CONTEXTUAL_WHISPER_DURATION - 5.milliseconds)
            runCurrent()
            assertThat(interruptingEventDeferredResult.isCompleted).isFalse()

            advanceTimeBy(5.milliseconds)
            runCurrent()
            assertThat(interruptingEventDeferredResult.isCompleted).isTrue()
            assertThat(interruptingEventDeferredResult.await()).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun taskEvent_contextualEventComesLater_waitsUntilTaskIsDone_thenShown() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val taskEvent =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )

        val eventDeferredResult = testScope.async {
            underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = taskEvent))
        }
        runCurrent()

        advanceTimeBy(1.seconds)
        val contextualEvent =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Contextual event text"),
                clickAction = EventClickAction.Callback({}),
            )

        val contextualDeferredResult = testScope.async {
            underTest.publishContextualEvent(contextualEvent)
        }
        runCurrent()

        assertThat(contextualDeferredResult.isCompleted).isFalse()
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event")
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(eventDeferredResult.isCompleted).isFalse()

        // Advance until task whisper is done
        advanceTimeBy(AgentIconInteractor.TASK_WHISPER_DURATION - 1.seconds)
        runCurrent()
        assertThat(eventDeferredResult.isCompleted).isTrue()
        assertThat(contextualDeferredResult.isCompleted).isFalse()
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Contextual event text")
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        // Contextual should be shown by the remainder time (discounting the time while it was held)
        val timeShown =
            AgentIconInteractor.CONTEXTUAL_WHISPER_DURATION -
                (AgentIconInteractor.TASK_WHISPER_DURATION - 1.seconds)
        advanceTimeBy(timeShown)
        runCurrent()
        assertThat(contextualDeferredResult.isCompleted).isTrue()
        assertThat(contextualDeferredResult.await()).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun manyTaskEvents_contextualEventExpiresAtDuration_notShown() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        // First, a task event comes with a contextual event at t = 0s
        val taskEvent0 =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event 0"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )

        testScope.launch {
            underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = taskEvent0))
        }
        runCurrent()

        val contextualEvent =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Contextual event text"),
                clickAction = EventClickAction.Callback({}),
            )

        val contextualDeferredResult = testScope.async {
            underTest.publishContextualEvent(contextualEvent)
        }
        runCurrent()

        // Advance time by 4 seconds at a time and send a new task event. Assert at every time
        // that the text is never contextual

        repeat(7) { i ->
            advanceTimeBy(4.seconds)
            val taskEvent =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event ${i + 1}"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )

            testScope.launch {
                underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = taskEvent))
            }
            runCurrent()
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isNotEqualTo("Contextual event text")
            assertThat(contextualDeferredResult.isCompleted).isFalse()
        }
        // t = 28s
        advanceTimeBy(2.seconds)
        runCurrent()
        // t = 30s
        assertThat(contextualDeferredResult.isCompleted).isTrue()
        assertThat(contextualDeferredResult.await()).isFalse()
    }

    // TODO(b/521089999): Add test that verifies that (task event + state) followed by contextual,
    // goes to the state set in the last setAgentTask pending state.

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun manyTaskEvents_contextualEventNotShownWith5sRemainingTime() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        // First, a task event comes with a contextual event at t = 0s
        val taskEvent0 =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event 0"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )

        testScope.launch {
            underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = taskEvent0))
        }
        runCurrent()

        val contextualEvent =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Contextual event text"),
                clickAction = EventClickAction.Callback({}),
            )

        val contextualDeferredResult = testScope.async {
            underTest.publishContextualEvent(contextualEvent)
        }
        runCurrent()

        // Advance time by 4 seconds at a time and send a new task event. Assert at every time
        // that the text is never contextual

        repeat(5) { i ->
            advanceTimeBy(4.seconds)
            val taskEvent =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event ${i + 1}"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )

            testScope.launch {
                underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = taskEvent))
            }
            runCurrent()
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isNotEqualTo("Contextual event text")
            assertThat(contextualDeferredResult.isCompleted).isFalse()
        }
        // t = 20s
        advanceTimeBy(AgentIconInteractor.TASK_WHISPER_DURATION)
        runCurrent()
        // t = 25s Wait is over, immediately return false as it's not shown
        assertThat(contextualDeferredResult.isCompleted).isTrue()
        assertThat(shortWhisperSceneRepository.mainContent?.text)
            .isNotEqualTo("Contextual event text")
        assertThat(contextualDeferredResult.await()).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun manyTaskEvents_contextualEventShownWith6sRemainingTime() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        // First, a task event comes with a contextual event at t = 0s
        val taskEvent0 =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event 0"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )

        testScope.launch {
            underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = taskEvent0))
        }
        runCurrent()

        val contextualEvent =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Contextual event text"),
                clickAction = EventClickAction.Callback({}),
            )

        val contextualDeferredResult = testScope.async {
            underTest.publishContextualEvent(contextualEvent)
        }
        runCurrent()

        // Advance time by 4 seconds at a time and send a new task event. Assert at every time
        // that the text is never contextual

        repeat(4) { i ->
            advanceTimeBy(4.seconds)
            val taskEvent =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event ${i + 1}"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )

            testScope.launch {
                underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = taskEvent))
            }
            runCurrent()
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isNotEqualTo("Contextual event text")
            assertThat(contextualDeferredResult.isCompleted).isFalse()
        }
        // t = 16s
        advanceTimeBy(3.seconds)
        runCurrent()
        // t = 19s
        val taskEvent =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event 6"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )
        testScope.launch {
            underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = taskEvent))
        }
        runCurrent()
        advanceTimeBy(AgentIconInteractor.TASK_WHISPER_DURATION)
        runCurrent()
        // t = 24s
        assertThat(contextualDeferredResult.isCompleted).isFalse()
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Contextual event text")
        advanceTimeBy(6.seconds)
        runCurrent()
        // t = 30s
        assertThat(contextualDeferredResult.isCompleted).isTrue()
        assertThat(contextualDeferredResult.await()).isTrue()
    }

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun contextualEvent_flagDisabled_notShown() = kosmos.runTest {
        enableAgentIconSetting()

        val event =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Event Text"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
                contentDescription = "content description",
            )

        val deferredResult = testScope.async { underTest.publishContextualEvent(event) }
        runCurrent()
        assertThat(deferredResult.await()).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun contextualEvent_settingDisabled_notShown() = kosmos.runTest {
        disableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val event =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Event Text"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
                contentDescription = "content description",
            )

        val deferredResult = testScope.async { underTest.publishContextualEvent(event) }
        runCurrent()
        assertThat(deferredResult.await()).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun contextualEvent_noDefault_notShown() = kosmos.runTest {
        enableAgentIconSetting()

        val event =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Event Text"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
                contentDescription = "content description",
            )

        val deferredResult = testScope.async { underTest.publishContextualEvent(event) }
        runCurrent()
        assertThat(deferredResult.await()).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_differentUser_error() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)
        val otherUser = package1DefaultState.userId + 1

        val state = AgentTaskStateModel(addIcon, clickAction = null)
        val update = AgentTaskUpdateModel(state = state, event = null)
        val deferredResult = testScope.async { underTest.setAgentTask(update, otherUser) }

        assertThat(deferredResult.isCompleted).isTrue()
        assertThat(deferredResult.await()).isInstanceOf(SetAgentTaskResultModel.Error::class.java)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_null_differentUser_error() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)
        val otherUser = package1DefaultState.userId + 1

        val deferredResult = testScope.async { underTest.setAgentTask(null, otherUser) }

        assertThat(deferredResult.isCompleted).isTrue()
        assertThat(deferredResult.await()).isInstanceOf(SetAgentTaskResultModel.Error::class.java)
    }

    companion object {
        private const val PACKAGE_ONE = "package.one"
        private const val PACKAGE_TWO = "package.two"
    }
}
