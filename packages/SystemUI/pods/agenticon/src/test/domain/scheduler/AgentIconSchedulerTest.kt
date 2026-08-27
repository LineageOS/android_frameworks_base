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

@file:Suppress("FunctionName")

package com.android.systemui.agenticon.domain.scheduler

import android.graphics.drawable.Icon
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.scheduler.model.SchedulableItem
import com.android.systemui.agenticon.domain.scheduler.model.SchedulerState
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.coroutines.assertCompletedWithFalse
import com.android.systemui.coroutines.assertCompletedWithTrue
import com.android.systemui.coroutines.assertNotCompleted
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.google.common.truth.Truth.assertThat
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.time.Duration.Companion.milliseconds
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconSchedulerTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val underTest = kosmos.agentIconScheduler

    @Before
    fun setUp() {
        underTest.start()
    }

    private fun createTaskEvent(text: String = "Task Text"): AgentTaskEventModel =
        AgentTaskEventModel(mainContent = EventMainContentModel(text = text))

    private fun Kosmos.createStateModel(
        desc: String = "Icon State",
        shouldInterrupt: Boolean = false,
    ): AgentTaskStateModel =
        AgentTaskStateModel(
            icon =
                UntrustedIconModel(
                    icon = Icon.createWithResource("android", android.R.drawable.ic_menu_add),
                    contentDescription = desc,
                    appPackageName = "test.pkg",
                    userId = selectedUserInteractor.getSelectedUserId(),
                ),
            clickAction = null,
            shouldLoopAnimation = false,
            shouldInterruptPreviousAnimation = shouldInterrupt,
        )

    @Test
    fun initialState_isIdle() = kosmos.runTest {
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
    }

    @Test
    fun clear_cancelsActiveItemAndDrainsQueue() = kosmos.runTest {
        val taskWhisper = SchedulableItem.TaskWhisper(createTaskEvent("Active Whisper"))
        val stateIcon = SchedulableItem.StateIcon(createStateModel("Queued Icon"))
        val stateIcon2 = SchedulableItem.StateIcon(createStateModel("Queued Icon2"))

        val whisperDeferred = underTest.schedule(taskWhisper)
        val iconDeferred = underTest.schedule(stateIcon)
        val iconDeferred2 = underTest.schedule(stateIcon2)

        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(taskWhisper))

        underTest.clear()

        assertThat(whisperDeferred.isCompleted).isTrue()
        iconDeferred.assertCompletedWithFalse()
        iconDeferred2.assertCompletedWithFalse()
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
    }

    @Test
    fun clear_withPredicate_onlyClearsMatchingCategory() = kosmos.runTest {
        val taskWhisper = SchedulableItem.TaskWhisper(createTaskEvent("Whisper"))
        val stateIcon = SchedulableItem.StateIcon(createStateModel("Icon"))

        val whisperDeferred = underTest.schedule(taskWhisper)
        val iconDeferred = underTest.schedule(stateIcon)

        // Clear only icons
        underTest.clear { it is SchedulableItem.StateIcon }

        iconDeferred.assertCompletedWithFalse()
        whisperDeferred.assertNotCompleted()
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(taskWhisper))

        // Verify the active whisper timer continues running and completes normally
        advanceTimeBy(taskWhisper.duration + 1.milliseconds)

        whisperDeferred.assertCompletedWithTrue()
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
    }

    @Test
    fun dump_writesSchedulerAndQueueStatus() = kosmos.runTest {
        val stringWriter = StringWriter()
        val printWriter = PrintWriter(stringWriter)

        val state = SchedulableItem.StateIcon(createStateModel("Active Icon"))
        underTest.schedule(state)

        underTest.dump(printWriter, emptyArray())
        val output = stringWriter.toString()

        assertThat(output).contains("AgentIconScheduler:")
        assertThat(output).contains("activeState: Active")
        assertThat(output).contains("availableUi: SHORT_WHISPER")
        assertThat(output).contains("queuedBuckets:")
    }
}
