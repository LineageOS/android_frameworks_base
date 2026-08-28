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
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.coroutines.assertCompletedWithFalse
import com.android.systemui.coroutines.assertCompletedWithTrue
import com.android.systemui.coroutines.assertNotCompleted
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.statusbar.chips.domain.interactor.fakePrivacySensitiveChipInteractor
import com.android.systemui.testKosmosNew
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.milliseconds
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Integration-style scenario tests for [AgentIconScheduler] testing multi-step workflows with
 * concrete production [SchedulableItem] implementations and production configurations.
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconSchedulerScenarioTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val underTest = kosmos.agentIconScheduler

    @Before
    fun setUp() {
        underTest.start()
    }

    private fun createTaskEvent(text: String = "Task Text"): AgentTaskEventModel =
        AgentTaskEventModel(mainContent = EventMainContentModel(text = text))

    private fun createContextualEvent(text: String = "Contextual Text"): AgentContextualEventModel =
        AgentContextualEventModel(mainContent = EventMainContentModel(text = text))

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
    fun integrationScenario_taskWhisperPreemptsContextualWhisper_handlesAvailableUiChangesAndResumesInOrder() =
        kosmos.runTest {
            // 1. Start a Contextual Whisper (Priority 50)
            val contextual = SchedulableItem.ContextualWhisper(createContextualEvent("Contextual"))
            val contextualDeferred = underTest.schedule(contextual)

            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(contextual))
            contextualDeferred.assertNotCompleted()

            // Show for a short fraction of time so remaining duration > minRemainingDuration
            val firstContextualShown =
                (contextual.duration - contextual.resumptionBehavior.minRemainingDuration) / 2
            advanceTimeBy(firstContextualShown)

            // 2. High-priority Task Whisper arrives (Priority 100 > 50) -> Preempts Contextual
            val taskWhisper = SchedulableItem.TaskWhisper(createTaskEvent("Task"))
            val taskDeferred = underTest.schedule(taskWhisper)

            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(taskWhisper))
            taskDeferred.assertNotCompleted()
            contextualDeferred.assertNotCompleted()

            // Show task whisper for a fraction of its time
            val firstTaskShown =
                (taskWhisper.duration - taskWhisper.resumptionBehavior.minRemainingDuration) / 2
            advanceTimeBy(firstTaskShown)

            // 3. Privacy chip drops availableUi to ICON -> Task Whisper is interrupted, scheduler
            // goes Idle
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
            runCurrent()
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)

            // 4. While availableUi is ICON, a StateIcon (requiredUi = ICON) arrives -> Plays
            // immediately
            val icon = SchedulableItem.StateIcon(createStateModel("Exempt State Icon"))
            val iconDeferred = underTest.schedule(icon)

            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(icon))
            iconDeferred.assertNotCompleted()

            // Complete the icon animation
            icon.onAnimationCompleted.complete(Unit)
            iconDeferred.assertCompletedWithTrue()

            // Scheduler returns to Idle while whispers still cannot display
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)

            // 5. Privacy chip dismissed (availableUi = SHORT_WHISPER) -> Task Whisper resumes with
            // full duration restart extension
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = false
            runCurrent()
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(taskWhisper))

            advanceTimeBy(taskWhisper.duration + 1.milliseconds)
            taskDeferred.assertCompletedWithTrue()

            // 6. Contextual Whisper resumes for its remaining duration
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(contextual))

            advanceTimeBy(contextual.duration - firstContextualShown + 1.milliseconds)
            contextualDeferred.assertCompletedWithTrue()

            // 7. Scheduler returns to Idle
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        }

    @Test
    fun integrationScenario_rapidStateIconBurst_buffersAndEvictsOldest_interruptedByUrgentIcon() =
        kosmos.runTest {
            // 1. Initial StateIcon active and animating
            val activeIcon = SchedulableItem.StateIcon(createStateModel("Active Icon"))
            val activeDeferred = underTest.schedule(activeIcon)

            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(activeIcon))
            activeDeferred.assertNotCompleted()

            // 2. Queue 9 icons to fill capacity limit of 9
            val queuedIcons =
                (1..9).map { SchedulableItem.StateIcon(createStateModel("Queued $it")) }
            val queuedDeferreds = queuedIcons.map { underTest.schedule(it) }

            // 3. 10th icon exceeds capacity -> evicts oldest queued item (Queued 1)
            val overflowIcon = SchedulableItem.StateIcon(createStateModel("Overflow Icon"))
            val overflowDeferred = underTest.schedule(overflowIcon)

            queuedDeferreds[0].assertCompletedWithFalse() // Evicted before presentation
            overflowDeferred.assertNotCompleted()

            // 4. An urgent interruptive icon arrives (shouldInterruptPreviousAnimation = true)
            val urgentIcon =
                SchedulableItem.StateIcon(createStateModel("Urgent Icon", shouldInterrupt = true))
            val urgentDeferred = underTest.schedule(urgentIcon)

            // Active icon is immediately interrupted and dropped; all previously queued state icons
            // are cleared
            activeDeferred.assertCompletedWithTrue()
            for (i in 1..8) {
                queuedDeferreds[i].assertCompletedWithFalse()
            }
            overflowDeferred.assertCompletedWithFalse()
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(urgentIcon))

            // 5. Finish urgent icon animation
            urgentIcon.onAnimationCompleted.complete(Unit)
            urgentDeferred.assertCompletedWithTrue()

            // 6. Queue was cleared by the urgent icon, so scheduler transitions to Idle
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        }

    @Test
    fun integrationScenario_consecutiveWhispers_evictionAndDurationFloorRules() = kosmos.runTest {
        // 1. First Contextual Whisper starts
        val contextual1 = SchedulableItem.ContextualWhisper(createContextualEvent("First"))
        val contextualDeferred1 = underTest.schedule(contextual1)

        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(contextual1))

        // Show for less than minActiveDurationToBeConsideredShown (2s)
        val shortDuration = contextual1.minActiveDurationToBeConsideredShown / 2
        advanceTimeBy(shortDuration)

        // 2. Second Contextual Whisper arrives -> Capacity 1 replaces first immediately
        val contextual2 = SchedulableItem.ContextualWhisper(createContextualEvent("Second"))
        val contextualDeferred2 = underTest.schedule(contextual2)

        contextualDeferred1.assertCompletedWithFalse() // Shown < 2s threshold
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(contextual2))

        // 3. First Task Whisper arrives -> Preempts second Contextual Whisper
        val taskWhisper1 = SchedulableItem.TaskWhisper(createTaskEvent("Task 1"))
        val taskDeferred1 = underTest.schedule(taskWhisper1)

        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(taskWhisper1))

        // 4. Second Task Whisper arrives -> Capacity 1 replaces first Task Whisper immediately
        val taskWhisper2 = SchedulableItem.TaskWhisper(createTaskEvent("Task 2"))
        val taskDeferred2 = underTest.schedule(taskWhisper2)

        assertThat(taskDeferred1.isCompleted).isTrue()
        taskDeferred2.assertNotCompleted()
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(taskWhisper2))

        // 5. Task 2 finishes its duration
        advanceTimeBy(taskWhisper2.duration + 1.milliseconds)
        taskDeferred2.assertCompletedWithTrue()

        // 6. Second Contextual Whisper resumes
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(contextual2))

        // Advance until only 4s remain (< 5s minRemainingDuration)
        val minRemaining = contextual2.resumptionBehavior.minRemainingDuration
        val shownBeforeUiDrop = contextual2.duration - minRemaining + 500.milliseconds
        advanceTimeBy(shownBeforeUiDrop)

        // Temporarily drop availableUi to ICON and restore
        fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
        runCurrent()
        advanceTimeBy(500.milliseconds)
        fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = false
        runCurrent()

        // Remaining duration < 5s floor -> Drops on UI restoration but was shown >= 2s threshold
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        contextualDeferred2.assertCompletedWithTrue()
    }

    @Test
    fun integrationScenario_mixedWorkload_selectiveClearDuringActiveWork_cleansOnlyTargetedType() =
        kosmos.runTest {
            // 1. Start an active Task Whisper
            val taskWhisper = SchedulableItem.TaskWhisper(createTaskEvent("Active Whisper"))
            val taskDeferred = underTest.schedule(taskWhisper)

            // 2. Queue multiple StateIcons and a ContextualWhisper
            val icon1 = SchedulableItem.StateIcon(createStateModel("Icon 1"))
            val icon2 = SchedulableItem.StateIcon(createStateModel("Icon 2"))
            val contextual =
                SchedulableItem.ContextualWhisper(createContextualEvent("Queued Contextual"))
            val iconDeferred1 = underTest.schedule(icon1)
            val iconDeferred2 = underTest.schedule(icon2)
            val contextualDeferred = underTest.schedule(contextual)

            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(taskWhisper))

            // 3. Selective clear only StateIcon items
            underTest.clear { it is SchedulableItem.StateIcon }

            iconDeferred1.assertCompletedWithFalse()
            iconDeferred2.assertCompletedWithFalse()
            taskDeferred.assertNotCompleted()
            contextualDeferred.assertNotCompleted()

            // 4. Active Task Whisper continues running and completes normally
            advanceTimeBy(taskWhisper.duration + 1.milliseconds)

            taskDeferred.assertCompletedWithTrue()

            // 5. Contextual Whisper was preserved in the queue and activates next
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(contextual))
            contextualDeferred.assertNotCompleted()

            advanceTimeBy(contextual.duration + 1.milliseconds)

            contextualDeferred.assertCompletedWithTrue()
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        }

    @Test
    fun integrationScenario_starvation_continuousHighPriorityStreamStarvesQueuedLowPriorityWhisper() =
        kosmos.runTest {
            // 1. A Contextual Whisper is queued (timeout = 61s)
            // while a stream of Task Whispers (each 10s) continuously occupies the scheduler
            val initialTask = SchedulableItem.TaskWhisper(createTaskEvent("Initial Task"))
            val initialDeferred = underTest.schedule(initialTask)

            val contextual =
                SchedulableItem.ContextualWhisper(createContextualEvent("Queued Contextual"))
            val contextualDeferred = underTest.schedule(contextual)

            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(initialTask))
            contextualDeferred.assertNotCompleted()

            advanceTimeBy(initialTask.duration + 1.milliseconds)
            initialDeferred.assertCompletedWithTrue()

            // 2. Stream task whispers 2..6 (t = 10s -> 60s)
            for (i in 2..6) {
                val task = SchedulableItem.TaskWhisper(createTaskEvent("Task $i"))
                val deferred = underTest.schedule(task)
                advanceTimeBy(task.duration + 1.milliseconds)
                deferred.assertCompletedWithTrue()
            }

            // 3. Queue a fresh StateIcon before the end of the whisper stream
            val stateIcon = SchedulableItem.StateIcon(createStateModel("Queued State Icon"))
            val stateDeferred = underTest.schedule(stateIcon)
            stateDeferred.assertNotCompleted()

            // 4. Stream final Task Whisper 7 (t = 60s -> 70s), during which Contextual reaches
            // its 61s timeout and expires
            val task7 = SchedulableItem.TaskWhisper(createTaskEvent("Task 7"))
            val taskDeferred7 = underTest.schedule(task7)
            advanceTimeBy(task7.duration + 1.milliseconds)
            taskDeferred7.assertCompletedWithTrue()

            // Contextual Whisper reaches its timeout without ever being shown
            contextualDeferred.assertCompletedWithFalse()

            // 5. StateIcon was preserved and activates instead of the expired Contextual Whisper
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(stateIcon))
            stateDeferred.assertNotCompleted()

            // Complete StateIcon animation
            stateIcon.onAnimationCompleted.complete(Unit)
            stateDeferred.assertCompletedWithTrue()
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        }
}
