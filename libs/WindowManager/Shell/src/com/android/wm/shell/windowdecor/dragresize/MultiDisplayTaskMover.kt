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

package com.android.wm.shell.windowdecor.dragresize

import android.graphics.Rect
import android.hardware.display.DisplayTopology
import android.os.Handler
import android.view.Choreographer
import android.window.WindowContainerTransaction
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.jank.Cuj
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.MultiDisplayDragMoveBoundsCalculator
import com.android.wm.shell.common.MultiDisplayDragMoveIndicatorController
import com.android.wm.shell.desktopmode.calculateInitialBounds
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION
import com.android.wm.shell.shared.annotations.ShellMainThread
import java.util.concurrent.TimeUnit

/**
 * Implementation of [TaskMover] for handling task drag-move operations, with support for
 * multi-display scenarios.
 */
class MultiDisplayTaskMover(
    private val displayController: DisplayController,
    private val indicatorController: MultiDisplayDragMoveIndicatorController,
    private val interactionJankMonitor: InteractionJankMonitor,
    @ShellMainThread private val mainHandler: Handler,
) : TaskMover, DisplayController.OnDisplaysChangedListener {
    private val displayIds = mutableSetOf<Int>()

    init {
        displayController.addDisplayWindowListener(this)
    }

    override fun onTopologyChanged(topology: DisplayTopology?) {
        displayIds.clear()
        topology ?: return
        displayIds.addAll(topology.allNodesIdMap().keys)
        ProtoLog.d(WM_SHELL_WINDOW_DECORATION, "onTopologyChanged: displayIds=%s", displayIds)
    }

    override fun onMoveUpdate(
        session: DragSession,
        displayId: Int,
        x: Float,
        y: Float,
    ): WindowContainerTransaction? {
        if (!session.hasFirstMoveEventConsumed) {
            interactionJankMonitor.begin(
                createLongTimeoutJankConfigBuilder(session, Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
            )
            interactionJankMonitor.begin(
                createLongTimeoutJankConfigBuilder(
                    session,
                    Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW,
                )
            )
        }
        // A transition is in progress to restore the window to its pre-snapped or pre-maximized
        // bounds. Defer the move until the transition is complete to avoid visual glitches.
        if (session.pendingBoundsRestoreTransition != null) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "(taskId=%d) onMoveUpdate: deferring move due to ongoing bounds restore transition",
                session.windowDecoration.taskInfo.taskId,
            )

            return null
        }

        // The window is currently snapped or maximized. On the first drag-move event,
        // calculate and apply its pre-snapped or pre-maximized bounds to initiate the restoration.
        if (session.shouldRestoreBoundsOnMove) {
            session.shouldRestoreBoundsOnMove = false

            // Fetch cached bounds, or calculate standard initial bounds as a fallback
            val prevBounds =
                session.desktopRepository?.getBoundsBeforeSnapOrMaximize(
                    session.windowDecoration.taskInfo.taskId
                )
                    ?: displayController
                        .getDisplayLayout(session.windowDecoration.taskInfo.displayId)
                        ?.let { dl ->
                            calculateInitialBounds(dl, session.windowDecoration.taskInfo)
                        }

            val wct =
                prevBounds?.run {
                    val currentBounds =
                        session.windowDecoration.taskInfo.configuration.windowConfiguration.bounds
                    val restoredBounds = calculateOnMoveRestoredBounds(this, currentBounds, x)
                    ProtoLog.d(
                        WM_SHELL_WINDOW_DECORATION,
                        "(taskId=%d) onMoveUpdate: restoredBounds=%s",
                        session.windowDecoration.taskInfo.taskId,
                        restoredBounds,
                    )
                    session.taskBoundsAtDragStart.set(restoredBounds)

                    WindowContainerTransaction()
                        .setBounds(
                            session.windowDecoration.taskInfo.token,
                            session.taskBoundsAtDragStart,
                        )
                }

            session.repositionTaskBounds.set(session.taskBoundsAtDragStart)
            return wct
        }

        val startDisplayLayout =
            displayController.getDisplayLayout(session.windowDecoration.taskInfo.displayId)
        val currentDisplayLayout = displayController.getDisplayLayout(displayId)

        if (startDisplayLayout == null || currentDisplayLayout == null) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "(taskId=%d) onMoveUpdate: falling back to single-display move " +
                    "(startLayout=%s, currentLayout=%s)",
                session.windowDecoration.taskInfo.taskId,
                startDisplayLayout,
                currentDisplayLayout,
            )
            // Fall back to single-display drag behavior if any display layout is unavailable.
            DragPositioningCallbackUtility.setPositionOnDrag(
                session.windowDecoration,
                session.repositionTaskBounds,
                session.taskBoundsAtDragStart,
                session.repositionStartPoint,
                session.transaction,
                x,
                y,
            )
        } else {
            val boundsDp =
                MultiDisplayDragMoveBoundsCalculator.calculateGlobalDpBoundsForDrag(
                    startDisplayLayout,
                    session.repositionStartPoint,
                    session.taskBoundsAtDragStart,
                    currentDisplayLayout,
                    x,
                    y,
                )
            session.repositionTaskBounds.set(
                MultiDisplayDragMoveBoundsCalculator.convertGlobalDpToLocalPxForRect(
                    boundsDp,
                    // repositionTaskBounds must match the display ID in TaskInfo. During the drag,
                    // this is still the start display.
                    startDisplayLayout,
                )
            )

            indicatorController.onDragMove(
                boundsDp,
                displayId,
                session.windowDecoration.taskInfo.displayId,
                session.windowDecoration.taskSurface,
                session.windowDecoration.taskInfo,
                displayIds,
                session.transaction,
            )
            // Move the original task surface off-screen to hide it. A mirrored surface is
            // used for the drag indicator on all displays, including the start display.
            // This is necessary for independent opacity control, as a mirror's alpha is
            // capped by its source.
            if (!session.hasMovedTaskSurfaceOffScreen) {
                session.hasMovedTaskSurfaceOffScreen = true
                session.transaction.setPosition(
                    session.windowDecoration.taskSurface,
                    startDisplayLayout.width().toFloat(),
                    startDisplayLayout.height().toFloat(),
                )
            }
        }
        session.transaction.setFrameTimeline(Choreographer.getInstance().vsyncId)
        return null
    }

    override fun onMoveEnd(session: DragSession, displayId: Int, x: Float, y: Float) {
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "(taskId=%d) onMoveEnd: displayId=%d, x=%f, y=%f",
            session.windowDecoration.taskInfo.taskId,
            displayId,
            x,
            y,
        )
        if (session.startDisplayId != displayId) {
            interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW)
            interactionJankMonitor.cancel(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
        } else {
            interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
            interactionJankMonitor.cancel(Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW)
        }
        val startDisplayLayout =
            displayController.getDisplayLayout(session.windowDecoration.taskInfo.displayId)
        val currentDisplayLayout = displayController.getDisplayLayout(displayId)

        if (
            session.windowDecoration.taskInfo.displayId == displayId ||
                startDisplayLayout == null ||
                currentDisplayLayout == null
        ) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "(taskId=%d) onMoveEnd: falling back to single-display move " +
                    "(sameDisplay=%b, startLayout=%s, currentLayout=%s)",
                session.windowDecoration.taskInfo.taskId,
                session.windowDecoration.taskInfo.displayId == displayId,
                startDisplayLayout,
                currentDisplayLayout,
            )
            // Fall back to single-display drag behavior if:
            // 1. The drag destination display is the same as the start display. This prevents
            // unnecessary animations caused by minor width/height changes due to DPI scaling.
            // 2. Either the starting or current display layout is unavailable.
            DragPositioningCallbackUtility.updateTaskBounds(
                session.repositionTaskBounds,
                session.taskBoundsAtDragStart,
                session.repositionStartPoint,
                x,
                y,
            )
        } else {
            val boundsDp =
                MultiDisplayDragMoveBoundsCalculator.calculateGlobalDpBoundsForDrag(
                    startDisplayLayout,
                    session.repositionStartPoint,
                    session.taskBoundsAtDragStart,
                    currentDisplayLayout,
                    x,
                    y,
                )
            session.repositionTaskBounds.set(
                MultiDisplayDragMoveBoundsCalculator.convertGlobalDpToLocalPxForRect(
                    boundsDp,
                    // The drag is complete. We are about to update the TaskInfo display ID to the
                    // new display, so we use currentDisplayLayout here.
                    currentDisplayLayout,
                )
            )
        }
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "(taskId=%d) onMoveEnd: bounds=%s",
            session.windowDecoration.taskInfo.taskId,
            session.repositionTaskBounds,
        )
    }

    override fun onMoveCancelled(session: DragSession) {
        val t = session.transaction
        if (session.hasMovedTaskSurfaceOffScreen) {
            t.setPosition(
                session.windowDecoration.taskSurface,
                session.taskBoundsAtDragStart.left.toFloat(),
                session.taskBoundsAtDragStart.top.toFloat(),
            )
            session.hasMovedTaskSurfaceOffScreen = false
        }
        indicatorController.onDragEnd(session.windowDecoration.taskInfo.taskId, t)
        t.apply()
    }

    @VisibleForTesting
    fun calculateOnMoveRestoredBounds(
        prevBounds: Rect,
        currentBounds: Rect,
        dragStartX: Float,
    ): Rect {
        val prevWidth = prevBounds.width()
        val prevHeight = prevBounds.height()

        val touchPointHorizontalRatio = (dragStartX - currentBounds.left) / currentBounds.width()
        val positionOffset = (prevWidth * touchPointHorizontalRatio).toInt()

        val newLeft = dragStartX - positionOffset
        return Rect(
            newLeft.toInt(),
            currentBounds.top,
            (newLeft + prevWidth).toInt(),
            currentBounds.top + prevHeight,
        )
    }

    private fun createLongTimeoutJankConfigBuilder(
        session: DragSession,
        @Cuj.CujType cujType: Int,
    ) =
        InteractionJankMonitor.Configuration.Builder.withSurface(
                cujType,
                session.windowDecoration.decorWindowContext,
                session.windowDecoration.taskSurface,
                mainHandler,
            )
            .setTimeout(LONG_CUJ_TIMEOUT_MS)

    companion object {
        private const val TAG = "MultiDisplayTaskMover"

        // Timeout used for drag CUJs, this is longer than the default timeout to avoid
        // timing out in the middle of a drag action.
        private val LONG_CUJ_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(/* duration= */ 10L)
    }
}
