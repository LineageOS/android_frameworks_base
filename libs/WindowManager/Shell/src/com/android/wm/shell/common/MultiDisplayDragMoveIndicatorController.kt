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
package com.android.wm.shell.common

import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.view.SurfaceControl
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.desktopmode.ShellDesktopState
import com.android.wm.shell.desktopmode.multidesks.DesksController
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import dagger.Lazy
import java.util.Optional

/**
 * Controller to manage the indicators that show users the current position of the dragged window on
 * the new display when performing drag move across displays.
 */
class MultiDisplayDragMoveIndicatorController(
    private val displayController: DisplayController,
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    private val indicatorSurfaceFactory: MultiDisplayDragMoveIndicatorSurface.Factory,
    private val shellDesktopState: ShellDesktopState,
    private val desksController: DesksController,
    private val pinnedLayerController: Lazy<Optional<PinnedLayerController>>,
) {
    private val dragIndicators =
        mutableMapOf<Int, MutableMap<Int, MultiDisplayDragMoveIndicatorSurface>>()

    /**
     * Map of taskId to a set of deskIds that were forced to be shown for the drag indicators of
     * that task.
     */
    private val taskToShownDesksMap = mutableMapOf<Int, MutableSet<Int>>()

    /**
     * Updates the position and visibility of drag move indicators for a single task.
     *
     * @param boundsDp the current bounds of the dragged task
     * @param currentDisplayId the ID of the display the drag is currently at
     * @param startDisplayId the ID of the display the drag started at
     * @param taskLeash the surface representing the task being dragged
     * @param taskInfo the task being dragged
     * @param displayIds contains the IDs of the displays to show drag move indicators on
     * @param transaction is used to apply updates to indicator surfaces
     */
    fun onDragMove(
        boundsDp: RectF,
        currentDisplayId: Int,
        startDisplayId: Int,
        taskLeash: SurfaceControl,
        taskInfo: RunningTaskInfo,
        displayIds: Set<Int>,
        transaction: SurfaceControl.Transaction,
    ) {
        val startDisplayDpi =
            displayController.getDisplayLayout(startDisplayId)?.densityDpi() ?: return
        for (displayId in displayIds) {
            val allowDropToDisplay =
                shellDesktopState.isEligibleWindowDropTarget(displayId, taskInfo.taskId)
            if (!allowDropToDisplay) {
                // No need to render indicators on displays that do not support desktop mode.
                continue
            }
            val displayLayout = displayController.getDisplayLayout(displayId) ?: continue
            val displayContext = displayController.getDisplayContext(displayId) ?: continue
            val visibility =
                if (RectF.intersects(RectF(boundsDp), displayLayout.globalBoundsDp())) {
                    if (displayId == currentDisplayId) {
                        MultiDisplayDragMoveIndicatorSurface.Visibility.VISIBLE
                    } else {
                        MultiDisplayDragMoveIndicatorSurface.Visibility.TRANSLUCENT
                    }
                } else {
                    MultiDisplayDragMoveIndicatorSurface.Visibility.INVISIBLE
                }

            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "%s: (taskId=%d) onDragMove processing currentDisplayId=%d displayId=%d " +
                    "visibility=%s boundsDp=%s",
                TAG,
                taskInfo.taskId,
                currentDisplayId,
                displayId,
                visibility,
                boundsDp,
            )

            if (
                dragIndicators[taskInfo.taskId]?.containsKey(displayId) != true &&
                    visibility == MultiDisplayDragMoveIndicatorSurface.Visibility.INVISIBLE
            ) {
                // Skip this display if:
                // - It doesn't have an existing indicator that needs to be updated, AND
                // - The latest dragged window bounds don't intersect with this display.
                continue
            }

            val boundsPx =
                MultiDisplayDragMoveBoundsCalculator.convertGlobalDpToLocalPxForRect(
                    boundsDp,
                    displayLayout,
                )

            // Get or create the inner map for the current task.
            val dragIndicatorsForTask = dragIndicators.getOrPut(taskInfo.taskId) { mutableMapOf() }
            dragIndicatorsForTask[displayId]?.also { existingIndicator ->
                existingIndicator.relayout(boundsPx, transaction, visibility)
            }
                ?: run {
                    dragIndicatorsForTask[displayId] =
                        createAndShowIndicator(
                            taskInfo,
                            displayId,
                            displayContext,
                            taskLeash,
                            boundsPx,
                            visibility,
                            displayLayout.densityDpi().toFloat() / startDisplayDpi.toFloat(),
                            transaction,
                        )
                }
        }
    }

    private fun createAndShowIndicator(
        taskInfo: RunningTaskInfo,
        displayId: Int,
        displayContext: Context,
        taskLeash: SurfaceControl,
        boundsPx: Rect,
        visibility: MultiDisplayDragMoveIndicatorSurface.Visibility,
        scale: Float,
        transaction: SurfaceControl.Transaction,
    ): MultiDisplayDragMoveIndicatorSurface {
        val newIndicator = indicatorSurfaceFactory.create(displayContext, taskLeash)
        val isPinned =
            pinnedLayerController.get().map { it.isPinned(taskInfo.taskId) }.orElse(false)

        if (
            Flags.enableAttachDragIndicatorToDesk() &&
                // Make sure task in active desk so that we won't create indicators for tasks that
                // are not belonging to desks, e.g. PiP tasks.
                desksController.isTaskInActiveDesk(
                    taskInfo.taskId,
                    taskInfo.displayId,
                    taskInfo.userId,
                )
        ) {
            val activeDeskId = desksController.getActiveDeskId(displayId, taskInfo.userId)
            val deskId =
                activeDeskId ?: desksController.getDefaultDeskId(displayId, taskInfo.userId)

            if (deskId != null) {
                // Always call showDesk to ensure that the desk surface is physically visible even
                // if it's already logically active. This covers cases where the physical surface
                // might have been hidden by a transition but remains logically active in the
                // repository.
                desksController.showDesk(deskId, transaction)

                if (activeDeskId == null) {
                    // If the desk wasn't the active one, we force-show it as a parent for the
                    // indicator and track it so it can be hidden again when the gesture ends.
                    taskToShownDesksMap.getOrPut(taskInfo.taskId) { mutableSetOf() }.add(deskId)
                }
            } else {
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "%s: (taskId=%d) No desk found to show on display %d",
                    TAG,
                    taskInfo.taskId,
                    displayId,
                )
            }

            newIndicator.show(
                transaction,
                taskInfo,
                rootTaskDisplayAreaOrganizer,
                displayId,
                boundsPx,
                visibility,
                scale,
                desksController,
                deskId,
                isPinned,
            )
        } else {
            if (Flags.enableAttachDragIndicatorToDesk()) {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "%s: (taskId=%d) Task is not in active desk",
                    TAG,
                    taskInfo.taskId,
                )
            }
            newIndicator.show(
                transaction,
                taskInfo,
                rootTaskDisplayAreaOrganizer,
                displayId,
                boundsPx,
                visibility,
                scale,
                isPinned = isPinned,
            )
        }
        return newIndicator
    }

    /**
     * Called when the drag ends. Disposes of the drag move indicator surfaces associated with the
     * given [taskId] and applies the surface changes with the provided [transaction].
     */
    fun onDragEnd(taskId: Int, transaction: SurfaceControl.Transaction) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "%s: (taskId=%d) onDragEnd", TAG, taskId)
        dragIndicators
            .remove(taskId)
            ?.values
            ?.takeIf { it.isNotEmpty() }
            ?.let { indicators ->
                indicators.forEach { indicator -> indicator.dispose(transaction) }
            }

        if (Flags.enableAttachDragIndicatorToDesk()) {
            taskToShownDesksMap.remove(taskId)?.forEach { deskId ->
                if (taskToShownDesksMap.values.none { it.contains(deskId) }) {
                    desksController.hideDesk(deskId, transaction)
                }
            }
        }
    }

    /** Disposes all of the indicator surfaces with the [transaction]. */
    fun disposeAllIndicators(transaction: SurfaceControl.Transaction) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "%s: disposeAllIndicators", TAG)
        dragIndicators.values.forEach { innerIndicatorMap ->
            innerIndicatorMap.values.forEach { indicator -> indicator.dispose(transaction) }
        }
        dragIndicators.clear()

        if (Flags.enableAttachDragIndicatorToDesk()) {
            taskToShownDesksMap.values.forEach { deskIds ->
                deskIds.forEach { deskId -> desksController.hideDesk(deskId, transaction) }
            }
            taskToShownDesksMap.clear()
        }
    }

    companion object {
        private const val TAG = "MultiDisplayDragMoveIndicatorController"
    }
}
