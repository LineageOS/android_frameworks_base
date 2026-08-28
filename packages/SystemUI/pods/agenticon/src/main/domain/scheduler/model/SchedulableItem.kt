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

package com.android.systemui.agenticon.domain.scheduler.model

import com.android.systemui.agenticon.domain.scheduler.AgentIconScheduler
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred

/**
 * This class acts as the central declarative configuration point for events that can be scheduled
 * on the [AgentIconScheduler]. Every implementation holds its payload that contains the originally
 * scheduled data and in addition defines properties and behaviors that are interpreted by the
 * scheduler to determine their order of output into the active state.
 *
 * Most properties for a certain event type are fixed at time of creation but any overridden
 * property can be pulled into the constructor to allow a per-event customization. For example the
 * [duration] of [TaskWhisper] can be exposed in the constructor, so each whisper can define a
 * custom duration. All properties and behaviors can become per-event. The internal per-category
 * queues can be customized on [ItemCategory], the event category itself can be customized per-event
 * to allow for differently prioritized events of the same type.
 *
 * @see ItemCategory
 * @see InsertionBehavior
 * @see InterruptionBehavior
 * @see ResumptionBehavior
 */
interface SchedulableItem {

    /**
     * The category determines which queue the event will be inserted into. The category itself
     * defines several per-category properties.
     */
    val category: ItemCategory

    /**
     * The default duration this event is supposed to stay on screen when no interruptions and/or UI
     * capability changes happen. This duration can be extended when interrupted, according to
     * [ResumptionBehavior].
     */
    val duration: Duration

    /**
     * The maximum wall-clock time after [schedule] that the event can remain in the scheduler. When
     * this time expires, the event will be completed regardless of whether it is currently active
     * or queued. This acts as a guarantee for the caller that the returned [Deferred] will
     * eventually produce a result.
     */
    val timeout: Duration

    /**
     * Indicates the minimum amount of cumulative time an event must have been active on screen for
     * it to be considered shown when the event completes.
     */
    val minActiveDurationToBeConsideredShown: Duration

    /**
     * The behavior of the event when initially inserted into the queue.
     *
     * @see InsertionBehavior
     */
    val insertionBehavior: InsertionBehavior

    /**
     * The behavior of the event when interrupted by a higher-priority event or unavailable UI.
     *
     * @see InterruptionBehavior
     */
    val interruptionBehavior: InterruptionBehavior

    /**
     * The behavior of the event when resumed after an interruption or unavailable UI.
     *
     * @see ResumptionBehavior
     */
    val resumptionBehavior: ResumptionBehavior

    /**
     * Optional deferred signal from the UI indicating when the event has finished animating. When
     * non-null, the active timer awaits this signal instead of using a fixed [duration] delay.
     */
    val onAnimationCompleted: Deferred<Unit>?
        get() = null

    data class TaskWhisper(
        val event: AgentTaskEventModel,
        override val duration: Duration = AgentIconConfig.Whisper.Task.defaultDuration,
    ) : SchedulableItem {
        override val category = ItemCategory.TASK_WHISPER
        override val timeout: Duration = duration * 2 + 1.seconds
        override val minActiveDurationToBeConsideredShown =
            AgentIconConfig.Whisper.minDurationToBeConsideredShown
        override val insertionBehavior = InsertionBehavior.IMMEDIATE
        override val interruptionBehavior = InterruptionBehavior.REQUEUE_START
        override val resumptionBehavior =
            ResumptionBehavior.Restart(
                maxActiveDuration = duration * 2,
                minRemainingDuration = AgentIconConfig.Whisper.Task.minRemainingDuration,
            )
    }

    data class ContextualWhisper(
        val event: AgentContextualEventModel,
        override val duration: Duration = AgentIconConfig.Whisper.Contextual.defaultDuration,
    ) : SchedulableItem {
        override val category = ItemCategory.CONTEXTUAL_WHISPER
        override val timeout: Duration = duration * 2 + 1.seconds
        override val minActiveDurationToBeConsideredShown =
            AgentIconConfig.Whisper.minDurationToBeConsideredShown
        override val insertionBehavior = InsertionBehavior.IMMEDIATE
        override val interruptionBehavior = InterruptionBehavior.REQUEUE_START
        override val resumptionBehavior =
            ResumptionBehavior.Remaining(
                minRemainingDuration =
                    duration - AgentIconConfig.Whisper.Contextual.minShownDuration
            )
    }

    data class StateIcon(
        val state: AgentTaskStateModel,
        override val insertionBehavior: InsertionBehavior =
            if (state.shouldInterruptPreviousAnimation) InsertionBehavior.REPLACE_CATEGORY
            else InsertionBehavior.END,
    ) : SchedulableItem {
        override val onAnimationCompleted = CompletableDeferred<Unit>()

        override val category = ItemCategory.STATE_ICON
        override val duration = AgentIconConfig.Icon.maxSingleLoopAnimationDuration
        override val timeout = AgentIconConfig.Icon.timeout
        override val minActiveDurationToBeConsideredShown = Duration.ZERO
        override val interruptionBehavior = InterruptionBehavior.DROP
        override val resumptionBehavior = ResumptionBehavior.Never
    }
}

// *****************************************************************
// Convenience extension methods for [AgentIconScheduler.schedule] *
// *****************************************************************

suspend fun AgentIconScheduler.schedule(
    event: AgentTaskEventModel,
    duration: Duration = AgentIconConfig.Whisper.Task.defaultDuration,
): Deferred<Boolean> = schedule(SchedulableItem.TaskWhisper(event, duration = duration))

suspend fun AgentIconScheduler.schedule(
    event: AgentContextualEventModel,
    duration: Duration = AgentIconConfig.Whisper.Contextual.defaultDuration,
): Deferred<Boolean> = schedule(SchedulableItem.ContextualWhisper(event, duration = duration))

suspend fun AgentIconScheduler.schedule(state: AgentTaskStateModel): Deferred<Boolean> =
    schedule(SchedulableItem.StateIcon(state))
