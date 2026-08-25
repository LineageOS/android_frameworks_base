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

/** Represents the active state emitted by [AgentIconScheduler]. */
sealed interface SchedulerState {
    /** Indicates that no event is currently active. */
    data object Idle : SchedulerState

    /** Indicates that [event] is currently active. */
    data class Active(val event: SchedulableItem) : SchedulerState
}
