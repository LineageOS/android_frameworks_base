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

import android.agenticon.AgentTaskOutcome
import android.content.mockPackageManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.RemoteException
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.statusbar.IAgentStateScreenLocationCallback
import com.android.internal.statusbar.IAgentTaskCallback
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.data.repository.iconSceneRepository
import com.android.systemui.agenticon.data.repository.setAgentIconClickable
import com.android.systemui.agenticon.data.repository.setAgentIconSupported
import com.android.systemui.agenticon.data.repository.shortWhisperSceneRepository
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.createAgentTaskEvent
import com.android.systemui.agenticon.shared.createAgentTaskState
import com.android.systemui.agenticon.shared.createAgentTaskUpdate
import com.android.systemui.agenticon.shared.createIcon
import com.android.systemui.agenticon.shared.createPendingIntent
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.AppEgressModel
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.commandqueue.fakeCommandQueuePodInterface
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconApiInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmosNew().apply { setAgentIconSupported(true) }

    private val Kosmos.underTest by Kosmos.Fixture { agentIconApiInteractor }

    @Before
    fun setUp() {
        whenever(kosmos.mockPackageManager.getApplicationInfo(any<String>(), any<Int>()))
            .thenThrow(PackageManager.NameNotFoundException())
    }

    private class FakeAgentTaskCallback : IAgentTaskCallback.Stub() {
        var outcome: AgentTaskOutcome? = null
        var error: String? = null

        override fun onResult(outcome: AgentTaskOutcome?) {
            this.outcome = outcome
        }

        override fun onError(message: String?) {
            this.error = message
        }
    }

    private class FakeAgentStateScreenLocationCallback : IAgentStateScreenLocationCallback.Stub() {
        var bounds: Rect? = null
        var isCalled: Boolean = false

        override fun onResult(bounds: Rect?) {
            this.bounds = bounds
            this.isCalled = true
        }
    }

    @Test
    @DisableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun start_flagDisabled_doesNotRegisterCallback() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()

        assertThat(fakeCommandQueuePodInterface.callbacks).isEmpty()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun start_flagEnabled_registersCallback() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()

        assertThat(fakeCommandQueuePodInterface.callbacks).hasSize(1)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun start_flagEnabled_featureDisabled_doesNotRegisterCallback() = kosmos.runTest {
        setAgentIconSupported(false)
        enableAgentIconSetting()
        underTest.start()

        assertThat(fakeCommandQueuePodInterface.callbacks).isEmpty()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_nullStateAndEvent_iconIsDefault_whisperIsNull() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        val update = createAgentTaskUpdate(state = null, event = null)
        val callback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = callback,
            packageName = "pkg",
            userId = 0,
        )

        assertThat(iconSceneRepository.icon).isEqualTo(defaultAgentIcon)
        assertThat(shortWhisperSceneRepository.mainContent).isNull()

        assertThat(callback.outcome).isNotNull()
        assertThat(callback.outcome!!.isStateChanged).isFalse()
        assertThat(callback.outcome!!.isEventShown).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_nullStateAndEvent_afterStateSet_noChanges() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        val icon = createIcon(context)
        val pendingIntent = createPendingIntent(context)
        val userId = 0
        val state =
            createAgentTaskState(
                context,
                icon = icon,
                contentDescription = "desc",
                clickAction = pendingIntent,
            )
        fakeCommandQueuePodInterface.setAgentTask(
            request = createAgentTaskUpdate(state = state, event = null),
            callback = FakeAgentTaskCallback(),
            packageName = "pkg",
            userId = 0,
        )

        val update = createAgentTaskUpdate(state = null, event = null)
        val callback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = callback,
            packageName = "pkg",
            userId = userId,
        )

        assertThat(iconSceneRepository.icon)
            .isEqualTo(UntrustedIconModel(icon, "desc", "pkg", userId))
        assertThat(shortWhisperSceneRepository.mainContent).isNull()

        assertThat(callback.outcome).isNotNull()
        assertThat(callback.outcome!!.isStateChanged).isFalse()
        assertThat(callback.outcome!!.isEventShown).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withStateOnly_onlyIconRepoUpdated_notClickable() = kosmos.runTest {
        setAgentIconClickable(false)
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        val icon = createIcon(context)
        val pendingIntent = createPendingIntent(context)
        val state =
            createAgentTaskState(
                context,
                icon = icon,
                contentDescription = "desc",
                clickAction = pendingIntent,
            )
        val update = createAgentTaskUpdate(state = state, event = null)
        val callback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = callback,
            packageName = "pkg",
            userId = 0,
        )

        assertThat(iconSceneRepository.icon).isNotNull()
        val receivedIcon = iconSceneRepository.icon!!
        assertThat(receivedIcon.icon).isEqualTo(icon)
        assertThat(receivedIcon.appPackageName).isEqualTo("pkg")
        assertThat(receivedIcon.contentDescription).isEqualTo("desc")
        assertThat(iconSceneRepository.clickIntent).isNull()

        assertThat(shortWhisperSceneRepository.mainContent).isNull()

        iconSceneRepository.onStateIconAnimationFinished(iconSceneRepository.icon)
        runCurrent()

        assertThat(callback.outcome).isNotNull()
        assertThat(callback.outcome!!.isStateChanged).isTrue()
        assertThat(callback.outcome!!.isEventShown).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withStateOnly_onlyIconRepoUpdated_clickable() = kosmos.runTest {
        setAgentIconClickable(true)
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        val icon = createIcon(context)
        val pendingIntent = createPendingIntent(context)
        val state =
            createAgentTaskState(
                context,
                icon = icon,
                contentDescription = "desc",
                clickAction = pendingIntent,
            )
        val update = createAgentTaskUpdate(state = state, event = null)
        val callback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = callback,
            packageName = "pkg",
            userId = 0,
        )

        assertThat(iconSceneRepository.icon).isNotNull()
        val receivedIcon = iconSceneRepository.icon!!
        assertThat(receivedIcon.icon).isEqualTo(icon)
        assertThat(receivedIcon.appPackageName).isEqualTo("pkg")
        assertThat(receivedIcon.contentDescription).isEqualTo("desc")
        assertThat(iconSceneRepository.clickIntent).isEqualTo(pendingIntent)

        assertThat(shortWhisperSceneRepository.mainContent).isNull()

        iconSceneRepository.onStateIconAnimationFinished(iconSceneRepository.icon)
        runCurrent()

        assertThat(callback.outcome).isNotNull()
        assertThat(callback.outcome!!.isStateChanged).isTrue()
        assertThat(callback.outcome!!.isEventShown).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_propagatesShouldLoopAnimation() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        val state = createAgentTaskState(context, shouldLoopAnimation = true)
        fakeCommandQueuePodInterface.setAgentTask(
            request = createAgentTaskUpdate(state = state, event = null),
            callback = FakeAgentTaskCallback(),
            packageName = "pkg",
            userId = 0,
        )

        assertThat(iconSceneRepository.shouldLoopAnimation).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withEventOnly_onlyWhisperRepoUpdated_nullBackground_notClickable() =
        kosmos.runTest {
            setAgentIconClickable(false)
            enableAgentIconSetting()
            underTest.start()
            realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

            val pendingIntent = createPendingIntent(context)
            val event =
                createAgentTaskEvent(
                    context,
                    text = "text",
                    textBackground = null,
                    clickAction = pendingIntent,
                )
            val update = createAgentTaskUpdate(event = event, state = null)
            val callback = FakeAgentTaskCallback()
            fakeCommandQueuePodInterface.setAgentTask(
                request = update,
                callback = callback,
                packageName = "pkg",
                userId = 0,
            )

            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("text")
            assertThat(shortWhisperSceneRepository.clickAction).isNull()
            assertThat(shortWhisperSceneRepository.background).isNull()

            assertThat(iconSceneRepository.icon).isEqualTo(defaultAgentIcon)

            // Immediately, we get no callback because we're waiting for the whisper to expire
            assertThat(callback.outcome).isNull()

            // WHEN the whisper has expired
            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration)
            runCurrent()

            // THEN the callback is invoked
            assertThat(callback.outcome).isNotNull()
            assertThat(callback.outcome!!.isStateChanged).isFalse()
            assertThat(callback.outcome!!.isEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withEventOnly_onlyWhisperRepoUpdated_nullBackground_clickable() =
        kosmos.runTest {
            setAgentIconClickable(true)
            enableAgentIconSetting()
            underTest.start()
            realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

            val pendingIntent = createPendingIntent(context)
            val event =
                createAgentTaskEvent(
                    context,
                    text = "text",
                    textBackground = null,
                    clickAction = pendingIntent,
                )
            val update = createAgentTaskUpdate(event = event, state = null)
            val callback = FakeAgentTaskCallback()
            fakeCommandQueuePodInterface.setAgentTask(
                request = update,
                callback = callback,
                packageName = "pkg",
                userId = 0,
            )

            assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("text")
            assertThat(shortWhisperSceneRepository.clickAction)
                .isEqualTo(EventClickAction.PendingIntent(pendingIntent))
            assertThat(shortWhisperSceneRepository.background).isNull()
            assertThat(shortWhisperSceneRepository.appName).isEqualTo("pkg")

            assertThat(iconSceneRepository.icon).isEqualTo(defaultAgentIcon)

            // Immediately, we get no callback because we're waiting for the whisper to expire
            assertThat(callback.outcome).isNull()

            // WHEN the whisper has expired
            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration)
            runCurrent()

            // THEN the callback is invoked
            assertThat(callback.outcome).isNotNull()
            assertThat(callback.outcome!!.isStateChanged).isFalse()
            assertThat(callback.outcome!!.isEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_validApplicationInfo_setsAppNameFromLabel() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        val appInfo = ApplicationInfo().apply { packageName = "com.example.app" }
        doReturn(appInfo)
            .whenever(kosmos.mockPackageManager)
            .getApplicationInfo(eq("com.example.app"), any<Int>())
        doReturn("Example App Name")
            .whenever(kosmos.mockPackageManager)
            .getApplicationLabel(appInfo)

        val event = createAgentTaskEvent(context, text = "text")
        val update = createAgentTaskUpdate(event = event, state = null)
        val callback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = callback,
            packageName = "com.example.app",
            userId = 0,
        )

        assertThat(shortWhisperSceneRepository.appName).isEqualTo("Example App Name")
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withEventOnly_onlyWhisperRepoUpdated_withBackground() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        val background = createIcon(context)
        val event = createAgentTaskEvent(context, textBackground = background)
        val update = createAgentTaskUpdate(event = event)
        val callback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = callback,
            packageName = "pkg",
            userId = 0,
        )

        assertThat(shortWhisperSceneRepository.background).isNotNull()
        val receivedBackground = shortWhisperSceneRepository.background!!
        assertThat(receivedBackground.icon).isEqualTo(background)
        assertThat(receivedBackground.appPackageName).isEqualTo("pkg")
        assertThat(receivedBackground.contentDescription).isNull()
        assertThat(shortWhisperSceneRepository.appName).isEqualTo("pkg")

        assertThat(iconSceneRepository.icon).isEqualTo(defaultAgentIcon)

        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration)
        runCurrent()

        assertThat(callback.outcome).isNotNull()
        assertThat(callback.outcome!!.isStateChanged).isFalse()
        assertThat(callback.outcome!!.isEventShown).isTrue()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withEventOnly_onlyWhisperRepoUpdated_withLeadingIcon() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        val whisperStartIcon = createIcon(context)
        val event = createAgentTaskEvent(context, leadingIcons = listOf(whisperStartIcon))
        val update = createAgentTaskUpdate(event = event)
        val callback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = callback,
            packageName = "pkg",
            userId = 0,
        )

        assertThat(shortWhisperSceneRepository.mainContent?.leadingIcons).isNotEmpty()
        val receivedStartIcon = shortWhisperSceneRepository.mainContent!!.leadingIcons.first()
        assertThat(receivedStartIcon.icon).isEqualTo(whisperStartIcon)
        assertThat(receivedStartIcon.appPackageName).isEqualTo("pkg")
        assertThat(receivedStartIcon.contentDescription).isNull()
        assertThat(shortWhisperSceneRepository.appName).isEqualTo("pkg")
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withEventOnly_onlyWhisperRepoUpdated_withTrailingIcon() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        val whisperEndIcon = createIcon(context)
        val event = createAgentTaskEvent(context, trailingIcons = listOf(whisperEndIcon))
        val update = createAgentTaskUpdate(event = event)
        val callback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = callback,
            packageName = "pkg",
            userId = 0,
        )

        assertThat(shortWhisperSceneRepository.mainContent?.trailingIcons).isNotEmpty()
        val receivedEndIcon = shortWhisperSceneRepository.mainContent!!.trailingIcons.first()
        assertThat(receivedEndIcon.icon).isEqualTo(whisperEndIcon)
        assertThat(receivedEndIcon.appPackageName).isEqualTo("pkg")
        assertThat(receivedEndIcon.contentDescription).isNull()
        assertThat(shortWhisperSceneRepository.appName).isEqualTo("pkg")
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withEventOnly_onlyWhisperRepoUpdated_noText_withLeadingAndTrailingIcon() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.start()
            realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

            val whisperStartIcon = createIcon(context)
            val whisperEndIcon = createIcon(context)
            val event =
                createAgentTaskEvent(
                    context,
                    text = null,
                    leadingIcons = listOf(whisperStartIcon),
                    trailingIcons = listOf(whisperEndIcon),
                )
            val update = createAgentTaskUpdate(event = event)
            val callback = FakeAgentTaskCallback()
            fakeCommandQueuePodInterface.setAgentTask(
                request = update,
                callback = callback,
                packageName = "pkg",
                userId = 0,
            )

            assertThat(shortWhisperSceneRepository.mainContent?.leadingIcons).isNotEmpty()
            val receivedStartIcon = shortWhisperSceneRepository.mainContent!!.leadingIcons.first()
            assertThat(receivedStartIcon.icon).isEqualTo(whisperStartIcon)
            assertThat(receivedStartIcon.appPackageName).isEqualTo("pkg")
            assertThat(receivedStartIcon.contentDescription).isNull()

            assertThat(shortWhisperSceneRepository.mainContent?.trailingIcons).isNotEmpty()
            val receivedEndIcon = shortWhisperSceneRepository.mainContent!!.trailingIcons.first()
            assertThat(receivedEndIcon.icon).isEqualTo(whisperEndIcon)
            assertThat(receivedEndIcon.appPackageName).isEqualTo("pkg")
            assertThat(receivedEndIcon.contentDescription).isNull()

            assertThat(shortWhisperSceneRepository.mainContent?.text).isNull()
            assertThat(shortWhisperSceneRepository.appName).isEqualTo("pkg")
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withStateAndEvent_bothReposUpdated_andBothOutcomeValuesTrue() =
        kosmos.runTest {
            enableAgentIconSetting()
            underTest.start()
            realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

            val state = createAgentTaskState(context)
            val event = createAgentTaskEvent(context)
            val update = createAgentTaskUpdate(state = state, event = event)
            val callback = FakeAgentTaskCallback()
            fakeCommandQueuePodInterface.setAgentTask(
                request = update,
                callback = callback,
                packageName = "pkg",
                userId = 0,
            )

            assertThat(iconSceneRepository.icon).isNotNull()
            assertThat(shortWhisperSceneRepository.mainContent?.text).isNotNull()
            assertThat(shortWhisperSceneRepository.appName).isEqualTo("pkg")

            // Immediately, we get no callback because we're waiting for the whisper to expire
            assertThat(callback.outcome).isNull()

            // WHEN the whisper has expired
            advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration)
            runCurrent()

            // AND the state icon finishes animating
            iconSceneRepository.onStateIconAnimationFinished(iconSceneRepository.icon)
            runCurrent()

            // THEN the callback is invoked with both values set to true
            assertThat(callback.outcome).isNotNull()
            assertThat(callback.outcome!!.isStateChanged).isTrue()
            assertThat(callback.outcome!!.isEventShown).isTrue()
        }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun event_nextEventInterrupts_firstOneGetsShownOutcome() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        val firstEvent = createAgentTaskEvent(context, "First event")
        val firstUpdate = createAgentTaskUpdate(event = firstEvent)
        val firstCallback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = firstUpdate,
            callback = firstCallback,
            packageName = "pkg",
            userId = 0,
        )

        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("First event")
        assertThat(shortWhisperSceneRepository.appName).isEqualTo("pkg")
        assertThat(firstCallback.outcome).isNull()
        assertThat(firstCallback.error).isNull()

        advanceTimeBy(2.seconds)
        runCurrent()

        val secondEvent = createAgentTaskEvent(context, "Second event")
        val secondUpdate = createAgentTaskUpdate(event = secondEvent)
        val secondCallback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = secondUpdate,
            callback = secondCallback,
            packageName = "pkg",
            userId = 0,
        )

        runCurrent()
        assertThat(shortWhisperSceneRepository.mainContent?.text).isEqualTo("Second event")
        assertThat(shortWhisperSceneRepository.appName).isEqualTo("pkg")
        assertThat(firstCallback.outcome!!.isEventShown).isTrue()
        assertThat(firstCallback.error).isNull()

        assertThat(secondCallback.outcome).isNull()
        assertThat(secondCallback.error).isNull()

        advanceTimeBy(AgentIconConfig.Whisper.Task.defaultDuration)
        runCurrent()
        assertThat(secondCallback.outcome!!.isEventShown).isTrue()
        assertThat(secondCallback.error).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_butNoDefault_callbackGetsError() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(null)

        val update = createAgentTaskUpdate(state = createAgentTaskState(context), event = null)
        val callback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = callback,
            packageName = "pkg",
            userId = 0,
        )

        assertThat(callback.error).isNotNull()
        assertThat(callback.outcome).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_null_revertsToDefault() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        // First set up with a non-default state
        val state = createAgentTaskState(context)
        val update = createAgentTaskUpdate(state = state)
        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = FakeAgentTaskCallback(),
            packageName = "pkg",
            userId = 0,
        )

        assertThat(iconSceneRepository.icon).isNotNull()
        assertThat(iconSceneRepository.isShowingDefaultState).isFalse()
        val receivedIcon = iconSceneRepository.icon!!
        assertThat(receivedIcon.icon).isEqualTo(state.icon)

        val callback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = null,
            callback = callback,
            packageName = "pkg",
            userId = 0,
        )

        assertThat(iconSceneRepository.icon).isEqualTo(defaultAgentIcon)
        assertThat(iconSceneRepository.isShowingDefaultState).isTrue()
        assertThat(callback.outcome).isNotNull()
        assertThat(callback.outcome!!.isStateChanged).isTrue()
        assertThat(callback.outcome!!.isEventShown).isFalse()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun getAgentStateScreenLocation_returnsBoundsFromRepo() = kosmos.runTest {
        underTest.start()
        val bounds = Rect(10, 20, 30, 40)
        iconSceneRepository.updateAgentIconBounds(displayId = 0, bounds = bounds)

        val callback = FakeAgentStateScreenLocationCallback()
        fakeCommandQueuePodInterface.getAgentStateScreenLocation(displayId = 0, callback = callback)

        assertThat(callback.isCalled).isTrue()
        assertThat(callback.bounds).isEqualTo(bounds)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun getAgentStateScreenLocation_unmappedDisplay_returnsNull() = kosmos.runTest {
        underTest.start()
        iconSceneRepository.updateAgentIconBounds(displayId = 0, bounds = Rect(10, 20, 30, 40))

        val callback = FakeAgentStateScreenLocationCallback()
        fakeCommandQueuePodInterface.getAgentStateScreenLocation(displayId = 2, callback = callback)

        assertThat(callback.isCalled).isTrue()
        assertThat(callback.bounds).isNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun getAgentStateScreenLocation_multipleDisplays_returnsCorrectBounds() = kosmos.runTest {
        underTest.start()
        val primaryBounds = Rect(0, 0, 100, 100)
        val secondaryBounds = Rect(200, 200, 300, 300)
        iconSceneRepository.updateAgentIconBounds(displayId = 0, bounds = primaryBounds)
        iconSceneRepository.updateAgentIconBounds(displayId = 2, bounds = secondaryBounds)

        val primaryCallback = FakeAgentStateScreenLocationCallback()
        fakeCommandQueuePodInterface.getAgentStateScreenLocation(
            displayId = 0,
            callback = primaryCallback,
        )
        val secondaryCallback = FakeAgentStateScreenLocationCallback()
        fakeCommandQueuePodInterface.getAgentStateScreenLocation(
            displayId = 2,
            callback = secondaryCallback,
        )

        assertThat(primaryCallback.isCalled).isTrue()
        assertThat(primaryCallback.bounds).isEqualTo(primaryBounds)
        assertThat(secondaryCallback.isCalled).isTrue()
        assertThat(secondaryCallback.bounds).isEqualTo(secondaryBounds)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun pccEgress_egressSet() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        val userId = selectedUserInteractor.getSelectedUserId()

        fakeCommandQueuePodInterface.notePccAppEgress("pkg", userId)

        assertThat(agentEgressInteractor.egress).isEqualTo(AppEgressModel.Egress("pkg", userId))
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withStateAndEvent_differentUser_error() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        val otherUser = defaultAgentIconState.userId + 1

        val state = createAgentTaskState(context)
        val event = createAgentTaskEvent(context)
        val update = createAgentTaskUpdate(state = state, event = event)
        val callback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = callback,
            packageName = "pkg",
            userId = otherUser,
        )

        assertThat(iconSceneRepository.icon).isEqualTo(defaultAgentIconState.icon)
        assertThat(shortWhisperSceneRepository.mainContent?.text).isNull()
        assertThat(callback.error).isNotNull()
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_callbackThrowsRemoteException_noCrash() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)
        val throwingCallback =
            object : IAgentTaskCallback.Stub() {
                override fun onResult(result: AgentTaskOutcome?) {
                    throw RemoteException()
                }

                override fun onError(error: String?) {
                    throw RemoteException()
                }
            }
        val state = createAgentTaskState(context)
        val update = createAgentTaskUpdate(state = state, event = null)

        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = throwingCallback,
            packageName = "pkg",
            userId = defaultAgentIconState.userId,
        )
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withEvent_setsInstanceIdForEvent() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        val event = createAgentTaskEvent(context)
        val update = createAgentTaskUpdate(event = event)
        val callback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = callback,
            packageName = "pkg",
            userId = 0,
        )

        assertThat(shortWhisperSceneRepository.instanceId?.id).isGreaterThan(0)
    }

    @Test
    @EnableFlags(StatusBarAgentIcon.FLAG_NAME)
    fun setAgentTask_withEvent_twice_setsDifferentInstanceIds() = kosmos.runTest {
        enableAgentIconSetting()
        underTest.start()
        realAgentIconInteractor.setDefaultAgentState(defaultAgentIconState)

        val event = createAgentTaskEvent(context)
        val update = createAgentTaskUpdate(event = event)
        val callback = FakeAgentTaskCallback()
        fakeCommandQueuePodInterface.setAgentTask(
            request = update,
            callback = callback,
            packageName = "pkg",
            userId = 0,
        )

        val firstId = shortWhisperSceneRepository.instanceId!!.id
        assertThat(firstId).isGreaterThan(0)

        val secondEvent = createAgentTaskEvent(context, text = "second event")
        val secondUpdate = createAgentTaskUpdate(event = secondEvent)
        fakeCommandQueuePodInterface.setAgentTask(
            request = secondUpdate,
            callback = callback,
            packageName = "pkg",
            userId = 0,
        )

        val secondId = shortWhisperSceneRepository.instanceId!!.id
        assertThat(secondId).isGreaterThan(0)
        assertThat(secondId).isNotEqualTo(firstId)
    }
}
