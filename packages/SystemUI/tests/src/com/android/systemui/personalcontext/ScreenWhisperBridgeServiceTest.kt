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

package com.android.systemui.personalcontext

import android.app.ActivityManager
import android.app.ActivityTaskManager
import android.app.Service
import android.app.personalcontext.builtin.IScreenWhisperBridge
import android.app.personalcontext.builtin.IScreenWhisperBridgeCallback
import android.app.personalcontext.builtin.WhisperDismissReason as AidlWhisperDismissReason
import android.app.personalcontext.insight.ContextInsightWrapper
import android.app.personalcontext.insight.DisplayInsight
import android.app.personalcontext.insight.InsightBranding
import android.app.personalcontext.insight.InsightDisplayDetails
import android.app.personalcontext.insight.PromptInsight
import android.app.personalcontext.insight.ScreenWhisperAutofillInsight
import android.app.personalcontext.insight.ScreenWhisperInsight
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.inputmethodservice.InputMethodService
import android.os.Binder
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.WhisperDismissReason
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.shared.system.activityManagerWrapper
import com.android.systemui.statusbar.CommandQueue
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenWhisperBridgeServiceTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val agentIconInteractor: AgentIconInteractor = mock()
    private val bridgeCallback: IScreenWhisperBridgeCallback = mock()
    private val autofillManager: AutofillManager = mock()
    private val commandQueue: CommandQueue = mock()

    @Before
    fun setUp() {
        whenever(kosmos.activityManagerWrapper.runningTask)
            .thenReturn(ActivityManager.RunningTaskInfo().apply { taskId = 42 })
    }

    private fun Service.attachTestBaseContext(context: Context) {
        val method =
            ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
        method.isAccessible = true
        method.invoke(this, context)
    }

    private val underTest by lazy {
        ScreenWhisperBridgeService(
                agentIconInteractor = Optional.of(agentIconInteractor),
                autofillManager = autofillManager,
                commandQueue = commandQueue,
                activityManagerWrapper = kosmos.activityManagerWrapper,
                bgDispatcher = kosmos.testDispatcher,
            )
            .apply {
                attachTestBaseContext(mContext)
                onCreate()
            }
    }

    @Test
    fun showWhisper_publishesToAgentIconInteractor() = kosmos.runTest {
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Whisper Title"
        val icon = Icon.createWithBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        val displayDetails = InsightDisplayDetails.Builder(title, icon).build()
        val promptInsight = PromptInsight.Builder(displayDetails).build()
        val whisperInsight = ScreenWhisperInsight.Builder(promptInsight).build()
        val wrapper = ContextInsightWrapper(whisperInsight)

        binder.showWhisper(wrapper, ActivityTaskManager.INVALID_TASK_ID, bridgeCallback)
        kosmos.testScope.runCurrent()

        val eventCaptor = argumentCaptor<AgentContextualEventModel>()
        verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
        val event = eventCaptor.firstValue
        assertThat(event.mainContent.text).isEqualTo(title)
        assertThat(event.mainContent.leadingIcons).hasSize(1)
        assertThat(event.mainContent.leadingIcons.first().icon).isEqualTo(icon)
        assertThat(event.background).isNull()
        assertThat(event.appName).isEqualTo(underTest.packageName)

        // Verify click invokes bridgeCallback
        assertThat(event.clickAction).isInstanceOf(EventClickAction.Callback::class.java)
        (event.clickAction as EventClickAction.Callback).callback.invoke()
        verify(bridgeCallback).onWhisperClicked()

        // Verify attributionCallback invokes bridgeCallback.onWhisperLongClicked
        assertThat(event.attributionCallback).isNotNull()
        event.attributionCallback?.invoke()
        verify(bridgeCallback).onWhisperLongClicked()

        // Verify onWhisperDismissed is called when publishContextualEvent finishes
        verify(bridgeCallback).onWhisperDismissed()
    }

    @Test
    fun showRemoteAutofill_publishesToAgentIconInteractorWithClickAction() = kosmos.runTest {
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Remote Autofill Title"
        val icon = Icon.createWithBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        val displayDetails = InsightDisplayDetails.Builder(title, icon).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val autofillInsight = ScreenWhisperAutofillInsight.Builder(displayInsight).build()
        val wrapper = ContextInsightWrapper(autofillInsight)
        val autofillId = AutofillId(1)
        val activityToken = Binder()
        val taskId = 42

        binder.showRemoteAutofill(wrapper, autofillId, activityToken, taskId, bridgeCallback)
        kosmos.testScope.runCurrent()

        val eventCaptor = argumentCaptor<AgentContextualEventModel>()
        verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
        val event = eventCaptor.firstValue
        assertThat(event.mainContent.text).isEqualTo(title)
        assertThat(event.mainContent.leadingIcons).hasSize(1)
        assertThat(event.mainContent.leadingIcons.first().icon).isEqualTo(icon)
        assertThat(event.background).isNull()

        // Verify click action callback triggers bridgeCallback.onWhisperClicked
        assertThat(event.clickAction).isInstanceOf(EventClickAction.Callback::class.java)
        val callback = (event.clickAction as EventClickAction.Callback).callback
        callback.invoke()
        verify(bridgeCallback).onWhisperClicked()

        // Verify attributionCallback triggers bridgeCallback.onWhisperLongClicked
        assertThat(event.attributionCallback).isNotNull()
        event.attributionCallback?.invoke()
        verify(bridgeCallback).onWhisperLongClicked()
        assertThat(event.appName).isEqualTo(underTest.packageName)
    }

    @Test
    fun showWhisper_whenInteractorAbsent_doesNotCrash() = kosmos.runTest {
        val service =
            ScreenWhisperBridgeService(
                    agentIconInteractor = Optional.empty(),
                    autofillManager = autofillManager,
                    commandQueue = commandQueue,
                    activityManagerWrapper = kosmos.activityManagerWrapper,
                    bgDispatcher = kosmos.testDispatcher,
                )
                .apply {
                    attachTestBaseContext(mContext)
                    onCreate()
                }
        val binder = service.onBind(null) as IScreenWhisperBridge
        val title = "Test Whisper Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val promptInsight = PromptInsight.Builder(displayDetails).build()
        val whisperInsight = ScreenWhisperInsight.Builder(promptInsight).build()
        val wrapper = ContextInsightWrapper(whisperInsight)

        binder.showWhisper(wrapper, ActivityTaskManager.INVALID_TASK_ID, bridgeCallback)
        kosmos.testScope.runCurrent()
    }

    @Test
    fun showWhisper_withPromptInsight_publishesToAgentIconInteractor() = kosmos.runTest {
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Prompt Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val promptInsight = PromptInsight.Builder(displayDetails).build()
        val whisperInsight = ScreenWhisperInsight.Builder(promptInsight).build()
        val wrapper = ContextInsightWrapper(whisperInsight)

        binder.showWhisper(wrapper, ActivityTaskManager.INVALID_TASK_ID, bridgeCallback)
        kosmos.testScope.runCurrent()

        val eventCaptor = argumentCaptor<AgentContextualEventModel>()
        verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
        val event = eventCaptor.firstValue
        assertThat(event.mainContent.text).isEqualTo(title)
    }

    @Test
    fun showRemoteAutofill_withScreenWhisperAutofillPromptInsight_publishesToAgentIconInteractor() =
        kosmos.runTest {
            val binder = underTest.onBind(null) as IScreenWhisperBridge
            val title = "Test Autofill Prompt Title"
            val displayDetails = InsightDisplayDetails.Builder(title).build()
            val promptInsight = PromptInsight.Builder(displayDetails).build()
            val autofillInsight = ScreenWhisperAutofillInsight.Builder(promptInsight).build()
            val wrapper = ContextInsightWrapper(autofillInsight)

            binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42, bridgeCallback)
            kosmos.testScope.runCurrent()

            val eventCaptor = argumentCaptor<AgentContextualEventModel>()
            verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
            val event = eventCaptor.firstValue
            assertThat(event.mainContent.text).isEqualTo(title)
            assertThat(event.clickAction).isInstanceOf(EventClickAction.Callback::class.java)
        }

    @Test
    fun taskChange_differentTaskId_dismissesWhisper() = kosmos.runTest {
        whenever(agentIconInteractor.publishContextualEvent(any())).thenAnswer {
            kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
        }

        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Remote Autofill Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val autofillInsight = ScreenWhisperAutofillInsight.Builder(displayInsight).build()
        val wrapper = ContextInsightWrapper(autofillInsight)

        binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42, bridgeCallback)
        kosmos.testScope.runCurrent()

        // Move different task to front while whisper is active
        val otherTask = ActivityManager.RunningTaskInfo().apply { taskId = 99 }
        taskStackChangeListeners.listenerImpl.onTaskMovedToFront(otherTask)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor).dismissWhisper(WhisperDismissReason.TASK_CHANGE)
    }

    @Test
    fun taskChange_sameTaskId_doesNotDismissWhisper() = kosmos.runTest {
        whenever(agentIconInteractor.publishContextualEvent(any())).thenAnswer {
            kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
        }

        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Remote Autofill Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val autofillInsight = ScreenWhisperAutofillInsight.Builder(displayInsight).build()
        val wrapper = ContextInsightWrapper(autofillInsight)

        binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42, bridgeCallback)
        kosmos.testScope.runCurrent()

        // Move same task to front
        val sameTask = ActivityManager.RunningTaskInfo().apply { taskId = 42 }
        taskStackChangeListeners.listenerImpl.onTaskMovedToFront(sameTask)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor, never()).dismissWhisper(any())
    }

    @Test
    fun taskChange_afterWhisperCompletes_doesNotDismissWhisperAgain() = kosmos.runTest {
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Remote Autofill Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val autofillInsight = ScreenWhisperAutofillInsight.Builder(displayInsight).build()
        val wrapper = ContextInsightWrapper(autofillInsight)

        binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42, bridgeCallback)
        // Allow publishContextualEvent to complete normally
        kosmos.testScope.runCurrent()

        // Move different task to front after whisper completed
        val otherTask = ActivityManager.RunningTaskInfo().apply { taskId = 99 }
        taskStackChangeListeners.listenerImpl.onTaskMovedToFront(otherTask)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor, never()).dismissWhisper(any())
    }

    @Test
    fun publishNewWhisper_whenOldWhisperCompletes_doesNotClearNewWhisperActiveState() =
        kosmos.runTest {
            whenever(agentIconInteractor.publishContextualEvent(any()))
                .thenReturn(true)
                .thenAnswer { kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED }

            val binder = underTest.onBind(null) as IScreenWhisperBridge
            val title = "Test Remote Autofill Title"
            val displayDetails = InsightDisplayDetails.Builder(title).build()
            val displayInsight = DisplayInsight.Builder(displayDetails).build()
            val autofillInsight = ScreenWhisperAutofillInsight.Builder(displayInsight).build()
            val wrapper = ContextInsightWrapper(autofillInsight)

            // Show first whisper on task 42
            binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42, bridgeCallback)
            // Show second whisper on task 43 before first whisper coroutine completes
            whenever(kosmos.activityManagerWrapper.runningTask)
                .thenReturn(ActivityManager.RunningTaskInfo().apply { taskId = 43 })
            binder.showRemoteAutofill(wrapper, AutofillId(2), Binder(), 43, bridgeCallback)
            kosmos.testScope.runCurrent()

            // Task switch away from task 43 (to 99) should still dismiss the active second whisper
            val otherTask = ActivityManager.RunningTaskInfo().apply { taskId = 99 }
            taskStackChangeListeners.listenerImpl.onTaskMovedToFront(otherTask)
            kosmos.testScope.runCurrent()

            verify(agentIconInteractor).dismissWhisper(WhisperDismissReason.TASK_CHANGE)
        }

    @Test
    fun showWhisper_withBrandingBackground_usesBrandingBackground() = kosmos.runTest {
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Whisper Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val promptInsight = PromptInsight.Builder(displayDetails).build()
        val bgIcon = Icon.createWithBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        val branding =
            InsightBranding.Builder().setIcon(InsightBranding.ICON_TYPE_BACKGROUND, bgIcon).build()
        val whisperInsight =
            ScreenWhisperInsight.Builder(promptInsight).setBranding(branding).build()
        val wrapper = ContextInsightWrapper(whisperInsight)

        binder.showWhisper(wrapper, ActivityTaskManager.INVALID_TASK_ID, bridgeCallback)
        kosmos.testScope.runCurrent()

        val eventCaptor = argumentCaptor<AgentContextualEventModel>()
        verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
        val event = eventCaptor.firstValue
        assertThat(event.background?.icon).isEqualTo(bgIcon)
    }

    @Test
    fun showWhisper_withChildInsightBrandingBackground_ignoresChildBranding() = kosmos.runTest {
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Whisper Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val bgIcon = Icon.createWithBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        val branding =
            InsightBranding.Builder().setIcon(InsightBranding.ICON_TYPE_BACKGROUND, bgIcon).build()
        val promptInsight = PromptInsight.Builder(displayDetails).setBranding(branding).build()
        val whisperInsight = ScreenWhisperInsight.Builder(promptInsight).build()
        val wrapper = ContextInsightWrapper(whisperInsight)

        binder.showWhisper(wrapper, ActivityTaskManager.INVALID_TASK_ID, bridgeCallback)
        kosmos.testScope.runCurrent()

        val eventCaptor = argumentCaptor<AgentContextualEventModel>()
        verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
        val event = eventCaptor.firstValue
        assertThat(event.background).isNull()
    }

    @Test
    fun showRemoteAutofill_withBrandingBackground_usesBrandingBackground() = kosmos.runTest {
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Autofill Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val promptInsight = PromptInsight.Builder(displayDetails).build()
        val bgIcon = Icon.createWithBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        val branding =
            InsightBranding.Builder().setIcon(InsightBranding.ICON_TYPE_BACKGROUND, bgIcon).build()
        val autofillInsight =
            ScreenWhisperAutofillInsight.Builder(promptInsight).setBranding(branding).build()
        val wrapper = ContextInsightWrapper(autofillInsight)

        binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42, bridgeCallback)
        kosmos.testScope.runCurrent()

        val eventCaptor = argumentCaptor<AgentContextualEventModel>()
        verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
        val event = eventCaptor.firstValue
        assertThat(event.background?.icon).isEqualTo(bgIcon)
    }

    @Test
    fun showRemoteAutofill_withChildInsightBrandingBackground_ignoresChildBranding() =
        kosmos.runTest {
            val binder = underTest.onBind(null) as IScreenWhisperBridge
            val title = "Test Autofill Title"
            val displayDetails = InsightDisplayDetails.Builder(title).build()
            val bgIcon = Icon.createWithBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
            val branding =
                InsightBranding.Builder()
                    .setIcon(InsightBranding.ICON_TYPE_BACKGROUND, bgIcon)
                    .build()
            val promptInsight = PromptInsight.Builder(displayDetails).setBranding(branding).build()
            val autofillInsight = ScreenWhisperAutofillInsight.Builder(promptInsight).build()
            val wrapper = ContextInsightWrapper(autofillInsight)

            binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42, bridgeCallback)
            kosmos.testScope.runCurrent()

            val eventCaptor = argumentCaptor<AgentContextualEventModel>()
            verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
            val event = eventCaptor.firstValue
            assertThat(event.background).isNull()
        }

    @Test
    fun imeShown_dismissesActiveWhisper() = kosmos.runTest {
        whenever(agentIconInteractor.publishContextualEvent(any())).thenAnswer {
            kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
        }

        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val callbackCaptor = argumentCaptor<CommandQueue.Callbacks>()
        verify(commandQueue).addCallback(callbackCaptor.capture())

        val title = "Test Remote Autofill Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val autofillInsight = ScreenWhisperAutofillInsight.Builder(displayInsight).build()
        val wrapper = ContextInsightWrapper(autofillInsight)

        binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42, bridgeCallback)
        kosmos.testScope.runCurrent()

        // Show IME
        callbackCaptor.firstValue.setImeWindowStatus(0, InputMethodService.IME_VISIBLE, 0, false)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor).dismissWhisper(WhisperDismissReason.IME_VISIBLE)
    }

    @Test
    fun imeHidden_doesNotDismissActiveWhisper() = kosmos.runTest {
        whenever(agentIconInteractor.publishContextualEvent(any())).thenAnswer {
            kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
        }

        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val callbackCaptor = argumentCaptor<CommandQueue.Callbacks>()
        verify(commandQueue).addCallback(callbackCaptor.capture())

        val title = "Test Remote Autofill Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val autofillInsight = ScreenWhisperAutofillInsight.Builder(displayInsight).build()
        val wrapper = ContextInsightWrapper(autofillInsight)

        binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42, bridgeCallback)
        kosmos.testScope.runCurrent()

        // Hide IME
        callbackCaptor.firstValue.setImeWindowStatus(0, 0, 0, false)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor, never()).dismissWhisper(any())
    }

    @Test
    fun showWhisper_whenTaskIdMismatch_doesNotShowWhisper() = kosmos.runTest {
        whenever(kosmos.activityManagerWrapper.runningTask)
            .thenReturn(ActivityManager.RunningTaskInfo().apply { taskId = 99 })
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Whisper Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val promptInsight = PromptInsight.Builder(displayDetails).build()
        val whisperInsight = ScreenWhisperInsight.Builder(promptInsight).build()
        val wrapper = ContextInsightWrapper(whisperInsight)

        binder.showWhisper(wrapper, 42, bridgeCallback)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor, never()).publishContextualEvent(any())
    }

    @Test
    fun showRemoteAutofill_whenTaskIdMismatch_doesNotShowWhisper() = kosmos.runTest {
        whenever(kosmos.activityManagerWrapper.runningTask)
            .thenReturn(ActivityManager.RunningTaskInfo().apply { taskId = 99 })
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Remote Autofill Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val autofillInsight = ScreenWhisperAutofillInsight.Builder(displayInsight).build()
        val wrapper = ContextInsightWrapper(autofillInsight)

        binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42, bridgeCallback)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor, never()).publishContextualEvent(any())
    }

    @Test
    fun showWhisper_whenImeVisible_doesNotShowWhisper() = kosmos.runTest {
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val callbackCaptor = argumentCaptor<CommandQueue.Callbacks>()
        verify(commandQueue).addCallback(callbackCaptor.capture())

        // Show IME before hint arrives
        callbackCaptor.firstValue.setImeWindowStatus(0, InputMethodService.IME_VISIBLE, 0, false)
        kosmos.testScope.runCurrent()

        val title = "Test Whisper Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val promptInsight = PromptInsight.Builder(displayDetails).build()
        val whisperInsight = ScreenWhisperInsight.Builder(promptInsight).build()
        val wrapper = ContextInsightWrapper(whisperInsight)

        binder.showWhisper(wrapper, 42, bridgeCallback)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor, never()).publishContextualEvent(any())
    }

    @Test
    fun showRemoteAutofill_whenImeVisible_doesNotShowWhisper() = kosmos.runTest {
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val callbackCaptor = argumentCaptor<CommandQueue.Callbacks>()
        verify(commandQueue).addCallback(callbackCaptor.capture())

        // Show IME before hint arrives
        callbackCaptor.firstValue.setImeWindowStatus(0, InputMethodService.IME_VISIBLE, 0, false)
        kosmos.testScope.runCurrent()

        val title = "Test Remote Autofill Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val autofillInsight = ScreenWhisperAutofillInsight.Builder(displayInsight).build()
        val wrapper = ContextInsightWrapper(autofillInsight)

        binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42, bridgeCallback)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor, never()).publishContextualEvent(any())
    }

    @Test
    fun dismissWhisper_withConversationExit_callsAgentIconInteractorDismissWhisper() =
        kosmos.runTest {
            whenever(agentIconInteractor.publishContextualEvent(any())).thenAnswer {
                kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
            }

            val binder = underTest.onBind(null) as IScreenWhisperBridge
            val title = "Test Remote Autofill Title"
            val displayDetails = InsightDisplayDetails.Builder(title).build()
            val displayInsight = DisplayInsight.Builder(displayDetails).build()
            val autofillInsight = ScreenWhisperAutofillInsight.Builder(displayInsight).build()
            val wrapper = ContextInsightWrapper(autofillInsight)

            binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42, bridgeCallback)
            kosmos.testScope.runCurrent()

            binder.dismissWhisper(AidlWhisperDismissReason.CONVERSATION_EXIT)
            kosmos.testScope.runCurrent()

            verify(agentIconInteractor).dismissWhisper(WhisperDismissReason.CONVERSATION_EXIT)
        }

    @Test
    fun dismissWhisper_withTaskChange_callsAgentIconInteractorDismissWhisper() = kosmos.runTest {
        whenever(agentIconInteractor.publishContextualEvent(any())).thenAnswer {
            kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
        }

        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Whisper Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val promptInsight = PromptInsight.Builder(displayDetails).build()
        val whisperInsight = ScreenWhisperInsight.Builder(promptInsight).build()
        val wrapper = ContextInsightWrapper(whisperInsight)

        binder.showWhisper(wrapper, ActivityTaskManager.INVALID_TASK_ID, bridgeCallback)
        kosmos.testScope.runCurrent()

        binder.dismissWhisper(AidlWhisperDismissReason.TASK_CHANGE)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor).dismissWhisper(WhisperDismissReason.TASK_CHANGE)
    }

    @Test
    fun dismissWhisper_withActivityMovement_callsAgentIconInteractorDismissWhisper() =
        kosmos.runTest {
            whenever(agentIconInteractor.publishContextualEvent(any())).thenAnswer {
                kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
            }

            val binder = underTest.onBind(null) as IScreenWhisperBridge
            val title = "Test Whisper Title"
            val displayDetails = InsightDisplayDetails.Builder(title).build()
            val promptInsight = PromptInsight.Builder(displayDetails).build()
            val whisperInsight = ScreenWhisperInsight.Builder(promptInsight).build()
            val wrapper = ContextInsightWrapper(whisperInsight)

            binder.showWhisper(wrapper, 42, bridgeCallback)
            kosmos.testScope.runCurrent()

            binder.dismissWhisper(AidlWhisperDismissReason.ACTIVITY_MOVEMENT)
            kosmos.testScope.runCurrent()

            verify(agentIconInteractor).dismissWhisper(WhisperDismissReason.ACTIVITY_MOVEMENT)
        }

    @Test
    fun dismissWhisper_whenAutofillWhisperActive_dismissesWithTaskChange() = kosmos.runTest {
        whenever(agentIconInteractor.publishContextualEvent(any())).thenAnswer {
            kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
        }

        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Remote Autofill Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val autofillInsight = ScreenWhisperAutofillInsight.Builder(displayInsight).build()
        val wrapper = ContextInsightWrapper(autofillInsight)

        binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42, bridgeCallback)
        kosmos.testScope.runCurrent()

        binder.dismissWhisper(AidlWhisperDismissReason.TASK_CHANGE)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor).dismissWhisper(WhisperDismissReason.TASK_CHANGE)
    }

    @Test
    fun dismissWhisper_whenWhisperNotActive_doesNotCallAgentIconInteractorDismissWhisper() =
        kosmos.runTest {
            val binder = underTest.onBind(null) as IScreenWhisperBridge
            binder.dismissWhisper(AidlWhisperDismissReason.TASK_CHANGE)
            kosmos.testScope.runCurrent()

            verify(agentIconInteractor, never()).dismissWhisper(any())
        }

    @Test
    fun dismissWhisper_withUnknownReason_callsAgentIconInteractorDismissWhisper() = kosmos.runTest {
        whenever(agentIconInteractor.publishContextualEvent(any())).thenAnswer {
            kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
        }

        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Whisper Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val promptInsight = PromptInsight.Builder(displayDetails).build()
        val whisperInsight = ScreenWhisperInsight.Builder(promptInsight).build()
        val wrapper = ContextInsightWrapper(whisperInsight)

        binder.showWhisper(wrapper, 42, bridgeCallback)
        kosmos.testScope.runCurrent()

        binder.dismissWhisper(AidlWhisperDismissReason.UNKNOWN)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor).dismissWhisper(WhisperDismissReason.UNKNOWN)
    }

    @Test
    fun dismissWhisper_withUnrecognizedReasonInt_defaultsToUnknown() = kosmos.runTest {
        whenever(agentIconInteractor.publishContextualEvent(any())).thenAnswer {
            kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
        }

        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Whisper Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val promptInsight = PromptInsight.Builder(displayDetails).build()
        val whisperInsight = ScreenWhisperInsight.Builder(promptInsight).build()
        val wrapper = ContextInsightWrapper(whisperInsight)

        binder.showWhisper(wrapper, 42, bridgeCallback)
        kosmos.testScope.runCurrent()

        binder.dismissWhisper(999)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor).dismissWhisper(WhisperDismissReason.UNKNOWN)
    }
}
