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

package com.android.wm.shell.compatui.letterbox.lifecycle

import android.graphics.Point
import android.graphics.Rect
import android.os.IBinder
import android.view.SurfaceControl
import android.window.TransitionInfo.Change
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.compatui.letterbox.config.LetterboxDependenciesHelper
import com.android.wm.shell.compatui.letterbox.state.LetterboxTaskInfoRepository
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_APP_COMPAT
import com.android.wm.shell.shared.TransitionUtil.isClosingType

/**
 * [LetterboxLifecycleEventFactory] implementation which creates a [LetterboxLifecycleEvent] from a
 * [TransitionInfo.Change] using a [ActivityTransitionInfo] when present.
 */
class ActivityLetterboxLifecycleEventFactory(
    private val taskRepository: LetterboxTaskInfoRepository,
    private val letterboxDependenciesHelper: LetterboxDependenciesHelper,
) : LetterboxLifecycleEventFactory {

    companion object {
        @JvmStatic private val TAG = "ActivityLetterboxLifecycleEventFactory"
    }

    override fun canHandle(change: Change): Boolean = change.activityTransitionInfo != null

    // TODO(b/382423480): Extract common behaviour from different LetterboxLifecycleEventFactories.
    override fun createLifecycleEvent(change: Change): LetterboxLifecycleEvent? {
        val activityTransitionInfo = change.activityTransitionInfo
        val taskBoundsAbs = change.endAbsBounds

        val useActivityLeash = Flags.appCompatRefactoringUseActivityLeashForLetterboxing()
        val isClosingWithActivityLeash = useActivityLeash && isClosingType(change.mode)
        val letterboxBoundsTmp =
            if (isClosingWithActivityLeash) null
            else activityTransitionInfo?.appCompatTransitionInfo?.letterboxBounds
        val taskId = activityTransitionInfo?.taskId ?: -1
        taskRepository.find(taskId)?.let { taskItem ->
            val isLetterboxed =
                !isClosingWithActivityLeash &&
                    letterboxBoundsTmp != null &&
                    letterboxBoundsTmp != taskBoundsAbs
            // Letterbox bounds are null when the activity is not letterboxed.
            val letterboxBoundsAbs = if (isLetterboxed) letterboxBoundsTmp else null

            val taskBounds =
                Rect(taskBoundsAbs).apply { offset(-taskBoundsAbs.left, -taskBoundsAbs.top) }
            val letterboxBounds =
                letterboxBoundsAbs?.let { absBounds ->
                    Rect(absBounds).apply { offset(-taskBoundsAbs.left, -taskBoundsAbs.top) }
                }

            var activityLeash: SurfaceControl? = null
            var activityToken: IBinder? = null
            if (Flags.appCompatRefactoringUseActivityLeashForLetterboxing()) {
                activityLeash = change.leash
                activityToken = change.container?.asBinder()
            }

            return LetterboxLifecycleEvent(
                type = change.asLetterboxLifecycleEventType(),
                taskId = taskId,
                displayId = change.endDisplayId,
                taskBounds = taskBounds,
                letterboxBounds = letterboxBounds,
                taskLeash = taskItem.containerLeash,
                containerToken = taskItem.containerToken,
                activityToken = activityToken,
                activityOffset = Point(change.endRelOffset),
                activityLeash = activityLeash,
                isTranslucent = change.isTranslucent(),
                supportsInput = letterboxDependenciesHelper.shouldSupportInputSurface(change),
                mainWindowHasRoundedCorners = change.mainWindowHasRoundedCorners(),
            )
        }
        ProtoLog.w(WM_SHELL_APP_COMPAT, "Task not found for taskId: %d", taskId)
        return null
    }
}
