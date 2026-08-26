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

package com.android.wm.shell.compatui.letterbox.roundedcorners

import android.graphics.Point
import android.graphics.Rect
import android.view.SurfaceControl
import android.window.WindowContainerToken
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.compatui.letterbox.LetterboxController
import com.android.wm.shell.compatui.letterbox.LetterboxKey
import com.android.wm.shell.compatui.letterbox.LetterboxUtils.Maps.runOnItem
import com.android.wm.shell.compatui.letterbox.offsetToActivityCoordinates
import com.android.wm.shell.compatui.letterbox.state.LetterboxTaskInfoRepository
import com.android.wm.shell.compatui.letterbox.toMapKey
import com.android.wm.shell.dagger.WMSingleton
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_APP_COMPAT
import com.android.wm.shell.shared.annotations.ShellMainThread
import javax.inject.Inject

/** [LetterboxController] implementation to handle rounded corners for Letterbox in Shell. */
@WMSingleton
class RoundedCornersLetterboxController
@Inject
constructor(
    @ShellMainThread private val animExecutor: ShellExecutor,
    private val roundedCornersSurfaceBuilder: RoundedCornersSurfaceBuilder,
    private val taskRepository: LetterboxTaskInfoRepository,
) : LetterboxController {

    companion object {
        @JvmStatic private val TAG = "RoundedCornersLetterboxController"
    }

    // Key is taskId (Int) when appCompatRefactoringUseActivityLeashForLetterboxing is disabled,
    // and LetterboxKey when enabled.
    // TODO(b/443245627): Change the key of roundedCornersMap to LetterboxKey when cleaning up the
    //  flag.
    private val roundedCornersMap = mutableMapOf<Any, RoundedCornersSurface>()

    override fun createLetterboxSurface(
        key: LetterboxKey,
        transaction: SurfaceControl.Transaction,
        parentLeash: SurfaceControl,
        token: WindowContainerToken?,
        taskLeash: SurfaceControl,
    ) {
        roundedCornersMap.runOnItem(
            key.toMapKey(),
            onMissed = { k, m ->
                taskRepository.find(key.taskId)?.let { item ->
                    m[k] = roundedCornersSurfaceBuilder.create(item.configuration, parentLeash)
                }
            },
        )
    }

    override fun destroyLetterboxSurface(
        key: LetterboxKey,
        transaction: SurfaceControl.Transaction,
    ) {
        // When a Task vanishes or is destroyed the destroy request arrives with
        // activityToken = null. In this case, clean up all letterbox surfaces associated with the
        // taskId.
        if (
            Flags.appCompatRefactoringUseActivityLeashForLetterboxing() && key.activityToken == null
        ) {
            val toRemove =
                roundedCornersMap.filterKeys { k -> (k as? LetterboxKey)?.taskId == key.taskId }
            toRemove.forEach { (k, item) ->
                item.release()
                roundedCornersMap.remove(k)
            }
            return
        }
        val mapKey = key.toMapKey()
        roundedCornersMap.runOnItem(mapKey, onFound = { item -> item.release() })
        roundedCornersMap.remove(mapKey)
    }

    override fun updateLetterboxSurfaceVisibility(
        key: LetterboxKey,
        transaction: SurfaceControl.Transaction,
        visible: Boolean,
    ) {
        roundedCornersMap.runOnItem(
            key.toMapKey(),
            onFound = { item ->
                item.setCornersVisibility(
                    animExecutor,
                    visible,
                    immediate = !Flags.appCompatRefactoringRoundedCornersAnimation(),
                )
            },
        )
    }

    override fun updateLetterboxSurfaceBounds(
        key: LetterboxKey,
        transaction: SurfaceControl.Transaction,
        taskBounds: Rect,
        activityBounds: Rect,
        activityOffset: Point,
    ) {
        roundedCornersMap.runOnItem(
            key.toMapKey(),
            onFound = { item ->
                val offsetBounds = activityBounds.offsetToActivityCoordinates(activityOffset)
                item.updateSurfaceBounds(offsetBounds)
            },
        )
    }

    override fun dump() {
        ProtoLog.v(WM_SHELL_APP_COMPAT, "%s", roundedCornersMap)
    }
}
