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

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.agentIconUiStateInteractor
import com.android.systemui.agenticon.domain.scheduler.model.InsertionBehavior
import com.android.systemui.agenticon.domain.scheduler.model.InterruptionBehavior
import com.android.systemui.agenticon.domain.scheduler.model.ItemCategory
import com.android.systemui.agenticon.domain.scheduler.model.ResumptionBehavior
import com.android.systemui.agenticon.domain.scheduler.model.SchedulerState
import com.android.systemui.agenticon.domain.scheduler.model.TestSchedulableItem
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.coroutines.assertCompletedWithFalse
import com.android.systemui.coroutines.assertCompletedWithTrue
import com.android.systemui.coroutines.assertNotCompleted
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.statusbar.chips.domain.interactor.fakePrivacySensitiveChipInteractor
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Behavioral unit tests for [AgentIconScheduler] verifying the behavior matrix using custom
 * configured [TestSchedulableItem] instances.
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class AgentIconSchedulerBehaviorTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val underTest = kosmos.agentIconScheduler

    @Before
    fun setUp() {
        underTest.start()
    }

    // =============================================================================================
    // 1. Insertion Behaviors
    // =============================================================================================

    @Test
    fun insertionBehavior_end_appendsToBucketQueue() = kosmos.runTest {
        val activeEvent = TestSchedulableItem(name = "Active", category = ItemCategory.STATE_ICON)
        val endEvent1 =
            TestSchedulableItem(
                name = "End 1",
                category = ItemCategory.STATE_ICON,
                insertionBehavior = InsertionBehavior.END,
            )
        val endEvent2 =
            TestSchedulableItem(
                name = "End 2",
                category = ItemCategory.STATE_ICON,
                insertionBehavior = InsertionBehavior.END,
            )

        underTest.schedule(activeEvent)
        underTest.schedule(endEvent1)
        underTest.schedule(endEvent2)

        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(activeEvent))

        advanceTimeBy(activeEvent.duration + 1.milliseconds)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(endEvent1))

        advanceTimeBy(endEvent1.duration + 1.milliseconds)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(endEvent2))

        advanceTimeBy(endEvent2.duration + 1.milliseconds)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
    }

    @Test
    fun insertionBehavior_start_prependsToBucketQueue() = kosmos.runTest {
        val activeEvent = TestSchedulableItem(name = "Active", category = ItemCategory.STATE_ICON)
        val endEvent =
            TestSchedulableItem(
                name = "End",
                category = ItemCategory.STATE_ICON,
                insertionBehavior = InsertionBehavior.END,
            )
        val startEvent =
            TestSchedulableItem(
                name = "Start",
                category = ItemCategory.STATE_ICON,
                insertionBehavior = InsertionBehavior.START,
            )

        underTest.schedule(activeEvent)
        underTest.schedule(endEvent)
        underTest.schedule(startEvent)

        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(activeEvent))

        // When active finishes, startEvent plays before endEvent
        advanceTimeBy(activeEvent.duration + 1.milliseconds)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(startEvent))

        advanceTimeBy(startEvent.duration + 1.milliseconds)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(endEvent))
    }

    @Test
    fun insertionBehavior_immediate_higherPriority_interruptsActiveImmediately() = kosmos.runTest {
        val lowPriorityActive =
            TestSchedulableItem(
                name = "Low Priority Active",
                category = ItemCategory.STATE_ICON, // priority 10
            )
        val highPriorityImmediate =
            TestSchedulableItem(
                name = "High Priority Immediate",
                category = ItemCategory.TASK_WHISPER, // priority 100
                insertionBehavior = InsertionBehavior.IMMEDIATE,
            )

        val lowDeferred = underTest.schedule(lowPriorityActive)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(lowPriorityActive))

        val highDeferred = underTest.schedule(highPriorityImmediate)

        // Low priority item is interrupted immediately
        assertThat(lowDeferred.isCompleted).isTrue()
        assertThat(underTest.activeState.value)
            .isEqualTo(SchedulerState.Active(highPriorityImmediate))

        advanceTimeBy(highPriorityImmediate.duration + 1.milliseconds)

        assertThat(highDeferred.isCompleted).isTrue()
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
    }

    @Test
    fun insertionBehavior_immediate_equalPriority_sameCategory_interruptsActiveImmediately() =
        kosmos.runTest {
            val firstWhisper =
                TestSchedulableItem(
                    name = "First Whisper",
                    category = ItemCategory.TASK_WHISPER,
                    insertionBehavior = InsertionBehavior.IMMEDIATE,
                )
            val secondWhisper =
                TestSchedulableItem(
                    name = "Second Whisper",
                    category = ItemCategory.TASK_WHISPER,
                    insertionBehavior = InsertionBehavior.IMMEDIATE,
                )

            val firstDeferred = underTest.schedule(firstWhisper)
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(firstWhisper))

            val secondDeferred = underTest.schedule(secondWhisper)

            // First whisper replaced and completed immediately
            assertThat(firstDeferred.isCompleted).isTrue()
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(secondWhisper))

            advanceTimeBy(secondWhisper.duration + 1.milliseconds)

            assertThat(secondDeferred.isCompleted).isTrue()
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        }

    @Test
    fun insertionBehavior_immediate_lowerPriority_doesNotInterruptActive_enqueuesAtHeadOfBucket() =
        kosmos.runTest {
            val highPriorityActive =
                TestSchedulableItem(
                    name = "High Priority Active",
                    category = ItemCategory.TASK_WHISPER, // priority 100
                )
            val lowPriorityExisting =
                TestSchedulableItem(
                    name = "Low Priority Existing",
                    category = ItemCategory.STATE_ICON, // priority 10
                    insertionBehavior = InsertionBehavior.END,
                )
            val lowPriorityImmediate =
                TestSchedulableItem(
                    name = "Low Priority Immediate",
                    category = ItemCategory.STATE_ICON, // priority 10
                    insertionBehavior = InsertionBehavior.IMMEDIATE,
                )

            val highDeferred = underTest.schedule(highPriorityActive)
            underTest.schedule(lowPriorityExisting)

            // Low priority IMMEDIATE arrives while high priority is active
            val immediateDeferred = underTest.schedule(lowPriorityImmediate)

            // High priority active is NOT interrupted
            assertThat(underTest.activeState.value)
                .isEqualTo(SchedulerState.Active(highPriorityActive))
            highDeferred.assertNotCompleted()
            immediateDeferred.assertNotCompleted()

            // When high priority finishes, lowPriorityImmediate (prepended) plays before
            // lowPriorityExisting
            advanceTimeBy(highPriorityActive.duration + 1.milliseconds)

            assertThat(highDeferred.isCompleted).isTrue()
            assertThat(underTest.activeState.value)
                .isEqualTo(SchedulerState.Active(lowPriorityImmediate))

            advanceTimeBy(lowPriorityImmediate.duration + 1.milliseconds)

            assertThat(immediateDeferred.isCompleted).isTrue()
            assertThat(underTest.activeState.value)
                .isEqualTo(SchedulerState.Active(lowPriorityExisting))
        }

    @Test
    fun insertionBehavior_replaceCategory_clearsQueuedCategoryEntriesAndBecomesActiveImmediately() =
        kosmos.runTest {
            val activeIcon =
                TestSchedulableItem(
                    name = "Active Icon",
                    category = ItemCategory.STATE_ICON,
                    insertionBehavior = InsertionBehavior.END,
                    minActiveDurationToBeConsideredShown = Duration.ZERO,
                )
            val queuedIcon1 =
                TestSchedulableItem(
                    name = "Queued Icon 1",
                    category = ItemCategory.STATE_ICON,
                    insertionBehavior = InsertionBehavior.END,
                )
            val queuedIcon2 =
                TestSchedulableItem(
                    name = "Queued Icon 2",
                    category = ItemCategory.STATE_ICON,
                    insertionBehavior = InsertionBehavior.END,
                )
            val replaceIcon =
                TestSchedulableItem(
                    name = "Replace Category Icon",
                    category = ItemCategory.STATE_ICON,
                    insertionBehavior = InsertionBehavior.REPLACE_CATEGORY,
                )

            val activeDeferred = underTest.schedule(activeIcon)
            val queuedDeferred1 = underTest.schedule(queuedIcon1)
            val queuedDeferred2 = underTest.schedule(queuedIcon2)

            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(activeIcon))
            activeDeferred.assertNotCompleted()
            queuedDeferred1.assertNotCompleted()
            queuedDeferred2.assertNotCompleted()

            val replaceDeferred = underTest.schedule(replaceIcon)

            // Active icon is interrupted and completed; queued icons are cleared and completed with
            // false
            activeDeferred.assertCompletedWithTrue()
            queuedDeferred1.assertCompletedWithFalse()
            queuedDeferred2.assertCompletedWithFalse()

            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(replaceIcon))
            replaceDeferred.assertNotCompleted()

            advanceTimeBy(replaceIcon.duration + 1.milliseconds)

            replaceDeferred.assertCompletedWithTrue()
            // Since previous queued icons were cleared, scheduler transitions to Idle
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        }

    @Test
    fun insertionBehavior_replaceCategory_lowerPriority_clearsQueuedCategoryEntriesAndWaitsAtHead() =
        kosmos.runTest {
            val highPriorityActive =
                TestSchedulableItem(
                    name = "High Priority Active",
                    category = ItemCategory.TASK_WHISPER, // priority 100
                )
            val lowPriorityExisting1 =
                TestSchedulableItem(
                    name = "Low Priority Existing 1",
                    category = ItemCategory.STATE_ICON, // priority 10
                    insertionBehavior = InsertionBehavior.END,
                )
            val lowPriorityExisting2 =
                TestSchedulableItem(
                    name = "Low Priority Existing 2",
                    category = ItemCategory.STATE_ICON, // priority 10
                    insertionBehavior = InsertionBehavior.END,
                )
            val lowPriorityReplace =
                TestSchedulableItem(
                    name = "Low Priority Replace",
                    category = ItemCategory.STATE_ICON, // priority 10
                    insertionBehavior = InsertionBehavior.REPLACE_CATEGORY,
                )

            val highDeferred = underTest.schedule(highPriorityActive)
            val queuedDeferred1 = underTest.schedule(lowPriorityExisting1)
            val queuedDeferred2 = underTest.schedule(lowPriorityExisting2)

            // REPLACE_CATEGORY item arrives while high priority is active
            val replaceDeferred = underTest.schedule(lowPriorityReplace)

            // High priority active is NOT interrupted
            assertThat(underTest.activeState.value)
                .isEqualTo(SchedulerState.Active(highPriorityActive))
            highDeferred.assertNotCompleted()
            replaceDeferred.assertNotCompleted()

            // But existing queued icons in the same category were cleared
            queuedDeferred1.assertCompletedWithFalse()
            queuedDeferred2.assertCompletedWithFalse()

            // When high priority finishes, lowPriorityReplace plays
            advanceTimeBy(highPriorityActive.duration + 1.milliseconds)

            assertThat(highDeferred.isCompleted).isTrue()
            assertThat(underTest.activeState.value)
                .isEqualTo(SchedulerState.Active(lowPriorityReplace))

            advanceTimeBy(lowPriorityReplace.duration + 1.milliseconds)

            assertThat(replaceDeferred.isCompleted).isTrue()
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        }

    // =============================================================================================
    // 2. Interruption Behaviors
    // =============================================================================================

    @Test
    fun interruptionBehavior_drop_cancelsAndCompletesImmediately() = kosmos.runTest {
        val activeEvent =
            TestSchedulableItem(
                name = "Droppable Active",
                category = ItemCategory.STATE_ICON,
                interruptionBehavior = InterruptionBehavior.DROP,
                duration = 6.seconds,
                minActiveDurationToBeConsideredShown = 2.seconds,
            )
        val interruptingEvent =
            TestSchedulableItem(name = "Interruptor", category = ItemCategory.TASK_WHISPER)

        val activeDeferred = underTest.schedule(activeEvent)

        // Show for less than minActiveDurationToBeConsideredShown
        val shownDuration = activeEvent.minActiveDurationToBeConsideredShown / 2
        advanceTimeBy(shownDuration)

        underTest.schedule(interruptingEvent)

        // Interrupted and dropped -> completed with isConsideredShown = false
        activeDeferred.assertCompletedWithFalse()
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(interruptingEvent))
    }

    @Test
    fun interruptionBehavior_requeueStart_resumesBeforeOtherQueuedItems() = kosmos.runTest {
        val activeEvent =
            TestSchedulableItem(
                name = "Requeue Start Active",
                category = ItemCategory.STATE_ICON,
                duration = 6.seconds,
                interruptionBehavior = InterruptionBehavior.REQUEUE_START,
                resumptionBehavior = ResumptionBehavior.Remaining(minRemainingDuration = 1.seconds),
            )
        val queuedPeer =
            TestSchedulableItem(
                name = "Queued Peer",
                category = ItemCategory.STATE_ICON,
                insertionBehavior = InsertionBehavior.END,
            )
        val interruptingEvent =
            TestSchedulableItem(name = "Interruptor", category = ItemCategory.TASK_WHISPER)

        val activeDeferred = underTest.schedule(activeEvent)
        underTest.schedule(queuedPeer)

        val shownDuration = activeEvent.duration / 3
        advanceTimeBy(shownDuration)

        // Interrupt activeEvent
        val interruptDeferred = underTest.schedule(interruptingEvent)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(interruptingEvent))

        // Interruptor finishes
        advanceTimeBy(interruptingEvent.duration + 1.milliseconds)
        assertThat(interruptDeferred.isCompleted).isTrue()

        // REQUEUE_START: activeEvent resumes before queuedPeer
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(activeEvent))

        // Finish remaining duration of activeEvent
        advanceTimeBy(activeEvent.duration - shownDuration + 1.milliseconds)

        activeDeferred.assertCompletedWithTrue()

        // queuedPeer plays next
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(queuedPeer))
    }

    @Test
    fun interruptionBehavior_requeueEnd_resumesAfterOtherQueuedItems() = kosmos.runTest {
        val activeEvent =
            TestSchedulableItem(
                name = "Requeue End Active",
                category = ItemCategory.STATE_ICON,
                duration = 6.seconds,
                interruptionBehavior = InterruptionBehavior.REQUEUE_END,
                resumptionBehavior = ResumptionBehavior.Remaining(minRemainingDuration = 1.seconds),
            )
        val queuedPeer =
            TestSchedulableItem(
                name = "Queued Peer",
                category = ItemCategory.STATE_ICON,
                insertionBehavior = InsertionBehavior.END,
            )
        val interruptingEvent =
            TestSchedulableItem(name = "Interruptor", category = ItemCategory.TASK_WHISPER)

        val activeDeferred = underTest.schedule(activeEvent)
        val peerDeferred = underTest.schedule(queuedPeer)

        val shownDuration = activeEvent.duration / 3
        advanceTimeBy(shownDuration)

        // Interrupt activeEvent
        val interruptDeferred = underTest.schedule(interruptingEvent)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(interruptingEvent))

        // Interruptor finishes
        advanceTimeBy(interruptingEvent.duration + 1.milliseconds)
        assertThat(interruptDeferred.isCompleted).isTrue()

        // REQUEUE_END: queuedPeer was already in bucket, so queuedPeer plays BEFORE requeued
        // activeEvent
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(queuedPeer))

        // Finish queuedPeer
        advanceTimeBy(queuedPeer.duration + 1.milliseconds)
        assertThat(peerDeferred.isCompleted).isTrue()

        // Now activeEvent resumes for its remaining duration
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(activeEvent))

        advanceTimeBy(activeEvent.duration - shownDuration + 1.milliseconds)

        activeDeferred.assertCompletedWithTrue()
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
    }

    // =============================================================================================
    // 3. Resumption Behaviors
    // =============================================================================================

    @Test
    fun resumptionBehavior_never_dropsOnResumeIfAlreadyActivated() = kosmos.runTest {
        val event =
            TestSchedulableItem(
                name = "Never Resume",
                category = ItemCategory.STATE_ICON,
                duration = 6.seconds,
                minActiveDurationToBeConsideredShown = 2.seconds,
                interruptionBehavior = InterruptionBehavior.REQUEUE_START,
                resumptionBehavior = ResumptionBehavior.Never,
            )
        val interruptor =
            TestSchedulableItem(name = "Interruptor", category = ItemCategory.TASK_WHISPER)

        val deferred = underTest.schedule(event)

        // Show for 3s (>= 2s minActiveDurationToBeConsideredShown)
        val shownDuration = event.minActiveDurationToBeConsideredShown + 1.seconds
        advanceTimeBy(shownDuration)

        // Interrupt -> Requeued
        underTest.schedule(interruptor)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(interruptor))

        // Finish interruptor
        advanceTimeBy(interruptor.duration + 1.milliseconds)

        // When activating event with ResumptionBehavior.Never and totalActiveDuration > 0, it
        // drops
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        deferred.assertCompletedWithTrue() // Shown for 3s >= 2s
    }

    @Test
    fun resumptionBehavior_never_notDroppedIfNeverActivated_playsForFullDuration() =
        kosmos.runTest {
            val initialActive =
                TestSchedulableItem(
                    name = "Initial Active",
                    category = ItemCategory.TASK_WHISPER,
                    duration = 3.seconds,
                )
            val queuedNeverResumeEvent =
                TestSchedulableItem(
                    name = "Queued Never Resume Event",
                    category = ItemCategory.STATE_ICON,
                    duration = 4.seconds,
                    minActiveDurationToBeConsideredShown = 2.seconds,
                    insertionBehavior = InsertionBehavior.END,
                    resumptionBehavior = ResumptionBehavior.Never,
                )

            underTest.schedule(initialActive)
            val deferred = underTest.schedule(queuedNeverResumeEvent)

            // Initial event is active, queued event is waiting in queue (totalActiveDuration == 0)
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(initialActive))

            // Advance time until initial active event finishes
            advanceTimeBy(initialActive.duration + 1.milliseconds)

            // Queued event was never activated before, so it must activate and play for its full
            // duration
            assertThat(underTest.activeState.value)
                .isEqualTo(SchedulerState.Active(queuedNeverResumeEvent))
            deferred.assertNotCompleted()

            // Advance through the full duration
            advanceTimeBy(queuedNeverResumeEvent.duration + 1.milliseconds)

            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
            deferred.assertCompletedWithTrue()
        }

    @Test
    fun resumptionBehavior_restart_restartsForFullDuration_cappedAtMaxActiveDuration() =
        kosmos.runTest {
            val event =
                TestSchedulableItem(
                    name = "Restart Event",
                    category = ItemCategory.STATE_ICON,
                    duration = 4.seconds,
                    interruptionBehavior = InterruptionBehavior.REQUEUE_START,
                    resumptionBehavior =
                        ResumptionBehavior.Restart(
                            maxActiveDuration = 6.seconds,
                            minRemainingDuration = 1.seconds,
                        ),
                )
            val interruptor =
                TestSchedulableItem(name = "Interruptor", category = ItemCategory.TASK_WHISPER)

            val deferred = underTest.schedule(event)

            // Show for valid duration before interruption (remaining >= minRemainingDuration)
            val restartBehavior = event.resumptionBehavior as ResumptionBehavior.Restart
            val firstShown = event.duration - restartBehavior.minRemainingDuration
            advanceTimeBy(firstShown)

            // Interrupt
            underTest.schedule(interruptor)
            advanceTimeBy(interruptor.duration + 1.milliseconds)

            // Resumes with Restart: remaining budget = maxActiveDuration - firstShown (< duration)
            val remainingBudget = restartBehavior.maxActiveDuration - firstShown
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(event))

            // Advance almost full remaining budget -> Still active
            advanceTimeBy(remainingBudget - 100.milliseconds)
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(event))

            // Advance remaining 100ms -> Completes at remainingBudget (total active =
            // maxActiveDuration)
            advanceTimeBy(100.milliseconds + 1.milliseconds)

            deferred.assertCompletedWithTrue()
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        }

    @Test
    fun resumptionBehavior_restart_dropsOnResumeIfRemainingDurationLessThanMinRemaining() =
        kosmos.runTest {
            val event =
                TestSchedulableItem(
                    name = "Drop on Resume",
                    category = ItemCategory.STATE_ICON,
                    duration = 5.seconds,
                    minActiveDurationToBeConsideredShown = 2.seconds,
                    interruptionBehavior = InterruptionBehavior.REQUEUE_START,
                    resumptionBehavior =
                        ResumptionBehavior.Restart(
                            maxActiveDuration = 10.seconds,
                            minRemainingDuration = 3.seconds,
                        ),
                )
            val interruptor =
                TestSchedulableItem(name = "Interruptor", category = ItemCategory.TASK_WHISPER)

            val deferred = underTest.schedule(event)

            // Show for 2.5s (remainingDuration = 5s - 2.5s = 2.5s < minRemainingDuration 3s)
            val shownDuration =
                event.duration -
                    (event.resumptionBehavior as ResumptionBehavior.Restart).minRemainingDuration +
                    500.milliseconds
            advanceTimeBy(shownDuration)

            // Interrupt
            underTest.schedule(interruptor)
            advanceTimeBy(interruptor.duration + 1.milliseconds)

            // Drops on activation because remainingDuration < minRemainingDuration
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
            deferred.assertCompletedWithTrue() // Was active for 2.5s >= 2s
        }

    @Test
    fun resumptionBehavior_remaining_resumesForRemainingDuration() = kosmos.runTest {
        val event =
            TestSchedulableItem(
                name = "Remaining Event",
                category = ItemCategory.STATE_ICON,
                duration = 6.seconds,
                interruptionBehavior = InterruptionBehavior.REQUEUE_START,
                resumptionBehavior = ResumptionBehavior.Remaining(minRemainingDuration = 1.seconds),
            )
        val interruptor =
            TestSchedulableItem(name = "Interruptor", category = ItemCategory.TASK_WHISPER)

        val deferred = underTest.schedule(event)

        val firstShown = event.duration / 3 // 2s
        advanceTimeBy(firstShown)

        underTest.schedule(interruptor)
        advanceTimeBy(interruptor.duration + 1.milliseconds)

        // Resumes for remaining 4s
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(event))

        advanceTimeBy(event.duration - firstShown + 1.milliseconds)

        deferred.assertCompletedWithTrue()
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
    }

    @Test
    fun resumptionBehavior_remaining_dropsOnResumeIfRemainingDurationLessThanOrEqualToMinRemaining() =
        kosmos.runTest {
            val minRemaining = 2.seconds
            val event =
                TestSchedulableItem(
                    name = "Remaining Drop",
                    category = ItemCategory.STATE_ICON,
                    duration = 6.seconds,
                    minActiveDurationToBeConsideredShown = 2.seconds,
                    interruptionBehavior = InterruptionBehavior.REQUEUE_START,
                    resumptionBehavior =
                        ResumptionBehavior.Remaining(minRemainingDuration = minRemaining),
                )
            val interruptor =
                TestSchedulableItem(name = "Interruptor", category = ItemCategory.TASK_WHISPER)

            val deferred = underTest.schedule(event)

            // Show for 4.5s -> remaining is 1.5s <= minRemaining (2s)
            val firstShown = event.duration - minRemaining + 500.milliseconds
            advanceTimeBy(firstShown)

            underTest.schedule(interruptor)
            advanceTimeBy(interruptor.duration + 1.milliseconds)

            // Drops on activation because remaining <= minRemainingDuration
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
            deferred.assertCompletedWithTrue()
        }

    // =============================================================================================
    // 4. Available UI Transitions & Preemption
    // =============================================================================================

    @Test
    fun availableUi_privacyChipActive_whisperWaitsAndIconRuns_preemptsWhenChipDismissed() =
        kosmos.runTest {
            // Start with privacy chip active -> AvailableUi demoted to ICON
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
            runCurrent()

            // State icon (priority 10, requiredUi = ICON) activates immediately
            val stateIcon =
                TestSchedulableItem(
                    name = "State Icon",
                    category = ItemCategory.STATE_ICON,
                    duration = 10.seconds,
                    interruptionBehavior = InterruptionBehavior.REQUEUE_START,
                    resumptionBehavior =
                        ResumptionBehavior.Remaining(minRemainingDuration = 1.seconds),
                )
            val iconDeferred = underTest.schedule(stateIcon)
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(stateIcon))

            // High priority entry (priority 100, requiredUi = SHORT_WHISPER) stays in queue
            val highPriorityWhisper =
                TestSchedulableItem(
                    name = "High Priority Whisper",
                    category = ItemCategory.TASK_WHISPER,
                    duration = 5.seconds,
                )
            val whisperDeferred = underTest.schedule(highPriorityWhisper)

            // State icon is NOT interrupted while available UI is limited to ICON
            val firstShown = stateIcon.duration / 5
            advanceTimeBy(firstShown)
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(stateIcon))

            // Capability restored: High priority whisper preempts active icon
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = false
            runCurrent()

            assertThat(underTest.activeState.value)
                .isEqualTo(SchedulerState.Active(highPriorityWhisper))

            // High priority event finishes
            advanceTimeBy(highPriorityWhisper.duration + 1.milliseconds)
            assertThat(whisperDeferred.isCompleted).isTrue()

            // State icon resumes for remaining duration
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(stateIcon))

            advanceTimeBy(stateIcon.duration - firstShown + 1.milliseconds)

            iconDeferred.assertCompletedWithTrue()
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        }

    @Test
    fun availableUi_clearDuringRestrictedUi_drainsQueuedAndActiveEntries_staysIdleOnRestoration() =
        kosmos.runTest {
            val whisperEvent =
                TestSchedulableItem(
                    name = "Whisper Event",
                    category = ItemCategory.TASK_WHISPER,
                    duration = 5.seconds,
                )
            val iconEvent =
                TestSchedulableItem(
                    name = "State Icon Event",
                    category = ItemCategory.STATE_ICON,
                    duration = 5.seconds,
                )

            val whisperDeferred = underTest.schedule(whisperEvent)
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(whisperEvent))

            // availableUi drops to ICON -> whisper is interrupted and requeued, scheduler goes Idle
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
            runCurrent()
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)

            // Schedule state icon while availableUi is ICON -> activates
            val iconDeferred = underTest.schedule(iconEvent)
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(iconEvent))

            // Clear while availableUi is restricted
            underTest.clear()

            assertThat(whisperDeferred.isCompleted).isTrue()
            assertThat(iconDeferred.isCompleted).isTrue()
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)

            // Restore availableUi to SHORT_WHISPER -> Should stay Idle, no phantom entries
            // activated
            fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = false
            runCurrent()

            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        }

    @Test
    fun availableUi_whisperWaiting_iconAllowed_iconSchedulesWhileWhisperWaits() = kosmos.runTest {
        // Set availableUi to ICON (e.g. only Shade is attached)
        agentIconUiStateInteractor.unregisterSurface(AgentIconLocation.TEST)
        agentIconUiStateInteractor.registerSurface(AgentIconLocation.SHADE)
        runCurrent()

        val whisper =
            TestSchedulableItem(
                name = "Waiting Whisper",
                category = ItemCategory.TASK_WHISPER,
                duration = 5.seconds,
            )
        val icon =
            TestSchedulableItem(
                name = "Allowed Icon",
                category = ItemCategory.STATE_ICON,
                duration = 2.seconds,
            )

        val whisperDeferred = underTest.schedule(whisper)
        val iconDeferred = underTest.schedule(icon)

        // availableUi is ICON, so icon activates despite lower priority
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(icon))

        advanceTimeBy(icon.duration + 1.milliseconds)
        iconDeferred.assertCompletedWithTrue()

        // After icon finishes, whisper still cannot display -> idle
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)

        // Test surface attached (availableUi = SHORT_WHISPER) -> whisper now activates
        agentIconUiStateInteractor.registerSurface(AgentIconLocation.TEST)
        runCurrent()

        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(whisper))
        advanceTimeBy(whisper.duration + 1.milliseconds)
        whisperDeferred.assertCompletedWithTrue()
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
    }

    @Test
    fun availableUi_none_activeIconInterrupted_requeuedAndResumedWhenAvailable() = kosmos.runTest {
        val icon =
            TestSchedulableItem(
                name = "Resumable Icon",
                category = ItemCategory.STATE_ICON,
                duration = 10.seconds,
                interruptionBehavior = InterruptionBehavior.REQUEUE_START,
                resumptionBehavior = ResumptionBehavior.Remaining(minRemainingDuration = 1.seconds),
            )

        val iconDeferred = underTest.schedule(icon)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(icon))

        val firstShown = 3.seconds
        advanceTimeBy(firstShown)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(icon))

        // No UI attached (availableUi = NONE) -> active icon interrupted, scheduler goes Idle
        agentIconUiStateInteractor.unregisterSurface(AgentIconLocation.TEST)
        runCurrent()

        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        iconDeferred.assertNotCompleted()

        // While availableUi is NONE, new whisper and icon scheduled -> stay in queue
        val queuedWhisper =
            TestSchedulableItem(
                name = "Queued Whisper",
                category = ItemCategory.TASK_WHISPER,
                duration = 5.seconds,
            )
        val whisperDeferred = underTest.schedule(queuedWhisper)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)

        // Icon-only UI attached (availableUi = ICON): icon resumes, whisper still waits
        agentIconUiStateInteractor.registerSurface(AgentIconLocation.SHADE)
        runCurrent()

        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(icon))

        // Icon runs remaining duration
        advanceTimeBy(icon.duration - firstShown + 1.milliseconds)
        iconDeferred.assertCompletedWithTrue()

        // After icon finishes, whisper still cannot display
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)

        // Test surface attached (availableUi = SHORT_WHISPER): whisper runs
        agentIconUiStateInteractor.registerSurface(AgentIconLocation.TEST)
        runCurrent()

        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(queuedWhisper))
        advanceTimeBy(queuedWhisper.duration + 1.milliseconds)
        whisperDeferred.assertCompletedWithTrue()
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
    }

    // =============================================================================================
    // 5. Watchdog & Completion Signals
    // =============================================================================================

    @Test
    fun animationCompletedSignal_completesImmediatelyWhenDeferredFinished() = kosmos.runTest {
        val animationSignal = CompletableDeferred<Unit>()
        val event =
            TestSchedulableItem(
                name = "Animated Event",
                category = ItemCategory.STATE_ICON,
                duration = 5.seconds,
                onAnimationCompleted = animationSignal,
            )

        val deferred = underTest.schedule(event)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(event))
        deferred.assertNotCompleted()

        // Complete animation signal well before duration
        animationSignal.complete(Unit)

        deferred.assertCompletedWithTrue()
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
    }

    @Test
    fun animationCompletedSignal_safetyBufferFallback_completesAfterDurationPlusBuffer() =
        kosmos.runTest {
            val animationSignal = CompletableDeferred<Unit>()
            val event =
                TestSchedulableItem(
                    name = "Stuck Animation",
                    category = ItemCategory.STATE_ICON,
                    duration = 3.seconds,
                    onAnimationCompleted = animationSignal,
                )

            val deferred = underTest.schedule(event)
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(event))

            // Advance past duration + safety buffer without completing signal
            advanceTimeBy(
                event.duration + AgentIconConfig.Icon.animationSafetyBuffer + 1.milliseconds
            )

            // Completes via safety timeout
            deferred.assertCompletedWithTrue()
            assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
        }

    @Test
    fun watchdogTimeout_queuedItem_droppedWhenTimeoutExpires() = kosmos.runTest {
        // Keep availableUi limited to ICON (whisper stays queued)
        fakePrivacySensitiveChipInteractor.hasPrivacySensitiveChip.value = true
        runCurrent()

        val event =
            TestSchedulableItem(
                name = "Queued Timeout",
                category = ItemCategory.TASK_WHISPER,
                timeout = 10.seconds,
            )

        val deferred = underTest.schedule(event)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)

        // Advance past timeout while queued
        advanceTimeBy(event.timeout + 1.milliseconds)

        deferred.assertCompletedWithFalse() // Never shown
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
    }

    @Test
    fun watchdogTimeout_activeItem_forceFinishedWhenTimeoutExpires() = kosmos.runTest {
        val signal = CompletableDeferred<Unit>()
        val event =
            TestSchedulableItem(
                name = "Active Timeout",
                category = ItemCategory.STATE_ICON,
                duration = 20.seconds,
                timeout = 10.seconds,
                onAnimationCompleted = signal,
            )

        val deferred = underTest.schedule(event)
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Active(event))

        // Advance time past watchdog timeout
        advanceTimeBy(event.timeout + 1.milliseconds)

        assertThat(deferred.isCompleted).isTrue()
        assertThat(underTest.activeState.value).isEqualTo(SchedulerState.Idle)
    }
}
