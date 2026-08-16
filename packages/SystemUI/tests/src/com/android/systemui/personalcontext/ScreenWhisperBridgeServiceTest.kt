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

import android.app.Service
import android.app.personalcontext.builtin.IScreenWhisperBridge
import android.app.personalcontext.builtin.IScreenWhisperBridgeCallback
import android.app.personalcontext.insight.ContextInsightWrapper
import android.app.personalcontext.insight.DisplayInsight
import android.app.personalcontext.insight.InsightDisplayDetails
import android.app.personalcontext.insight.PromptInsight
import android.app.personalcontext.insight.ScreenWhisperAutofillInsight
import android.app.personalcontext.insight.ScreenWhisperInsight
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Binder
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenWhisperBridgeServiceTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val agentIconInteractor: AgentIconInteractor = mock()
    private val bridgeCallback: IScreenWhisperBridgeCallback = mock()
    private val autofillManager: AutofillManager = mock()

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
                bgDispatcher = kosmos.testDispatcher,
            )
            .apply { attachTestBaseContext(mContext) }
    }

    @Test
    fun showWhisper_publishesToAgentIconInteractor() = kosmos.runTest {
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Whisper Title"
        val icon = Icon.createWithBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        val displayDetails = InsightDisplayDetails.Builder(title, icon).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val wrapper = ContextInsightWrapper(displayInsight)

        binder.showWhisper(wrapper, bridgeCallback)
        kosmos.testScope.runCurrent()

        val eventCaptor = argumentCaptor<AgentContextualEventModel>()
        verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
        val event = eventCaptor.firstValue
        assertThat(event.mainContent!!.text).isEqualTo(title)
        assertThat(event.mainContent!!.leadingIcons).hasSize(1)
        assertThat(event.mainContent!!.leadingIcons.first().icon).isEqualTo(icon)

        // Verify click invokes bridgeCallback
        assertThat(event.clickAction).isInstanceOf(EventClickAction.Callback::class.java)
        (event.clickAction as EventClickAction.Callback).callback.invoke()
        verify(bridgeCallback).onWhisperClicked(wrapper)
    }

    @Test
    fun showWhisper_noOptionalFields_publishesWithoutDefaults() = kosmos.runTest {
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Title Only"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val wrapper = ContextInsightWrapper(displayInsight)

        binder.showWhisper(wrapper, bridgeCallback)
        kosmos.testScope.runCurrent()

        val eventCaptor = argumentCaptor<AgentContextualEventModel>()
        verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
        val event = eventCaptor.firstValue
        assertThat(event.mainContent!!.text).isEqualTo(title)
        assertThat(event.mainContent!!.leadingIcons).isEmpty()
        assertThat(event.contentDescription).isNull()

        // Verify click invokes bridgeCallback
        assertThat(event.clickAction).isInstanceOf(EventClickAction.Callback::class.java)
        (event.clickAction as EventClickAction.Callback).callback.invoke()
        verify(bridgeCallback).onWhisperClicked(wrapper)
    }

    @Test
    fun showRemoteAutofill_publishesToAgentIconInteractorWithClickAction() = kosmos.runTest {
        val binder = underTest.onBind(null) as IScreenWhisperBridge
        val title = "Test Remote Autofill Title"
        val icon = Icon.createWithBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        val displayDetails = InsightDisplayDetails.Builder(title, icon).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val wrapper = ContextInsightWrapper(displayInsight)
        val autofillId = AutofillId(1)
        val activityToken = Binder()
        val taskId = 42

        binder.showRemoteAutofill(wrapper, autofillId, activityToken, taskId)
        kosmos.testScope.runCurrent()

        val eventCaptor = argumentCaptor<AgentContextualEventModel>()
        verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
        val event = eventCaptor.firstValue
        assertThat(event.mainContent!!.text).isEqualTo(title)
        assertThat(event.mainContent!!.leadingIcons).hasSize(1)
        assertThat(event.mainContent!!.leadingIcons.first().icon).isEqualTo(icon)

        // Verify click action callback triggers autofillRemoteApp
        assertThat(event.clickAction).isInstanceOf(EventClickAction.Callback::class.java)
        val callback = (event.clickAction as EventClickAction.Callback).callback
        callback.invoke()
        verify(autofillManager).autofillRemoteApp(autofillId, title, activityToken, taskId)
    }

    @Test
    fun showWhisper_whenInteractorAbsent_doesNotCrash() = kosmos.runTest {
        val service =
            ScreenWhisperBridgeService(
                    agentIconInteractor = Optional.empty(),
                    autofillManager = autofillManager,
                    bgDispatcher = kosmos.testDispatcher,
                )
                .apply { attachTestBaseContext(mContext) }
        val binder = service.onBind(null) as IScreenWhisperBridge
        val title = "Test Whisper Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val wrapper = ContextInsightWrapper(displayInsight)

        binder.showWhisper(wrapper, bridgeCallback)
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

        binder.showWhisper(wrapper, bridgeCallback)
        kosmos.testScope.runCurrent()

        val eventCaptor = argumentCaptor<AgentContextualEventModel>()
        verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
        val event = eventCaptor.firstValue
        assertThat(event.mainContent!!.text).isEqualTo(title)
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

            binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42)
            kosmos.testScope.runCurrent()

            val eventCaptor = argumentCaptor<AgentContextualEventModel>()
            verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
            val event = eventCaptor.firstValue
            assertThat(event.mainContent!!.text).isEqualTo(title)
            assertThat(event.clickAction).isInstanceOf(EventClickAction.Callback::class.java)
        }
}
