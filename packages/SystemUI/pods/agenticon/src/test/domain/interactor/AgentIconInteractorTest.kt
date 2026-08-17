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
import com.android.systemui.agenticon.data.repository.setAgentIconClickable
import com.android.systemui.agenticon.data.repository.setAgentIconSupported
import com.android.systemui.agenticon.data.repository.shortWhisperSceneRepository
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.metrics.agentIconEventLogger
import com.android.systemui.agenticon.shared.metrics.withTracking
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.coroutines.assertCompleted
import com.android.systemui.coroutines.assertCompletedWithFalse
import com.android.systemui.coroutines.assertCompletedWithTrue
import com.android.systemui.coroutines.assertNotCompleted
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.log.assertLogsWtf
import com.android.systemui.statusbar.chips.domain.interactor.fakePrivacySensitiveChipInteractor
import com.android.systemui.testKosmosNew
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconInteractorTest : SysuiTestCase() {
    private val kosmos =
        testKosmosNew().apply {
            // Make agent icon supported by default
            setAgentIconSupported(true)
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

    private val deleteIcon by lazy {
        UntrustedIconModel(
            Icon.createWithResource(context, android.R.drawable.ic_menu_delete),
            "Delete Icon",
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

        val deferredResult = testScope.async { underTest.setAgentTask(update) }

        // While animating, the task icon is shown and animation is in progress
        assertThat(iconSceneRepository.icon?.contentDescription).isEqualTo("Add Icon")
        assertThat(iconSceneRepository.clickIntent).isEqualTo(fakeClickAction)
        assertThat(iconSceneRepository.isShowingDefaultState).isFalse()
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        deferredResult.assertNotCompleted()

        // WHEN state icon animation finishes
        iconSceneRepository.onStateIconAnimationFinished(addIcon)

        // THEN outcome is returned and the icon rests on the last frame of the task icon
        deferredResult.assertCompleted()
        val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
        assertThat(outcome.wasStateChanged).isTrue()
        assertThat(outcome.wasEventShown).isFalse()
        assertThat(iconSceneRepository.icon).isEqualTo(addIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isFalse()
        assertThat(iconSceneRepository.iconAnimatedAtLeastOnce).isTrue()
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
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
        testScope.launch { underTest.setAgentTask(update) }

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

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

        advanceTimeBy(AgentIconConfig.Whisper.minDurationToBeConsideredShown + 1.milliseconds)

        // WHEN a null update is sent
        val clearUpdateOutcome = underTest.setAgentTask(null)

        // THEN the event update is completed because it was superseded, and the cancellation
        // indicates that it was shown
        eventUpdateDeferred.assertCompleted()
        val firstResult = eventUpdateDeferred.await() as SetAgentTaskResultModel.Outcome
        assertThat(firstResult.wasStateChanged).isFalse()
        assertThat(firstResult.wasEventShown).isTrue()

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

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

        advanceTimeBy(AgentIconConfig.Whisper.minDurationToBeConsideredShown + 1.milliseconds)

        // WHEN a null update is sent
        val clearUpdateOutcome = underTest.setAgentTask(null)

        // THEN the state & event update is completed because it was superseded, but the
        // state was not applied because it was cleared before reaching the screen
        stateAndEventUpdateDeferred.assertCompleted()
        val firstResult = stateAndEventUpdateDeferred.await() as SetAgentTaskResultModel.Outcome
        assertThat(firstResult.wasStateChanged).isFalse()
        assertThat(firstResult.wasEventShown).isTrue()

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
            testScope.launch {
                underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
            }
            val attributionCallback = {}

            // Set a contextual event
            val event =
                AgentContextualEventModel(
                    mainContent = EventMainContentModel(text = "Contextual Event Text"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                    attributionCallback = attributionCallback,
                )

            val eventUpdateDeferred = testScope.async { underTest.publishContextualEvent(event) }

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isEqualTo("Contextual Event Text")
            assertThat(shortWhisperSceneRepository.attributionCallback)
                .isSameInstanceAs(attributionCallback)
            eventUpdateDeferred.assertNotCompleted()

            // WHEN a null task update is sent
            underTest.setAgentTask(null)

            // THEN the contextual event continues to show
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isEqualTo("Contextual Event Text")

            // WHEN the contextual event times out
            advanceTimeBy(AgentIconConfig.Whisper.Contextual.defaultDuration + 1.milliseconds)

            // THEN the DEFAULT icon state is shown (not custom task state)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()

            // THEN the contextual event outcome is completed
            eventUpdateDeferred.assertCompletedWithTrue()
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

        deferredResult.assertNotCompleted()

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

        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)

        deferredResult.assertCompleted()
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

        // THEN the whisper shows and the state is not shown yet
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

        // THEN the result hasn't been returned yet
        deferredResult.assertNotCompleted()

        // WHEN the whisper has expired
        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)

        // THEN the whisper hides and the state is shown
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(addIcon)

        // WHEN the state animation finishes
        advanceTimeBy(AgentIconConfig.Icon.animationTimeout + 1.milliseconds)

        // THEN the result is returned only after the new state icon is shown, with both event
        // shown & state changed set to true.
        deferredResult.assertCompleted()
        val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
        assertThat(outcome.wasStateChanged).isTrue()
        assertThat(outcome.wasEventShown).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun resetAndTransitionToDefaultState_withTaskState_resetsRepos_transitionsBackToDefaultIcon() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val state = AgentTaskStateModel(addIcon, fakeClickAction)
            val update = AgentTaskUpdateModel(state = state, event = null)
            val deferredResult = testScope.async { underTest.setAgentTask(update) }

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(addIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

            // WHEN default state is requested
            underTest.resetAndTransitionToDefaultState()

            // THEN repo data is reset to the default state
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()

            deferredResult.assertCompleted()
            val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcome.wasStateChanged).isTrue()
            assertThat(outcome.wasEventShown).isFalse()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun resetAndTransitionToDefaultState_withTaskEvent_resetsRepos_transitionsBackToDefaultIcon() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val update = AgentTaskUpdateModel(state = null, event = event)
            val deferredResult = testScope.async { underTest.setAgentTask(update) }

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            advanceTimeBy(AgentIconConfig.Whisper.minDurationToBeConsideredShown + 1.milliseconds)

            // WHEN default state is requested
            underTest.resetAndTransitionToDefaultState()

            // THEN repo data is reset to the default state
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()

            // THEN the last task outcome is received
            deferredResult.assertCompleted()
            val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcome.wasStateChanged).isFalse()
            assertThat(outcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun resetAndTransitionToDefaultState_withTaskStateAndEvent_resetsRepos_transitionsBackToDefaultIcon() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val state = AgentTaskStateModel(addIcon, fakeClickAction)
            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val update = AgentTaskUpdateModel(state = state, event = event)
            val deferredResult = testScope.async { underTest.setAgentTask(update) }

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            advanceTimeBy(AgentIconConfig.Whisper.minDurationToBeConsideredShown + 1.milliseconds)

            // WHEN default state is requested
            underTest.resetAndTransitionToDefaultState()

            // THEN repo data is reset to the default state
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()

            // THEN the last task outcome is received
            deferredResult.assertCompleted()
            val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
            // The state never showed because the default state was requested before the whisper
            // expired
            assertThat(outcome.wasStateChanged).isFalse()
            assertThat(outcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskWithWhisper_returnsToIconSceneAfterDuration() = kosmos.runTest {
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

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        deferredResult.assertNotCompleted()

        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration - 1.seconds)
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        deferredResult.assertNotCompleted()

        advanceTimeBy(1.seconds + 1.milliseconds)
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

        // Advance past state icon animation
        advanceTimeBy(AgentIconConfig.Icon.animationTimeout + 1.milliseconds)

        deferredResult.assertCompleted()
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

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")
            firstDeferred.assertNotCompleted()

            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration - 1.seconds)

            // WHEN a new whisper appears before the old one disappears
            val newEvent =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text #2"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val newUpdate = AgentTaskUpdateModel(event = newEvent, state = null)
            val secondDeferred = testScope.async { underTest.setAgentTask(newUpdate) }

            // THEN the first result is completed because it was superseded, and the cancellation
            // indicates that it was shown
            firstDeferred.assertCompleted()
            val firstResult = firstDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(firstResult.wasStateChanged).isFalse()
            assertThat(firstResult.wasEventShown).isTrue()

            // THEN the new whisper is immediately shown
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text #2")

            // THEN the new whisper result isn't completed yet
            secondDeferred.assertNotCompleted()

            // WHEN the old whisper would've expired
            advanceTimeBy(2.seconds)

            // THEN we're still showing the new whisper
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text #2")
            secondDeferred.assertNotCompleted()

            // WHEN the new whisper has shown for full duration
            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration - 2.seconds + 1.milliseconds)

            // THEN we finally go back to the icon scene
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultState.icon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()

            // THEN the second result is completed
            secondDeferred.assertCompleted()
            val secondResult = secondDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(secondResult.wasStateChanged).isFalse()
            assertThat(secondResult.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskWithWhisper_newStateBeforeWhisperDisappears_staysOnWhisper_andPlaysAllStatesSequentially() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val stateA = AgentTaskStateModel(addIcon, fakeClickAction)
            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val update = AgentTaskUpdateModel(state = stateA, event = event)

            val firstDeferred = testScope.async { underTest.setAgentTask(update) }

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration - 1.seconds)

            // WHEN a new state is sent before the whisper finishes showing
            val updatedState = AgentTaskStateModel(editIcon, fakeClickAction)
            val secondDeferred = testScope.async {
                underTest.setAgentTask(AgentTaskUpdateModel(state = updatedState, event = null))
            }

            // THEN the state call doesn't complete yet because an event is showing
            secondDeferred.assertNotCompleted()

            // THEN the whisper continues to show
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            // WHEN the whisper expires
            advanceTimeBy(1.seconds + 1.milliseconds)

            // THEN the icon is shown, and it's the first one (stateA)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(addIcon)

            // AND the calls remain incomplete while animating
            firstDeferred.assertNotCompleted()
            secondDeferred.assertNotCompleted()

            // WHEN the first state finishes animating
            iconSceneRepository.onStateIconAnimationFinished(stateA.icon)

            // THEN the first result is completed
            firstDeferred.assertCompleted()
            val firstResult = firstDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(firstResult.wasStateChanged).isTrue()
            assertThat(firstResult.wasEventShown).isTrue()

            // THEN the icon transitions to the updated one
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)
            secondDeferred.assertNotCompleted()

            // WHEN the second state finishes animating
            iconSceneRepository.onStateIconAnimationFinished(updatedState.icon)

            // THEN the new state result is also completed
            secondDeferred.assertCompleted()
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

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration - 1.seconds)

            // WHEN a new **default** state is sent before the whisper finishes showing
            underTest.setDefaultAgentState(package1DefaultStateModified)

            // THEN the whisper continues to show
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            // WHEN the whisper expires
            advanceTimeBy(1.seconds + 1.milliseconds)

            // THEN the new default icon is shown
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIconModified)

            // And the setAgentTask call is completed
            deferredResult.assertCompleted()
            val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcome.wasStateChanged).isFalse()
            assertThat(outcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_eventOnly_whileRestingOnCustomTaskState_showsWhisper_thenReturnsToTaskState() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            // 1. Set a custom task state and let its animation finish so it rests on screen
            val state = AgentTaskStateModel(editIcon, fakeClickAction)
            val stateUpdate = AgentTaskUpdateModel(state = state, event = null)
            val stateDeferred = testScope.async { underTest.setAgentTask(stateUpdate) }

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

            iconSceneRepository.onStateIconAnimationFinished(state.icon)
            stateDeferred.assertCompleted()
            assertThat(iconSceneRepository.iconAnimatedAtLeastOnce).isTrue()

            // 2. WHEN a subsequent event-only update is sent
            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Subsequent Whisper"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val eventUpdate = AgentTaskUpdateModel(state = null, event = event)
            val eventDeferred = testScope.async { underTest.setAgentTask(eventUpdate) }

            // THEN the whisper is shown
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isEqualTo("Subsequent Whisper")

            // WHEN the whisper finishes
            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)

            eventDeferred.assertCompleted()
            val eventOutcome = eventDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(eventOutcome.wasEventShown).isTrue()
            assertThat(eventOutcome.wasStateChanged).isFalse()

            // THEN the UI transitions back to the Icon scene resting on the custom task state
            // (editIcon), NOT default icon
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()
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

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration - 1.seconds)

            // WHEN a new **default** state is sent before the whisper finishes showing
            underTest.setDefaultAgentState(package1DefaultStateModified)

            // THEN the whisper continues to show
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            // WHEN the whisper expires
            advanceTimeBy(1.seconds + 1.milliseconds)

            // THEN the **task** icon is shown, **not** the default icon
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isNotEqualTo(package1DefaultIconModified)
            assertThat(iconSceneRepository.icon).isEqualTo(addIcon)

            advanceTimeBy(AgentIconConfig.Icon.animationTimeout + 1.milliseconds)

            // And the setAgentTask call is completed
            deferredResult.assertCompleted()
            val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcome.wasStateChanged).isTrue()
            assertThat(outcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withBothStateAndEvent_twice_transitionsToSecondWhisperImmediately_andAllStatesInQueueAfter() =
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

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

            // WHEN a new state+event comes in before the old whisper times out
            advanceTimeBy(2.seconds)

            val newState = AgentTaskStateModel(editIcon, fakeClickAction)
            val newEvent =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text #2"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val newUpdate = AgentTaskUpdateModel(state = newState, event = newEvent)
            val secondDeferred = testScope.async { underTest.setAgentTask(newUpdate) }

            // THEN the first result is NOT completed yet because it remains in the queue
            firstDeferred.assertNotCompleted()

            // THEN we immediately switch to the new whisper
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text #2")

            // WHEN default task whisper duration has elapsed
            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)

            // THEN we transition to the first icon (addIcon)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(addIcon)

            // AND the calls remain incomplete while animating
            firstDeferred.assertNotCompleted()
            secondDeferred.assertNotCompleted()

            // WHEN the first icon finishes animating
            iconSceneRepository.onStateIconAnimationFinished(state.icon)

            // AND the first call completes
            firstDeferred.assertCompleted()
            val firstResult = firstDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(firstResult.wasStateChanged).isTrue()
            assertThat(firstResult.wasEventShown).isTrue()

            // THEN we switch to the new icon (editIcon)
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)
            secondDeferred.assertNotCompleted()

            // WHEN the second icon finishes animating
            iconSceneRepository.onStateIconAnimationFinished(newState.icon)

            // THEN the second call completes
            secondDeferred.assertCompleted()
            val secondOutcome = secondDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(secondOutcome.wasStateChanged).isTrue()
            assertThat(secondOutcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withStateAndEvent_thenSupersededByEventOnly_showsFirstStateAfterSecondWhisper() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val firstState = AgentTaskStateModel(addIcon, fakeClickAction)
            val firstEvent =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text #1"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val firstUpdate = AgentTaskUpdateModel(state = firstState, event = firstEvent)
            val firstDeferred = testScope.async { underTest.setAgentTask(firstUpdate) }

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

            // WHEN a second event-only update comes in before the first whisper finishes
            advanceTimeBy(2.seconds)

            val secondEvent =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text #2"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val secondUpdate = AgentTaskUpdateModel(state = null, event = secondEvent)
            val secondDeferred = testScope.async { underTest.setAgentTask(secondUpdate) }

            // First call remains in queue
            firstDeferred.assertNotCompleted()

            // Second whisper is shown
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text #2")

            // WHEN second whisper finishes
            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)

            // THEN transitions to Icon showing the queued first state
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(addIcon)

            advanceTimeBy(AgentIconConfig.Icon.animationTimeout + 1.milliseconds)

            firstDeferred.assertCompleted()
            val firstOutcome = firstDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(firstOutcome.wasStateChanged).isTrue()
            assertThat(firstOutcome.wasEventShown).isTrue()

            secondDeferred.assertCompleted()
            val secondOutcome = secondDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(secondOutcome.wasStateChanged).isFalse()
            assertThat(secondOutcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withStateAndEvent_supersededWhileSuppressed_showsBothStatesSequentially() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
            runCurrent()

            val firstState = AgentTaskStateModel(addIcon, fakeClickAction)
            val firstEvent =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text #1"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val firstDeferred = testScope.async {
                underTest.setAgentTask(AgentTaskUpdateModel(state = firstState, event = firstEvent))
            }

            // While whisper is suppressed, shows first state icon
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(addIcon)

            // Second update arrives while still suppressed
            val secondState = AgentTaskStateModel(editIcon, fakeClickAction)
            val secondEvent =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event Text #2"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val secondDeferred = testScope.async {
                underTest.setAgentTask(
                    AgentTaskUpdateModel(state = secondState, event = secondEvent)
                )
            }

            // First is in queue
            firstDeferred.assertNotCompleted()

            // Unsuppress
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = false
            runCurrent()

            // Shows second whisper
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text #2")

            // WHEN second whisper finishes
            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)

            // THEN transitions to Icon showing the second state (first state was dropped upon
            // whisper interruption)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)

            // First deferred was dropped upon interruption
            firstDeferred.assertCompleted()
            val firstOutcome = firstDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(firstOutcome.wasStateChanged).isTrue()
            assertThat(firstOutcome.wasEventShown).isFalse()

            // WHEN second icon finishes animating
            iconSceneRepository.onStateIconAnimationFinished(secondState.icon)

            secondDeferred.assertCompleted()
            val secondOutcome = secondDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(secondOutcome.wasStateChanged).isTrue()
            assertThat(secondOutcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withStateAndEvent_twice_logsBothWhispers() = kosmos.runTest {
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
        testScope.launch { underTest.setAgentTask(firstUpdate) }

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

        // WHEN a new task event comes in before the old whisper times out (and we are still
        // on the ShortWhisper scene)
        advanceTimeBy(2.seconds)

        val newState = AgentTaskStateModel(editIcon, fakeClickAction)
        val newEvent =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event Text #2"),
                background = null,
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )
        val newUpdate = AgentTaskUpdateModel(state = newState, event = newEvent)
        testScope.launch { underTest.setAgentTask(newUpdate) }

        // THEN we immediately switch to the new whisper
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text #2")

        // THEN we have logged both whispers
        assertThat(agentIconEventLogger.withTracking.taskWhispersShown).isEqualTo(2)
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
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setDefaultAgentState_toNull_whenShowingOnDemandTaskState_clearsAllAndTransitionsToGone() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val state = AgentTaskStateModel(editIcon, fakeClickAction)
            testScope.launch {
                underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
            }

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

            // WHEN the default state disappears
            underTest.setDefaultAgentState(null)

            // THEN we no longer show the on-demand icon OR the old default icon
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
            assertThat(agentIconRepository.defaultState).isNull()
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

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("On-demand task")

            // WHEN the default state disappears
            underTest.setDefaultAgentState(null)

            // THEN we no longer show the on-demand whisper or icon
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
            assertThat(agentIconRepository.defaultState).isNull()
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
            testScope.launch {
                underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
            }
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
            testScope.launch {
                underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
            }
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
        testScope.launch {
            underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
        }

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
        testScope.launch {
            underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = event))
        }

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
        testScope.launch {
            underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
        }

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
        testScope.launch {
            underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = event))
        }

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
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun showingTask_disableSetting_clearsUIAndTransitionsToGone() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)
        val state = AgentTaskStateModel(addIcon, fakeClickAction)
        testScope.launch {
            underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
        }
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

        disableAgentIconSetting()

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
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
            testScope.launch {
                underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
            }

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

        deferredResult.assertNotCompleted()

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
        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration)

        // THEN the whisper is not complete yet
        deferredResult.assertNotCompleted()

        // AND WHEN the remaining time for a contextual whisper has passed
        advanceTimeBy(
            AgentIconConfig.Whisper.Contextual.defaultDuration -
                AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds
        )

        // THEN the contextual whisper is completed
        deferredResult.assertCompletedWithTrue()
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

        contextualDeferredResult.assertNotCompleted()

        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Contextual event Text")
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration)

        val interruptingEvent =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )

        val interruptingEventDeferredResult = testScope.async {
            underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = interruptingEvent))
        }

        // Contextual whisper was interrupted and requeued, not completed yet
        contextualDeferredResult.assertNotCompleted()
        interruptingEventDeferredResult.assertNotCompleted()

        // Interrupting task whisper is shown
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event")
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        // WHEN task whisper expires
        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)

        interruptingEventDeferredResult.assertCompleted()

        // THEN contextual whisper resumes
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Contextual event Text")

        // Advance through remaining contextual duration
        advanceTimeBy(
            AgentIconConfig.Whisper.Contextual.defaultDuration -
                AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds
        )

        contextualDeferredResult.assertCompletedWithTrue()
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
            advanceTimeBy(15.seconds)
            contextualDeferredResult.assertNotCompleted()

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
            contextualDeferredResult.assertCompletedWithTrue()

            interruptingEventDeferredResult.assertNotCompleted()
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isEqualTo("Contextual interrupting event Text")

            advanceTimeBy(AgentIconConfig.Whisper.Contextual.defaultDuration - 5.milliseconds)
            interruptingEventDeferredResult.assertNotCompleted()

            advanceTimeBy(5.milliseconds + 1.milliseconds)
            interruptingEventDeferredResult.assertCompletedWithTrue()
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

        advanceTimeBy(1.seconds)
        val contextualEvent =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Contextual event text"),
                clickAction = EventClickAction.Callback({}),
            )

        val contextualDeferredResult = testScope.async {
            underTest.publishContextualEvent(contextualEvent)
        }

        contextualDeferredResult.assertNotCompleted()
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event")
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        eventDeferredResult.assertNotCompleted()

        // Advance until task whisper is done
        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration - 1.seconds + 1.milliseconds)
        eventDeferredResult.assertCompleted()
        contextualDeferredResult.assertNotCompleted()
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Contextual event text")
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        // Advance through full contextual duration
        advanceTimeBy(AgentIconConfig.Whisper.Contextual.defaultDuration + 1.milliseconds)
        contextualDeferredResult.assertCompletedWithTrue()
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

        val contextualEvent =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Contextual event text"),
                clickAction = EventClickAction.Callback({}),
            )

        val contextualDeferredResult = testScope.async {
            underTest.publishContextualEvent(contextualEvent)
        }

        val repetitions = (AgentIconConfig.Whisper.Contextual.timeout / 4.seconds).toInt() + 1

        // Advance time by 4 seconds at a time and send a new task event while contextual is queued
        repeat(repetitions) { i ->
            advanceTimeBy(4.seconds)
            val taskEvent =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Event ${i + 1}"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )

            testScope.launch {
                underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = taskEvent))
            }
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isNotEqualTo("Contextual event text")
        }

        // Contextual timeout (61s) expired while waiting in queue without being shown
        contextualDeferredResult.assertCompletedWithFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun taskEventAndState_followedByContextual_goesToStateSetInLastSetAgentTask() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val taskState = AgentTaskStateModel(addIcon, clickAction = fakeClickAction)
        val taskEvent =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Task event text"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )
        val taskUpdate = AgentTaskUpdateModel(state = taskState, event = taskEvent)

        val taskDeferredResult = testScope.async { underTest.setAgentTask(taskUpdate) }

        // Verify task whisper is showing and state is enqueued
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Task event text")
        taskDeferredResult.assertNotCompleted()

        // WHEN a contextual event is published while the task event whisper is active
        val contextualEvent =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Contextual event text"),
                clickAction = EventClickAction.Callback({}),
            )
        val contextualDeferredResult = testScope.async {
            underTest.publishContextualEvent(contextualEvent)
        }

        // Task whisper should still be showing
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Task event text")
        contextualDeferredResult.assertNotCompleted()

        // WHEN task whisper duration elapses
        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)

        // THEN contextual whisper is now displayed
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Contextual event text")

        // WHEN contextual whisper duration elapses
        advanceTimeBy(AgentIconConfig.Whisper.Contextual.defaultDuration + 1.milliseconds)

        // THEN contextual event completes showing
        contextualDeferredResult.assertCompletedWithTrue()

        // THEN scene transitions to Icon with the custom task state (addIcon), NOT default icon
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(addIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

        // WHEN task state finishes animating
        iconSceneRepository.onStateIconAnimationFinished(taskState.icon)

        // THEN task update result completes
        taskDeferredResult.assertCompleted()
        val taskOutcome = taskDeferredResult.await() as SetAgentTaskResultModel.Outcome
        assertThat(taskOutcome.wasStateChanged).isTrue()
        assertThat(taskOutcome.wasEventShown).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun contextualEvent_followedByTaskState_stateDisplayedAfterContextualExpires() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val contextualEvent =
                AgentContextualEventModel(
                    mainContent = EventMainContentModel(text = "Contextual event text"),
                    clickAction = EventClickAction.Callback({}),
                )
            val contextualDeferred = testScope.async {
                underTest.publishContextualEvent(contextualEvent)
            }

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isEqualTo("Contextual event text")

            // WHEN a task state (no event) is sent while contextual whisper is active
            val taskState = AgentTaskStateModel(editIcon, clickAction = fakeClickAction)
            val taskStateDeferred = testScope.async {
                underTest.setAgentTask(AgentTaskUpdateModel(state = taskState, event = null))
            }

            // Contextual whisper continues showing, task state is enqueued
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            taskStateDeferred.assertNotCompleted()

            // WHEN contextual whisper expires
            advanceTimeBy(AgentIconConfig.Whisper.Contextual.defaultDuration + 1.milliseconds)

            // THEN contextual whisper finishes
            contextualDeferred.assertCompletedWithTrue()

            // THEN scene transitions to Icon showing the enqueued task state (editIcon)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)

            // WHEN task state finishes animating
            iconSceneRepository.onStateIconAnimationFinished(taskState.icon)

            taskStateDeferred.assertCompleted()
            val outcome = taskStateDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcome.wasStateChanged).isTrue()
            assertThat(outcome.wasEventShown).isFalse()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun contextualEvent_followedByTaskEventAndState_taskEventInterruptsContextual_stateDisplayedAfter() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val contextualEvent =
                AgentContextualEventModel(
                    mainContent = EventMainContentModel(text = "Contextual event text"),
                    clickAction = EventClickAction.Callback({}),
                )
            val contextualDeferred = testScope.async {
                underTest.publishContextualEvent(contextualEvent)
            }

            val initialTimeStep = AgentIconConfig.Whisper.Task.defaultDuration / 5
            advanceTimeBy(initialTimeStep)

            // WHEN a task event + state is sent while contextual event is active
            val taskState = AgentTaskStateModel(deleteIcon, clickAction = fakeClickAction)
            val taskEvent =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Interrupting task event"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val taskDeferred = testScope.async {
                underTest.setAgentTask(AgentTaskUpdateModel(state = taskState, event = taskEvent))
            }

            // THEN contextual event is interrupted and requeued (not completed yet)
            contextualDeferred.assertNotCompleted()

            // THEN task event is shown immediately
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isEqualTo("Interrupting task event")
            taskDeferred.assertNotCompleted()

            // WHEN task event finishes
            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)

            // THEN contextual whisper resumes
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isEqualTo("Contextual event text")

            // WHEN remaining contextual duration elapses
            advanceTimeBy(
                AgentIconConfig.Whisper.Contextual.defaultDuration - initialTimeStep +
                    1.milliseconds
            )

            // THEN contextual event finishes
            contextualDeferred.assertCompletedWithTrue()

            // THEN task state shows in Icon scene
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(deleteIcon)

            // WHEN task state finishes animating
            iconSceneRepository.onStateIconAnimationFinished(taskState.icon)

            taskDeferred.assertCompleted()
            val outcome = taskDeferred.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcome.wasStateChanged).isTrue()
            assertThat(outcome.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun contextualEvent_interruptedByTaskEvent_logsBothWhispers() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)
        runCurrent()

        val contextualEvent =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Contextual event text"),
                clickAction = EventClickAction.Callback({}),
            )
        testScope.launch { underTest.publishContextualEvent(contextualEvent) }

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Contextual event text")

        advanceTimeBy(3.seconds)

        // WHEN a task event + state is sent while contextual event is active
        val taskState = AgentTaskStateModel(deleteIcon, clickAction = fakeClickAction)
        val taskEvent =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Interrupting task event"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )
        testScope.launch {
            underTest.setAgentTask(AgentTaskUpdateModel(state = taskState, event = taskEvent))
        }

        // THEN task event is shown immediately
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text)
            .isEqualTo("Interrupting task event")

        // THEN we have logged both the contextual and task whispers
        assertThat(agentIconEventLogger.withTracking.contextualWhispersShown).isEqualTo(1)
        assertThat(agentIconEventLogger.withTracking.taskWhispersShown).isEqualTo(1)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun contextualEvent_interruptedWithLessThan5sRemaining_notResumed() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val contextualEvent =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Contextual event text"),
                clickAction = EventClickAction.Callback({}),
            )

        val contextualDeferredResult = testScope.async {
            underTest.publishContextualEvent(contextualEvent)
        }

        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Contextual event text")
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        // Show contextual event for long enough so not enough is remaining
        val lessThanMinRemaining = AgentIconConfig.Whisper.Contextual.minRemainingDuration * 0.8
        advanceTimeBy(AgentIconConfig.Whisper.Contextual.defaultDuration - lessThanMinRemaining)

        // Interrupt with a task event
        val taskEvent =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Interrupting Task"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )
        testScope.launch {
            underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = taskEvent))
        }

        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Interrupting Task")

        // Finish task event
        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)

        // Contextual whisper drops immediately without resuming because not enough is remaining
        contextualDeferredResult.assertCompletedWithTrue()
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun manyTaskEvents_contextualEventQueued_showsForFullDurationWhenTaskFinishes() =
        kosmos.runTest {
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

            val contextualEvent =
                AgentContextualEventModel(
                    mainContent = EventMainContentModel(text = "Contextual event text"),
                    clickAction = EventClickAction.Callback({}),
                )

            val contextualDeferredResult = testScope.async {
                underTest.publishContextualEvent(contextualEvent)
            }

            // Advance time by 1 at a time and send a new task event. Assert at every time
            // that the text is never contextual. This will advance the time such that when
            // the last task whisper finished, the remaining time is 1s more than the minimum
            // contextual duration.

            val repetitions =
                (AgentIconConfig.Whisper.Contextual.defaultDuration -
                        AgentIconConfig.Whisper.Task.defaultDuration -
                        AgentIconConfig.Whisper.Contextual.minRemainingDuration)
                    .inWholeSeconds
                    .toInt() - 1

            repeat(repetitions) { i ->
                advanceTimeBy(1.seconds)
                val taskEvent =
                    AgentTaskEventModel(
                        mainContent = EventMainContentModel(text = "Event ${i + 1}"),
                        clickAction = EventClickAction.PendingIntent(fakeClickAction),
                    )

                testScope.launch {
                    underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = taskEvent))
                }
                assertThat(shortWhisperSceneRepository.mainContent?.text)
                    .isNotEqualTo("Contextual event text")
                contextualDeferredResult.assertNotCompleted()
            }
            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)
            // Contextual event is shown for its full duration (30s)
            contextualDeferredResult.assertNotCompleted()
            assertThat(shortWhisperSceneRepository.mainContent?.text)
                .isEqualTo("Contextual event text")
            advanceTimeBy(AgentIconConfig.Whisper.Contextual.defaultDuration + 1.milliseconds)
            // t = 54s
            contextualDeferredResult.assertCompletedWithTrue()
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
        deferredResult.assertCompletedWithFalse()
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
        deferredResult.assertCompletedWithFalse()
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
        deferredResult.assertCompletedWithFalse()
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

        deferredResult.assertCompleted()
        assertThat(deferredResult.await()).isInstanceOf(SetAgentTaskResultModel.Error::class.java)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_null_differentUser_error() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)
        val otherUser = package1DefaultState.userId + 1

        val deferredResult = testScope.async { underTest.setAgentTask(null, otherUser) }

        deferredResult.assertCompleted()
        assertThat(deferredResult.await()).isInstanceOf(SetAgentTaskResultModel.Error::class.java)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun featureNotSupported_setDefaultState_notSet() = kosmos.runTest {
        setAgentIconSupported(false)
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        assertThat(iconSceneRepository.icon).isNull()
        assertThat(iconSceneRepository.isShowingDefaultState).isFalse()
    }

    // --- NEW TESTS FOR QUEUING & INTERRUPTION ---

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_queuedUpdate_wasEventShownRefersToOwnWhisperOnly() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val stateA = AgentTaskStateModel(addIcon, clickAction = null)
        val eventA =
            AgentTaskEventModel(
                mainContent = EventMainContentModel("Whisper A"),
                background = null,
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )
        val updateA = AgentTaskUpdateModel(state = stateA, event = eventA)

        val stateB = AgentTaskStateModel(editIcon, fakeClickAction)
        val updateB = AgentTaskUpdateModel(state = stateB, event = null)

        // Send Update A (contains event and state)
        val deferredA = testScope.async { underTest.setAgentTask(updateA) }

        // Verify Whisper A is showing
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Whisper A")

        // Send Update B (contains only state) while Whisper A is showing
        val deferredB = testScope.async { underTest.setAgentTask(updateB) }

        // Let Whisper A expire
        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)

        // State A is active on screen. Finish State A's animation
        iconSceneRepository.onStateIconAnimationFinished(stateA.icon)

        // State B is now active on screen. Finish State B's animation
        iconSceneRepository.onStateIconAnimationFinished(stateB.icon)

        // Verify both updates are now resolved
        deferredA.assertCompleted()
        deferredB.assertCompleted()

        // Update A (which requested event) returns wasEventShown = true
        val outcomeA = deferredA.await() as SetAgentTaskResultModel.Outcome
        assertThat(outcomeA.wasStateChanged).isTrue()
        assertThat(outcomeA.wasEventShown).isTrue()

        // Update B (which requested no event) returns wasEventShown = false
        val outcomeB = deferredB.await() as SetAgentTaskResultModel.Outcome
        assertThat(outcomeB.wasStateChanged).isTrue()
        assertThat(outcomeB.wasEventShown).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_newUpdateWithInterrupt_interruptsPreviousAnimation() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val stateA = AgentTaskStateModel(addIcon, clickAction = fakeClickAction)
        val updateA = AgentTaskUpdateModel(state = stateA, event = null)

        // Send Update A (animated)
        testScope.async { underTest.setAgentTask(updateA) }

        // Verify A is showing
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(addIcon)

        // Send Update B with interrupt = true
        val stateB =
            AgentTaskStateModel(
                editIcon,
                clickAction = fakeClickAction,
                shouldInterruptPreviousAnimation = true,
            )
        val updateB = AgentTaskUpdateModel(state = stateB, event = null)
        val deferredB = testScope.async { underTest.setAgentTask(updateB) }

        // Verify B is now showing immediately (A's animation wait was interrupted)
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(editIcon)

        iconSceneRepository.onStateIconAnimationFinished(stateB.icon)
        deferredB.assertCompleted()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_newUpdateWithInterrupt_doesNotDismissActiveWhisperButSkipsItsState() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val stateA = AgentTaskStateModel(addIcon, fakeClickAction)
            val eventA =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel("Whisper A"),
                    background = null,
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val updateA = AgentTaskUpdateModel(state = stateA, event = eventA)

            // Send Update A (whisper + state)
            val deferredA = testScope.async { underTest.setAgentTask(updateA) }

            // Verify A's whisper is showing
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Whisper A")

            // Send Update B with interrupt = true (state-only)
            val stateB =
                AgentTaskStateModel(
                    editIcon,
                    clickAction = fakeClickAction,
                    shouldInterruptPreviousAnimation = true,
                )
            val updateB = AgentTaskUpdateModel(state = stateB, event = null)
            val deferredB = testScope.async { underTest.setAgentTask(updateB) }

            // Verify B's state is NOT showing yet (whisper is still active)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultState.icon)

            // Advance time to let A's whisper expire
            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)

            // Verify B's state is showing now (A's state was skipped, B showed after whisper)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)

            iconSceneRepository.onStateIconAnimationFinished(stateB.icon)
            deferredB.assertCompleted()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_newWhisperArrives_pendingStatesPreserved() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val stateA = AgentTaskStateModel(addIcon, clickAction = null)
        val eventA =
            AgentTaskEventModel(
                mainContent = EventMainContentModel("Whisper A"),
                clickAction = null,
            )
        val updateA = AgentTaskUpdateModel(state = stateA, event = eventA)

        val stateB = AgentTaskStateModel(editIcon, clickAction = null)
        val updateB = AgentTaskUpdateModel(state = stateB, event = null)

        val stateC = AgentTaskStateModel(deleteIcon, clickAction = null)
        val eventC =
            AgentTaskEventModel(
                mainContent = EventMainContentModel("Whisper C"),
                clickAction = null,
            )
        val updateC = AgentTaskUpdateModel(state = stateC, event = eventC)

        // Send Update A
        val deferredA = testScope.async { underTest.setAgentTask(updateA) }

        // Verify Whisper A is showing
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Whisper A")

        // Send Update B (state-only)
        val deferredB = testScope.async { underTest.setAgentTask(updateB) }

        // Send Update C - overrides Whisper A, but preserves State A & B
        val deferredC = testScope.async { underTest.setAgentTask(updateC) }

        // Verify Whisper C is showing now
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Whisper C")

        // All states are enqueued, none resolved yet
        deferredA.assertNotCompleted()
        deferredB.assertNotCompleted()
        deferredC.assertNotCompleted()

        // Let Whisper C expire
        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.milliseconds)

        // The scene transitions to Icon, and shows State A first
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(addIcon)
        deferredA.assertNotCompleted()

        // Complete A's animation
        iconSceneRepository.onStateIconAnimationFinished(stateA.icon)

        deferredA.assertCompleted()

        // Now State B should be showing
        assertThat(iconSceneRepository.icon).isEqualTo(editIcon)
        deferredB.assertNotCompleted()
        deferredC.assertNotCompleted()

        // Complete B's animation
        iconSceneRepository.onStateIconAnimationFinished(stateB.icon)

        deferredB.assertCompleted()

        // Now State C should be showing
        assertThat(iconSceneRepository.icon).isEqualTo(deleteIcon)
        deferredC.assertNotCompleted()

        // Complete C's animation
        iconSceneRepository.onStateIconAnimationFinished(stateC.icon)
        deferredC.assertCompleted()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_newWhisperOverridesActive_thenTaskCleared_correctCallbacksResumed() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val stateA = AgentTaskStateModel(addIcon, fakeClickAction)
            val eventA =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel("Whisper A"),
                    clickAction = null,
                )
            val updateA = AgentTaskUpdateModel(state = stateA, event = eventA)

            val stateB = AgentTaskStateModel(editIcon, fakeClickAction)
            val updateB = AgentTaskUpdateModel(state = stateB, event = null)

            val stateC = AgentTaskStateModel(deleteIcon, fakeClickAction)
            val eventC =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel("Whisper C"),
                    clickAction = null,
                )
            val updateC = AgentTaskUpdateModel(state = stateC, event = eventC)

            // 1. Send Update A
            val deferredA = testScope.async { underTest.setAgentTask(updateA) }

            advanceTimeBy(AgentIconConfig.Whisper.minDurationToBeConsideredShown + 1.milliseconds)

            // 2. Send Update B
            val deferredB = testScope.async { underTest.setAgentTask(updateB) }

            // 3. Send Update C (overrides Whisper A)
            val deferredC = testScope.async { underTest.setAgentTask(updateC) }

            // Verify Whisper C is showing now
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Whisper C")

            advanceTimeBy(AgentIconConfig.Whisper.minDurationToBeConsideredShown + 1.milliseconds)

            // None are completed yet
            deferredA.assertNotCompleted()
            deferredB.assertNotCompleted()
            deferredC.assertNotCompleted()

            // 4. Clear the agent task (simulating clearing or early dismissal of active Whisper C)
            underTest.resetAndTransitionToDefaultState()

            // Verify all deferreds are completed now
            deferredA.assertCompleted()
            deferredB.assertCompleted()
            deferredC.assertCompleted()

            // Outcomes:
            // C (active whisper's state) returns wasEventShown = true
            val outcomeC = deferredC.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcomeC.wasStateChanged).isFalse()
            assertThat(outcomeC.wasEventShown).isTrue()

            // B (no event) returns wasEventShown = false
            val outcomeB = deferredB.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcomeB.wasStateChanged).isFalse()
            assertThat(outcomeB.wasEventShown).isFalse()

            // A (overridden whisper's state) returns wasEventShown = true since it showed before
            // override
            val outcomeA = deferredA.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcomeA.wasStateChanged).isFalse()
            assertThat(outcomeA.wasEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_threeUpdatesInRapidSuccession_processedSequentially() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val stateA = AgentTaskStateModel(addIcon, clickAction = null)
        val updateA = AgentTaskUpdateModel(state = stateA, event = null)

        val stateB = AgentTaskStateModel(editIcon, clickAction = null)
        val updateB = AgentTaskUpdateModel(state = stateB, event = null)

        val stateC = AgentTaskStateModel(deleteIcon, clickAction = null)
        val updateC = AgentTaskUpdateModel(state = stateC, event = null)

        // Send Update A, B, and C in rapid succession
        val deferredA = testScope.async { underTest.setAgentTask(updateA) }
        val deferredB = testScope.async { underTest.setAgentTask(updateB) }
        val deferredC = testScope.async { underTest.setAgentTask(updateC) }

        // Verify Update A is processed immediately
        assertThat(iconSceneRepository.icon).isEqualTo(addIcon)
        deferredA.assertNotCompleted()
        deferredB.assertNotCompleted()
        deferredC.assertNotCompleted()

        // Finish animation A
        iconSceneRepository.onStateIconAnimationFinished(stateA.icon)

        // Verify Update A completed and Update B is processed
        deferredA.assertCompleted()
        assertThat(iconSceneRepository.icon).isEqualTo(editIcon)
        deferredB.assertNotCompleted()
        deferredC.assertNotCompleted()

        // Finish animation B
        iconSceneRepository.onStateIconAnimationFinished(stateB.icon)

        // Verify Update B completed and Update C is processed
        deferredB.assertCompleted()
        assertThat(iconSceneRepository.icon).isEqualTo(deleteIcon)
        deferredC.assertNotCompleted()

        // Finish animation C
        iconSceneRepository.onStateIconAnimationFinished(stateC.icon)

        deferredC.assertCompleted()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_threeUpdatesLastInterrupts_previousCancelledAndLastProcessed() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val stateA = AgentTaskStateModel(addIcon, clickAction = null)
            val updateA = AgentTaskUpdateModel(state = stateA, event = null)

            val stateB = AgentTaskStateModel(editIcon, clickAction = null)
            val updateB = AgentTaskUpdateModel(state = stateB, event = null)

            val stateC =
                AgentTaskStateModel(
                    package1DefaultIconModified,
                    clickAction = null,
                    shouldInterruptPreviousAnimation = true,
                )
            val updateC = AgentTaskUpdateModel(state = stateC, event = null)

            // Send Update A and B
            val deferredA = testScope.async { underTest.setAgentTask(updateA) }
            val deferredB = testScope.async { underTest.setAgentTask(updateB) }

            assertThat(iconSceneRepository.icon).isEqualTo(addIcon)
            deferredA.assertNotCompleted()
            deferredB.assertNotCompleted()

            // Send Update C (interrupts active Update A!)
            val deferredC = testScope.async { underTest.setAgentTask(updateC) }

            // Active Update A was interrupted, but was shown on screen before being dropped
            deferredA.assertCompleted()
            val resultA = deferredA.await() as SetAgentTaskResultModel.Outcome
            assertThat(resultA.wasStateChanged).isTrue()

            // Queued Update B was cleared from the queue upon Update C arrival
            deferredB.assertCompleted()
            val resultB = deferredB.await() as SetAgentTaskResultModel.Outcome
            assertThat(resultB.wasStateChanged).isFalse()

            // Verify Update C is processed immediately (on-screen)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIconModified)
            deferredC.assertNotCompleted()

            // Complete C's animation
            iconSceneRepository.onStateIconAnimationFinished(stateC.icon)

            deferredC.assertCompleted()
            val resultC = deferredC.await() as SetAgentTaskResultModel.Outcome
            assertThat(resultC.wasStateChanged).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_queueCapacityExceeded_evictsOldestBufferedUpdate() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        // Send 1 active + 9 buffered updates = 10 updates. All animated.
        val deferreds = mutableListOf<Deferred<SetAgentTaskResultModel>>()
        for (i in 1..10) {
            val state =
                AgentTaskStateModel(
                    UntrustedIconModel(
                        Icon.createWithResource(context, android.R.drawable.ic_menu_add),
                        "Icon $i",
                        "test_package",
                    ),
                    clickAction = null,
                )
            deferreds.add(
                testScope.async {
                    underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
                }
            )
        }

        // The 11th update causes the oldest buffered update (Icon 2) to be evicted
        val state11 = AgentTaskStateModel(editIcon, clickAction = null)
        val deferred11 = testScope.async {
            underTest.setAgentTask(AgentTaskUpdateModel(state = state11, event = null))
        }

        // Icon 2 was evicted with wasStateChanged = false
        deferreds[1].assertCompleted()
        val result2 = deferreds[1].await() as SetAgentTaskResultModel.Outcome
        assertThat(result2.wasStateChanged).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_interruptingRequestWhenQueueFull_clearsQueueAndSucceeds() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        // Send 10 animated updates to fill the queue.
        val deferreds = mutableListOf<Deferred<SetAgentTaskResultModel>>()
        for (i in 1..10) {
            val state =
                AgentTaskStateModel(
                    UntrustedIconModel(
                        Icon.createWithResource(context, android.R.drawable.ic_menu_add),
                        "Icon $i",
                        "test_package",
                    ),
                    clickAction = null,
                )
            deferreds.add(
                testScope.async {
                    underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
                }
            )
        }

        // Send 11th update with shouldInterruptPreviousAnimation = true
        val state11 =
            AgentTaskStateModel(
                editIcon,
                clickAction = null,
                shouldInterruptPreviousAnimation = true,
            )
        val deferred11 = testScope.async {
            underTest.setAgentTask(AgentTaskUpdateModel(state = state11, event = null))
        }

        // The 11th update should be active on screen
        assertThat(iconSceneRepository.icon).isEqualTo(editIcon)

        // WHEN the 11th icon finishes animating
        iconSceneRepository.onStateIconAnimationFinished(state11.icon)

        deferred11.assertCompleted()
        val result11 = deferred11.await()
        assertThat(result11).isInstanceOf(SetAgentTaskResultModel.Outcome::class.java)
        assertThat((result11 as SetAgentTaskResultModel.Outcome).wasStateChanged).isTrue()

        // Icon 1 (the interrupted active icon) was shown before being dropped
        deferreds[0].assertCompleted()
        val res1 = deferreds[0].await() as SetAgentTaskResultModel.Outcome
        assertThat(res1.wasStateChanged).isTrue()

        // All queued updates (Icons 2..10) were cleared from the queue with wasStateChanged = false
        for (i in 1..9) {
            deferreds[i].assertCompleted()
            val res = deferreds[i].await() as SetAgentTaskResultModel.Outcome
            assertThat(res.wasStateChanged).isFalse()
        }
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_staleAnimationCompletion_ignoredByRepository() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val stateA = AgentTaskStateModel(addIcon, clickAction = null)
        val updateA = AgentTaskUpdateModel(state = stateA, event = null)

        // Send Update A
        testScope.launch { underTest.setAgentTask(updateA) }

        assertThat(iconSceneRepository.icon).isEqualTo(addIcon)
        assertThat(iconSceneRepository.iconAnimatedAtLeastOnce).isFalse()

        // Advance time past fallback animation timeout to let the loop proceed
        advanceTimeBy(AgentIconConfig.Icon.animationTimeout + 1.milliseconds)

        // Send Update B
        val stateB = AgentTaskStateModel(editIcon, clickAction = null)
        val updateB = AgentTaskUpdateModel(state = stateB, event = null)
        testScope.launch { underTest.setAgentTask(updateB) }

        assertThat(iconSceneRepository.icon).isEqualTo(editIcon)
        assertThat(iconSceneRepository.iconAnimatedAtLeastOnce).isFalse()

        // Invoke stale callback for A
        iconSceneRepository.onStateIconAnimationFinished(stateA.icon)

        // Verify it was ignored (iconAnimatedAtLeastOnce remains false, loop still blocked on B)
        assertThat(iconSceneRepository.iconAnimatedAtLeastOnce).isFalse()

        // Invoke correct callback for B
        iconSceneRepository.onStateIconAnimationFinished(stateB.icon)

        // Verify it was processed correctly and rests on stateB
        assertThat(iconSceneRepository.isShowingDefaultState).isFalse()
        assertThat(iconSceneRepository.icon).isEqualTo(stateB.icon)
        assertThat(iconSceneRepository.iconAnimatedAtLeastOnce).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun showingWhisperAndQueue_disableSetting_clearsUIAndTransitionsToGone() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val stateA = AgentTaskStateModel(addIcon, clickAction = null)
        val eventA =
            AgentTaskEventModel(
                mainContent = EventMainContentModel("Whisper A"),
                clickAction = null,
            )
        val updateA = AgentTaskUpdateModel(state = stateA, event = eventA)

        val stateB = AgentTaskStateModel(editIcon, clickAction = null)
        val updateB = AgentTaskUpdateModel(state = stateB, event = null)

        val deferredA = testScope.async { underTest.setAgentTask(updateA) }

        val deferredB = testScope.async { underTest.setAgentTask(updateB) }

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        advanceTimeBy(AgentIconConfig.Whisper.minDurationToBeConsideredShown + 1.milliseconds)

        // WHEN the user disables the setting
        disableAgentIconSetting()

        // THEN the UI immediately transitions to Gone
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)

        // THEN both callbacks are completed with no state changes and no event shown
        deferredA.assertCompleted()
        deferredB.assertCompleted()

        val outcomeA = deferredA.await() as SetAgentTaskResultModel.Outcome
        assertThat(outcomeA.wasStateChanged).isFalse()
        assertThat(outcomeA.wasEventShown).isTrue()

        val outcomeB = deferredB.await() as SetAgentTaskResultModel.Outcome
        assertThat(outcomeB.wasStateChanged).isFalse()
        assertThat(outcomeB.wasEventShown).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun showingWhisperAndQueue_assistantPackageChanged_clearsOnDemandAndShowsNewDefault() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val stateA = AgentTaskStateModel(addIcon, clickAction = null)
            val eventA =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel("Whisper A"),
                    clickAction = null,
                )
            val updateA = AgentTaskUpdateModel(state = stateA, event = eventA)

            val stateB = AgentTaskStateModel(editIcon, clickAction = null)
            val updateB = AgentTaskUpdateModel(state = stateB, event = null)

            val deferredA = testScope.async { underTest.setAgentTask(updateA) }

            val deferredB = testScope.async { underTest.setAgentTask(updateB) }

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

            // WHEN the default agent changes to a different package
            underTest.setDefaultAgentState(package2DefaultState)

            // THEN the UI immediately transitions to the new default icon
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package2DefaultIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isTrue()

            // THEN both callbacks are completed
            deferredA.assertCompleted()
            deferredB.assertCompleted()

            val outcomeA = deferredA.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcomeA.wasStateChanged).isFalse()
            assertThat(outcomeA.wasEventShown).isFalse()

            val outcomeB = deferredB.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcomeB.wasStateChanged).isFalse()
            assertThat(outcomeB.wasEventShown).isFalse()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun showingWhisperAndQueue_setAgentTaskNull_resetsToDefaultIcon() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val stateA = AgentTaskStateModel(addIcon, clickAction = null)
        val eventA =
            AgentTaskEventModel(
                mainContent = EventMainContentModel("Whisper A"),
                clickAction = null,
            )
        val updateA = AgentTaskUpdateModel(state = stateA, event = eventA)

        val stateB = AgentTaskStateModel(editIcon, clickAction = null)
        val updateB = AgentTaskUpdateModel(state = stateB, event = null)

        val deferredA = testScope.async { underTest.setAgentTask(updateA) }

        val deferredB = testScope.async { underTest.setAgentTask(updateB) }

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)

        // WHEN a null update is sent
        underTest.setAgentTask(null)

        // THEN the UI immediately transitions back to the default icon
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isTrue()

        // THEN both callbacks are completed
        deferredA.assertCompleted()
        deferredB.assertCompleted()

        // Whisper A was showing, so wasEventShown = true
        val outcomeA = deferredA.await() as SetAgentTaskResultModel.Outcome
        assertThat(outcomeA.wasStateChanged).isFalse()
        assertThat(outcomeA.wasEventShown).isFalse()

        // State B was in queue, so wasEventShown = false
        val outcomeB = deferredB.await() as SetAgentTaskResultModel.Outcome
        assertThat(outcomeB.wasStateChanged).isFalse()
        assertThat(outcomeB.wasEventShown).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskWithEvent_whisperSuppressed_showsIconInsteadOfWhisper() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        // Suppress whispers
        fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
        runCurrent()

        val state = AgentTaskStateModel(editIcon, fakeClickAction)
        val event =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Suppressed text"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )

        val deferredResult = testScope.async {
            underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = event))
        }

        // While whisper is suppressed from the start, it shows the task state icon
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(editIcon)

        // WHEN the whisper times out (meaning it can't be shown anymore)
        advanceTimeBy(AgentIconConfig.Whisper.Task.timeout + 1.seconds + 1.milliseconds)

        // THEN it stays resting on the task icon
        assertThat(iconSceneRepository.icon).isEqualTo(editIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

        deferredResult.assertCompleted()
        val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
        assertThat(outcome.wasEventShown).isFalse()
        assertThat(outcome.wasStateChanged).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun suppressionChanged_whenNotWhispering_doesNotChangeScene() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val state = AgentTaskStateModel(editIcon, fakeClickAction)
        testScope.launch {
            underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = null))
        }

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(editIcon)

        // Suppress whispers while in resting Icon scene
        fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
        runCurrent()

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(editIcon)

        // Unsuppress whispers
        fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = false
        runCurrent()

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(editIcon)

        // Advance time to verify no whisper or icon reset occurs while active
        advanceTimeBy(1.seconds)

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(editIcon)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskWithEvent_suppressedWhileWhispering_transitionsToIconImmediately() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Whisper text"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val state = AgentTaskStateModel(editIcon, fakeClickAction)

            val deferredResult = testScope.async {
                underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = event))
            }

            // Shows whisper initially
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Whisper text")

            advanceTimeBy(AgentIconConfig.Whisper.minDurationToBeConsideredShown + 1.milliseconds)

            // Suppress whisper during the task (after it was shown the first time)
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
            runCurrent()

            // Because it was shown the first time, it transitions to Icon showing the task icon
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)

            advanceTimeBy(AgentIconConfig.Whisper.Task.timeout + 1.milliseconds)

            advanceTimeBy(AgentIconConfig.Icon.animationTimeout + 1.milliseconds)

            deferredResult.assertCompleted()
            val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcome.wasEventShown).isTrue()
            assertThat(outcome.wasStateChanged).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTaskWithEvent_suppressedAtStart_thenUnsuppressed_showsTaskIconWhenSuppressedAgain() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            // Suppress at start
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
            runCurrent()

            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Whisper text"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )
            val state = AgentTaskStateModel(editIcon, fakeClickAction)

            val deferredResult = testScope.async {
                underTest.setAgentTask(AgentTaskUpdateModel(state = state, event = event))
            }

            // While suppressed at start, state icon is shown
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)

            // WHEN unsuppressed
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = false
            runCurrent()

            // THEN transitions to ShortWhisper
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Whisper text")

            advanceTimeBy(AgentIconConfig.Whisper.minDurationToBeConsideredShown + 1.milliseconds)

            // WHEN suppressed again (after being shown the first time)
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
            runCurrent()

            // THEN transitions to Icon scene resting on task state icon
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(editIcon)
            assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

            // WHEN the task finishes
            advanceTimeBy(AgentIconConfig.Whisper.Task.timeout + 1.milliseconds)

            deferredResult.assertCompleted()
            val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcome.wasEventShown).isTrue()
            assertThat(outcome.wasStateChanged).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_eventOnly_whisperSuppressed_transitionsToDefaultIconAndBack() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Whisper text"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )

            val deferredResult = testScope.async {
                underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = event))
            }

            // Shows whisper initially
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Whisper text")

            // Suppress 1s into the whisper
            advanceTimeBy(1.seconds)
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
            runCurrent()

            // Transitions to resting scene (default icon)
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)

            // Unsuppress 1s later
            advanceTimeBy(1.seconds)
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = false
            runCurrent()

            // Transitions back to whisper scene
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Whisper text")

            // Wait until the whisper completes
            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration + 1.seconds + 1.milliseconds)

            // Returns to default icon and reports outcome
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            deferredResult.assertCompleted()
            val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
            assertThat(outcome.wasEventShown).isTrue()
            assertThat(outcome.wasStateChanged).isFalse()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun publishContextualEvent_whisperSuppressed_transitionsToShortWhisperOnUnsuppression() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            // Suppress before contextual event is published
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
            runCurrent()

            val event =
                AgentContextualEventModel(
                    mainContent = EventMainContentModel(text = "Contextual Text"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                    contentDescription = "content description",
                )

            val deferredResult = testScope.async { underTest.publishContextualEvent(event) }

            // Stays on default icon while suppressed
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)

            // WHEN unsuppressed
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = false
            runCurrent()

            // THEN transitions to ShortWhisper showing contextual event text
            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Contextual Text")
            deferredResult.assertNotCompleted()

            // WHEN contextual event finishes
            advanceTimeBy(AgentIconConfig.Whisper.Contextual.defaultDuration * 2 + 1.milliseconds)

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
            deferredResult.assertCompletedWithTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_whisperSuppressed_settingDisabled_clearsAllAndTransitionsToGone() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.setDefaultAgentState(package1DefaultState)

            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
            runCurrent()

            val event =
                AgentTaskEventModel(
                    mainContent = EventMainContentModel(text = "Suppressed text"),
                    clickAction = EventClickAction.PendingIntent(fakeClickAction),
                )

            val deferredResult = testScope.async {
                underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = event))
            }

            // Disable setting while suppressed
            disableAgentIconSetting()

            assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Gone)
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun dismissWhisper_contextualEvent_transitionsToIconSceneWithDefaultIcon() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val event =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Contextual Text"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )

        val deferredResult = testScope.async { underTest.publishContextualEvent(event) }

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Contextual Text")

        // WHEN whisper is dismissed
        underTest.dismissWhisper()

        // THEN transitions back to Icon scene
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(package1DefaultIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isTrue()

        // THEN callbacks are invoked
        assertThat(deferredResult.isCompleted).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun dismissWhisper_taskStateAndEvent_transitionsToIconSceneWithNewState() = kosmos.runTest {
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

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

        // WHEN whisper is dismissed
        underTest.dismissWhisper()

        // THEN transitions back to Icon scene, showing the new task state icon
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(addIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

        // THEN state icon animation finishes and callbacks are invoked
        iconSceneRepository.onStateIconAnimationFinished(addIcon)

        assertThat(deferredResult.isCompleted).isTrue()
        val outcome = deferredResult.await() as SetAgentTaskResultModel.Outcome
        assertThat(outcome.wasStateChanged).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun dismissWhisper_withQueuedState_transitionsToIconSceneWithQueuedState() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val stateWithEvent = AgentTaskStateModel(addIcon, fakeClickAction)
        val event =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event Text"),
                background = null,
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )

        val deferredEventResult = testScope.async {
            underTest.setAgentTask(AgentTaskUpdateModel(state = stateWithEvent, event = event))
        }

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Event Text")

        // Queue a task state while whisper is active
        val queuedState = AgentTaskStateModel(editIcon, fakeClickAction)
        val deferredStateResult = testScope.async {
            underTest.setAgentTask(AgentTaskUpdateModel(state = queuedState, event = null))
        }

        // Stays on whisper
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(deferredStateResult.isCompleted).isFalse()

        // WHEN whisper is dismissed
        underTest.dismissWhisper()

        // THEN transitions to Icon scene showing the first queued icon
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(addIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

        // THEN transitions to the second queued icon
        iconSceneRepository.onStateIconAnimationFinished(addIcon)

        // THEN the first callback is completed
        assertThat(deferredEventResult.isCompleted).isTrue()
        val eventOutcome = deferredEventResult.await() as SetAgentTaskResultModel.Outcome
        assertThat(eventOutcome.wasStateChanged).isTrue()

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.Icon)
        assertThat(iconSceneRepository.icon).isEqualTo(editIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isFalse()

        // Finish animation of the second queued icon
        iconSceneRepository.onStateIconAnimationFinished(editIcon)

        // THEN the second callback is completed
        assertThat(deferredStateResult.isCompleted).isTrue()
        val stateOutcome = deferredStateResult.await() as SetAgentTaskResultModel.Outcome
        assertThat(stateOutcome.wasStateChanged).isTrue()
        assertThat(stateOutcome.wasEventShown).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun dismissWhisper_withQueuedWhisper_advancesToNextWhisper() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.setDefaultAgentState(package1DefaultState)

        val taskEvent =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Active Task Whisper"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )
        val contextualEvent =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Queued Contextual Whisper"),
                clickAction = EventClickAction.PendingIntent(fakeClickAction),
            )

        val taskDeferred = testScope.async {
            underTest.setAgentTask(AgentTaskUpdateModel(state = null, event = taskEvent))
        }

        val contextualDeferred = testScope.async {
            underTest.publishContextualEvent(contextualEvent)
        }

        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Active Task Whisper")
        contextualDeferred.assertNotCompleted()

        // WHEN active whisper is dismissed
        underTest.dismissWhisper()

        // THEN only the active whisper is dismissed, and queued contextual whisper is displayed
        assertThat(underTest.stlState.currentScene).isEqualTo(AgentIconStl.Scenes.ShortWhisper)
        assertThat(shortWhisperSceneRepository.mainContent?.text)
            .isEqualTo("Queued Contextual Whisper")
        contextualDeferred.assertNotCompleted()
    }

    companion object {
        private const val PACKAGE_ONE = "package.one"
        private const val PACKAGE_TWO = "package.two"
    }
}
