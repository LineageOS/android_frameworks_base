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

package com.android.systemui.agenticon.shared.metrics

import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.InstanceId
import com.android.internal.logging.fake
import com.android.internal.logging.uiEventLogger
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.defaultAgentIcon
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(StatusBarAgentIcon.FLAG_NAME)
class AgentIconEventLoggerTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { agentIconEventLogger }

    private val uiEventLoggerFake = kosmos.uiEventLogger.fake

    @Test
    fun logIconClick_onDefaultAgentIcon_logsClickWithPackage() = kosmos.runTest {
        underTest.logIconClick(defaultAgentIcon)
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0)).isEqualTo(AgentIconUiEvent.AGENT_ICON_CLICK.id)
        assertThat(uiEventLoggerFake.get(0).packageName).isEqualTo(defaultAgentIcon.appPackageName)
    }

    @Test
    fun logIconClick_onNullIcon_doesNotLogClick() = kosmos.runTest {
        underTest.logIconClick(null)
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(0)
    }

    @Test
    fun logWhisperShown_taskEvent_logsTaskEventAppeared() = kosmos.runTest {
        val testPkgName = "test"
        val fakeInstanceId = InstanceId.fakeInstanceId(15)
        val event =
            AgentTaskEventModel(
                mainContent = EventMainContentModel(text = "Event Text"),
                instanceId = fakeInstanceId,
            )
        underTest.logTaskWhisperShown(testPkgName, event)
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(AgentIconUiEvent.AGENT_TASK_EVENT_APPEARED.id)
        assertThat(uiEventLoggerFake.get(0).packageName).isEqualTo(testPkgName)
        assertThat(uiEventLoggerFake.get(0).instanceId).isEqualTo(fakeInstanceId)
    }

    @Test
    fun logWhisperShown_contextualEvent_logsContextualEventAppeared() = kosmos.runTest {
        val testPkgName = "test"
        val fakeInstanceId = InstanceId.fakeInstanceId(23)
        val event =
            AgentContextualEventModel(
                mainContent = EventMainContentModel(text = "Contextual Event Text"),
                instanceId = fakeInstanceId,
            )
        underTest.logContextualWhisperShown(testPkgName, event)
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(AgentIconUiEvent.AGENT_CONTEXTUAL_EVENT_APPEARED.id)
        assertThat(uiEventLoggerFake.get(0).packageName).isEqualTo(testPkgName)
        assertThat(uiEventLoggerFake.get(0).instanceId).isEqualTo(fakeInstanceId)
    }

    @Test
    fun logTaskWhisperClicked() = kosmos.runTest {
        val testPkgName = "test"
        val fakeInstanceId = InstanceId.fakeInstanceId(123)
        underTest.logTaskWhisperClicked(testPkgName, fakeInstanceId)
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(AgentIconUiEvent.AGENT_TASK_EVENT_CLICKED.id)
        assertThat(uiEventLoggerFake.get(0).packageName).isEqualTo(testPkgName)
        assertThat(uiEventLoggerFake.get(0).instanceId).isEqualTo(fakeInstanceId)
    }

    @Test
    fun logContextualWhisperClicked() = kosmos.runTest {
        val testPkgName = "test"
        val fakeInstanceId = InstanceId.fakeInstanceId(456)
        underTest.logContextualWhisperClicked(testPkgName, fakeInstanceId)
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(AgentIconUiEvent.AGENT_CONTEXTUAL_EVENT_CLICKED.id)
        assertThat(uiEventLoggerFake.get(0).packageName).isEqualTo(testPkgName)
        assertThat(uiEventLoggerFake.get(0).instanceId).isEqualTo(fakeInstanceId)
    }

    @Test
    fun logTaskWhisperDismissed() = kosmos.runTest {
        val testPkgName = "test"
        val fakeInstanceId = InstanceId.fakeInstanceId(123)
        underTest.logTaskWhisperDismissed(testPkgName, fakeInstanceId)
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(AgentIconUiEvent.AGENT_TASK_EVENT_DISMISSED.id)
        assertThat(uiEventLoggerFake.get(0).packageName).isEqualTo(testPkgName)
        assertThat(uiEventLoggerFake.get(0).instanceId).isEqualTo(fakeInstanceId)
    }

    @Test
    fun logContextualWhisperDismissed() = kosmos.runTest {
        val testPkgName = "test"
        val fakeInstanceId = InstanceId.fakeInstanceId(456)
        underTest.logContextualWhisperDismissed(testPkgName, fakeInstanceId)
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(AgentIconUiEvent.AGENT_CONTEXTUAL_EVENT_DISMISSED.id)
        assertThat(uiEventLoggerFake.get(0).packageName).isEqualTo(testPkgName)
        assertThat(uiEventLoggerFake.get(0).instanceId).isEqualTo(fakeInstanceId)
    }

    @Test
    fun logContextualWhisperLongPressed() = kosmos.runTest {
        val testPkgName = "test"
        val fakeInstanceId = InstanceId.fakeInstanceId(789)
        underTest.logContextualWhisperLongPressed(testPkgName, fakeInstanceId)
        assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(AgentIconUiEvent.AGENT_CONTEXTUAL_EVENT_LONG_PRESSED.id)
        assertThat(uiEventLoggerFake.get(0).packageName).isEqualTo(testPkgName)
        assertThat(uiEventLoggerFake.get(0).instanceId).isEqualTo(fakeInstanceId)
    }
}
