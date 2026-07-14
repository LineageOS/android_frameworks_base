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
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Binder
import android.service.personalcontext.builtin.IHaloBridge
import android.service.personalcontext.insight.ContextInsightWrapper
import android.service.personalcontext.insight.DisplayInsight
import android.service.personalcontext.insight.InsightDisplayDetails
import android.view.autofill.AutofillId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class HaloBridgeServiceTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val agentIconInteractor: AgentIconInteractor = mock()

    private fun Service.attachTestBaseContext(context: Context) {
        val method =
            ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
        method.isAccessible = true
        method.invoke(this, context)
    }

    private val underTest by lazy {
        HaloBridgeService(
                agentIconInteractor = Optional.of(agentIconInteractor),
                backgroundScope = kosmos.testScope.backgroundScope,
            )
            .apply { attachTestBaseContext(mContext) }
    }

    @Test
    fun showWhisper_publishesToAgentIconInteractor() = kosmos.runTest {
        val binder = underTest.onBind(null) as IHaloBridge
        val title = "Test Whisper Title"
        val icon = Icon.createWithBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        val displayDetails = InsightDisplayDetails.Builder(title, icon).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val wrapper = ContextInsightWrapper(displayInsight)

        binder.showWhisper(wrapper)
        kosmos.testScope.runCurrent()

        val defaultStateCaptor = argumentCaptor<AgentDefaultStateModel>()
        verify(agentIconInteractor).setDefaultAgentState(defaultStateCaptor.capture())
        val defaultState = defaultStateCaptor.firstValue
        assertThat(defaultState.icon.icon).isEqualTo(icon)

        val eventCaptor = argumentCaptor<AgentContextualEventModel>()
        verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
        val event = eventCaptor.firstValue
        assertThat(event.mainContent!!.text).isEqualTo(title)
        assertThat(event.mainContent!!.leadingIcons).hasSize(1)
        assertThat(event.mainContent!!.leadingIcons.first().icon).isEqualTo(icon)
    }

    @Test
    fun showWhisper_noOptionalFields_publishesWithoutDefaults() = kosmos.runTest {
        val binder = underTest.onBind(null) as IHaloBridge
        val title = "Title Only"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val wrapper = ContextInsightWrapper(displayInsight)

        binder.showWhisper(wrapper)
        kosmos.testScope.runCurrent()

        verify(agentIconInteractor, never()).setDefaultAgentState(any())

        val eventCaptor = argumentCaptor<AgentContextualEventModel>()
        verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
        val event = eventCaptor.firstValue
        assertThat(event.mainContent!!.text).isEqualTo(title)
        assertThat(event.mainContent!!.leadingIcons).isEmpty()
        assertThat(event.contentDescription).isNull()
    }

    @Test
    fun showRemoteAutofill_publishesToAgentIconInteractor() = kosmos.runTest {
        val binder = underTest.onBind(null) as IHaloBridge
        val title = "Test Remote Autofill Title"
        val icon = Icon.createWithBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        val displayDetails = InsightDisplayDetails.Builder(title, icon).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val wrapper = ContextInsightWrapper(displayInsight)

        binder.showRemoteAutofill(wrapper, AutofillId(1), Binder(), 42)
        kosmos.testScope.runCurrent()

        val eventCaptor = argumentCaptor<AgentContextualEventModel>()
        verify(agentIconInteractor).publishContextualEvent(eventCaptor.capture())
        val event = eventCaptor.firstValue
        assertThat(event.mainContent!!.text).isEqualTo(title)
        assertThat(event.mainContent!!.leadingIcons).hasSize(1)
        assertThat(event.mainContent!!.leadingIcons.first().icon).isEqualTo(icon)
    }

    @Test
    fun showWhisper_whenInteractorAbsent_doesNotCrash() = kosmos.runTest {
        val service =
            HaloBridgeService(
                    agentIconInteractor = Optional.empty(),
                    backgroundScope = kosmos.testScope.backgroundScope,
                )
                .apply { attachTestBaseContext(mContext) }
        val binder = service.onBind(null) as IHaloBridge
        val title = "Test Whisper Title"
        val displayDetails = InsightDisplayDetails.Builder(title).build()
        val displayInsight = DisplayInsight.Builder(displayDetails).build()
        val wrapper = ContextInsightWrapper(displayInsight)

        binder.showWhisper(wrapper)
        kosmos.testScope.runCurrent()
    }
}
