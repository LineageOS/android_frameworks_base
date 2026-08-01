/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.screencapture.common.domain.interactor

import com.android.systemui.mediaprojection.data.model.MediaProjectionState
import com.android.systemui.mediaprojection.data.repository.MediaProjectionRepository
import com.android.systemui.screencapture.common.ScreenCaptureUiScope
import com.android.systemui.screencapture.common.data.repository.ScreenCaptureRecentTaskRepository
import com.android.systemui.screencapture.common.domain.model.ScreenCaptureRecentTask
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapNotNull

@ScreenCaptureUiScope
class ScreenCaptureRecentTaskInteractor
@Inject
constructor(
    repository: ScreenCaptureRecentTaskRepository,
    mediaProjectionRepository: MediaProjectionRepository,
) {
    /** Emits all recent tasks. */
    val recentTasks: Flow<List<ScreenCaptureRecentTask>> =
        repository.recentTasks.mapNotNull { it?.map(::ScreenCaptureRecentTask) }

    /** Emits recent tasks, excluding the actively projected window. */
    val recentTasksExcludingProjected: Flow<List<ScreenCaptureRecentTask>> =
        combine(recentTasks, mediaProjectionRepository.mediaProjectionState) { tasks, state ->
            val projectedTaskId =
                (state as? MediaProjectionState.Projecting.SingleTask)?.task?.taskId
            if (projectedTaskId != null) {
                tasks.filter { it.taskId != projectedTaskId }
            } else {
                tasks
            }
        }
}
