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

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred

/**
 * Configurable [SchedulableItem] for testing scheduler behaviors without depending on production
 * event configurations.
 */
data class TestSchedulableItem(
    val name: String = "TestEvent",
    override val category: ItemCategory = ItemCategory.TASK_WHISPER,
    override val duration: Duration = 5.seconds,
    override val timeout: Duration = 15.seconds,
    override val minActiveDurationToBeConsideredShown: Duration = 2.seconds,
    override val insertionBehavior: InsertionBehavior = InsertionBehavior.END,
    override val interruptionBehavior: InterruptionBehavior = InterruptionBehavior.DROP,
    override val resumptionBehavior: ResumptionBehavior = ResumptionBehavior.Never,
    override val onAnimationCompleted: CompletableDeferred<Unit>? = null,
) : SchedulableItem
