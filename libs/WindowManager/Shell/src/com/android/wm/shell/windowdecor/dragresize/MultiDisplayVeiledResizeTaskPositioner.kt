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

import android.graphics.PointF
import android.graphics.Rect
import android.hardware.display.DisplayTopology
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.jank.Cuj
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.MultiDisplayDragMoveBoundsCalculator
import com.android.wm.shell.common.MultiDisplayDragMoveIndicatorController
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.InputMethod
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.ResizeTrigger
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.getInputMethodType
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.calculateInitialBounds
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.isTaskMaximized
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION_NOISY
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.WindowDecorationWrapper
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_BOTTOM
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_LEFT
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_RIGHT
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_TOP
import java.util.concurrent.TimeUnit

/**
 * A task positioner that also takes into account resizing a
 * [com.android.wm.shell.windowdecor.ResizeVeil] and dragging move across multiple displays.
 * - If the drag is resizing the task, we resize the veil instead.
 * - If the drag is repositioning, we consider multi-display topology if needed, and update in the
 *   typical manner.
 */
class MultiDisplayVeiledResizeTaskPositioner(
    private val taskOrganizer: ShellTaskOrganizer,
    private val windowDecoration: WindowDecorationWrapper,
    private val displayController: DisplayController,
    private val transactionSupplier: () -> SurfaceControl.Transaction,
    private val transitions: Transitions,
    private val interactionJankMonitor: InteractionJankMonitor,
    @ShellMainThread private val handler: Handler,
    private val multiDisplayDragMoveIndicatorController: MultiDisplayDragMoveIndicatorController,
    private val desktopState: DesktopState,
    private val desktopTasksController: DesktopTasksController,
    private val desktopUserRepositories: DesktopUserRepositories,
) :
    TaskPositioner,
    Transitions.TransitionHandler,
    Transitions.TransitionObserver,
    DisplayController.OnDisplaysChangedListener {

    private val dragEventListeners =
        mutableListOf<DragPositioningCallbackUtility.DragEventListener>()
    private val stableBounds = Rect()
    private val taskBoundsAtDragStart = Rect()
    private val repositionStartPoint = PointF()
    private val changeBoundsResult = DragPositioningCallbackUtility.ChangeBoundsResult()
    private val onDragPositioningResult = DragPositioningCallback.OnDragPositioningResult()
    private val isResizing: Boolean
        get() =
            (ctrlType and DragPositioningCallback.CTRL_TYPE_TOP) != 0 ||
                (ctrlType and DragPositioningCallback.CTRL_TYPE_BOTTOM) != 0 ||
                (ctrlType and DragPositioningCallback.CTRL_TYPE_LEFT) != 0 ||
                (ctrlType and DragPositioningCallback.CTRL_TYPE_RIGHT) != 0

    @DragPositioningCallback.CtrlType private var ctrlType = 0
    private var isResizingOrAnimatingResize = false
    @Surface.Rotation private var rotation = 0
    private var startDisplayId = 0
    private var hasMoved = false
    private val displayIds = mutableSetOf<Int>()
    private var hasMovedTaskSurfaceOffScreen = false
    private var resizeTrigger = ResizeTrigger.UNKNOWN_RESIZE_TRIGGER
    private var inputMethod = InputMethod.UNKNOWN_INPUT_METHOD
    private var shouldRestoreBoundsOnMove: Boolean = false
    private var pendingResizeTransition: IBinder? = null
    private lateinit var desktopRepository: DesktopRepository

    constructor(
        taskOrganizer: ShellTaskOrganizer,
        windowDecoration: WindowDecorationWrapper,
        displayController: DisplayController,
        transitions: Transitions,
        interactionJankMonitor: InteractionJankMonitor,
        @ShellMainThread handler: Handler,
        multiDisplayDragMoveIndicatorController: MultiDisplayDragMoveIndicatorController,
        desktopState: DesktopState,
        desktopTasksController: DesktopTasksController,
        desktopUserRepositories: DesktopUserRepositories,
    ) : this(
        taskOrganizer,
        windowDecoration,
        displayController,
        { SurfaceControl.Transaction() },
        transitions,
        interactionJankMonitor,
        handler,
        multiDisplayDragMoveIndicatorController,
        desktopState,
        desktopTasksController,
        desktopUserRepositories,
    )

    init {
        displayController.addDisplayWindowListener(this)
    }

    override fun onDragPositioningStart(
        ctrlType: Int,
        displayId: Int,
        x: Float,
        y: Float,
        inputMethodType: Int,
    ): Rect {
        this.ctrlType = ctrlType
        startDisplayId = displayId
        hasMovedTaskSurfaceOffScreen = false
        taskBoundsAtDragStart.set(
            windowDecoration.taskInfo.configuration.windowConfiguration.bounds
        )
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "(taskId=%d) onDragPositioningStart: taskId=%d, ctrlType=%d, displayId=%d, " +
                "x=%f, y=%f, taskBounds=%s",
            windowDecoration.taskInfo.taskId,
            windowDecoration.taskInfo.taskId,
            ctrlType,
            displayId,
            x,
            y,
            taskBoundsAtDragStart,
        )

        desktopRepository = desktopUserRepositories.getProfile(windowDecoration.taskInfo.userId)
        val displayLayout = displayController.getDisplayLayout(windowDecoration.taskInfo.displayId)
        val isMaximized =
            displayLayout?.let { layout -> isTaskMaximized(windowDecoration.taskInfo, layout) }
                ?: false

        shouldRestoreBoundsOnMove =
            desktopRepository.hasBoundsBeforeSnapOrMaximize(windowDecoration.taskInfo) ||
                isMaximized
        if (shouldRestoreBoundsOnMove) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "(taskId=%d) onDragPositioningStart: shouldRestoreBoundsOnMove",
                windowDecoration.taskInfo.taskId,
            )
        }

        repositionStartPoint[x] = y
        hasMoved = false
        inputMethod = getInputMethodType(inputMethodType)
        if (isResizing) {
            resizeTrigger =
                if (
                    ctrlType == CTRL_TYPE_BOTTOM ||
                        ctrlType == CTRL_TYPE_TOP ||
                        ctrlType == CTRL_TYPE_RIGHT ||
                        ctrlType == CTRL_TYPE_LEFT
                ) {
                    ResizeTrigger.EDGE
                } else {
                    ResizeTrigger.CORNER
                }
            for (dragEventListener in dragEventListeners) {
                dragEventListener.onDragResizeStarted(
                    windowDecoration.taskInfo.taskId,
                    resizeTrigger,
                    inputMethod,
                    taskBoundsAtDragStart,
                )
            }
            if (!windowDecoration.hasGlobalFocus) {
                desktopTasksController.moveTaskToFront(windowDecoration.taskInfo)
            }
            // Capture CUJ for re-sizing window in DW mode.
            interactionJankMonitor.begin(
                createLongTimeoutJankConfigBuilder(Cuj.CUJ_DESKTOP_MODE_RESIZE_WINDOW)
            )
        }
        val repositionTaskBounds = onDragPositioningResult.repositionTaskBounds
        repositionTaskBounds.set(taskBoundsAtDragStart)
        this.rotation = windowDecoration.taskInfo.configuration.windowConfiguration.displayRotation
        displayController
            .getDisplayLayout(windowDecoration.taskInfo.displayId)
            ?.getStableBounds(stableBounds)
        return Rect(repositionTaskBounds)
    }

    override fun onDragPositioningMove(
        displayId: Int,
        x: Float,
        y: Float,
    ): DragPositioningCallback.OnDragPositioningResult {
        check(Looper.myLooper() == handler.looper) {
            "This method must run on the shell main thread."
        }
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION_NOISY,
            "(taskId=%d) onDragPositioningMove: displayId=%d, x=%f, y=%f",
            windowDecoration.taskInfo.taskId,
            displayId,
            x,
            y,
        )
        // If the window needs to be resized to its bounds before snap or maximize, then wait until
        // resizing is complete before moving it.
        if (pendingResizeTransition != null) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "(taskId=%d) onDragPositioningMove: " +
                    "deferring move due to ongoing bounds restore transition",
                windowDecoration.taskInfo.taskId,
            )
            return DragPositioningCallback.OnDragPositioningResult(
                taskBoundsAtDragStart,
                /* violatingSizeConstraints= */ false,
            )
        }
        val repositionTaskBounds = onDragPositioningResult.repositionTaskBounds
        val delta = DragPositioningCallbackUtility.calculateDelta(x, y, repositionStartPoint)
        DragPositioningCallbackUtility.changeBounds(
            ctrlType,
            repositionTaskBounds,
            taskBoundsAtDragStart,
            stableBounds,
            delta,
            displayController,
            windowDecoration,
            desktopState.canEnterDesktopMode,
            changeBoundsResult,
        )
        val t = transactionSupplier()
        if (isResizing && changeBoundsResult.boundsChanged) {
            if (!isResizingOrAnimatingResize) {
                for (dragEventListener in dragEventListeners) {
                    dragEventListener.onDragMove(windowDecoration.taskInfo.taskId)
                }
                windowDecoration.showResizeVeil(repositionTaskBounds)
                isResizingOrAnimatingResize = true
            } else {
                windowDecoration.updateResizeVeil(repositionTaskBounds)
                // Remove the stored previous bounds if user manually resizes the window.
                desktopRepository.removeBoundsBeforeSnapOrMaximize(windowDecoration.taskInfo.taskId)
            }
        } else if (ctrlType == DragPositioningCallback.CTRL_TYPE_UNDEFINED) {
            // Begin window drag CUJ instrumentation only when drag position moves.
            if (!hasMoved) {
                interactionJankMonitor.begin(
                    createLongTimeoutJankConfigBuilder(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
                )
                interactionJankMonitor.begin(
                    createLongTimeoutJankConfigBuilder(
                        Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW
                    )
                )
            }

            val startDisplayLayout = displayController.getDisplayLayout(startDisplayId)
            val currentDisplayLayout = displayController.getDisplayLayout(displayId)

            if (startDisplayLayout == null || currentDisplayLayout == null) {
                ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "(taskId=%d) onDragPositioningMove: falling back to single-display " +
                        "move (startLayout=%s, currentLayout=%s)",
                    windowDecoration.taskInfo.taskId,
                    startDisplayLayout,
                    currentDisplayLayout,
                )
                // Fall back to single-display drag behavior if any display layout is unavailable.
                DragPositioningCallbackUtility.setPositionOnDrag(
                    windowDecoration,
                    repositionTaskBounds,
                    taskBoundsAtDragStart,
                    repositionStartPoint,
                    t,
                    x,
                    y,
                )
            } else {
                val boundsDp =
                    MultiDisplayDragMoveBoundsCalculator.calculateGlobalDpBoundsForDrag(
                        startDisplayLayout,
                        repositionStartPoint,
                        taskBoundsAtDragStart,
                        currentDisplayLayout,
                        x,
                        y,
                    )
                repositionTaskBounds.set(
                    MultiDisplayDragMoveBoundsCalculator.convertGlobalDpToLocalPxForRect(
                        boundsDp,
                        startDisplayLayout,
                    )
                )

                // If window needs to be resized to its bounds before snap or maximize,
                // then fetch the previous bounds and calculate the restoredBounds bounds.
                if (shouldRestoreBoundsOnMove) {
                    val prevBounds =
                        desktopRepository.getBoundsBeforeSnapOrMaximize(
                            windowDecoration.taskInfo.taskId
                        )
                            ?: displayController
                                .getDisplayLayout(windowDecoration.taskInfo.displayId)
                                ?.let { dl ->
                                    calculateInitialBounds(dl, windowDecoration.taskInfo)
                                }

                    if (prevBounds != null) {
                        val currentBounds =
                            windowDecoration.taskInfo.configuration.windowConfiguration.bounds
                        val restoredBounds =
                            calculateOnMoveRestoredBounds(prevBounds, currentBounds, x)
                        ProtoLog.d(
                            WM_SHELL_WINDOW_DECORATION,
                            "(taskId=%d) onDragPositioningMove: restoredBounds=%s",
                            windowDecoration.taskInfo.taskId,
                            restoredBounds,
                        )
                        taskBoundsAtDragStart.set(restoredBounds)

                        transitions.registerObserver(this)

                        val wct = WindowContainerTransaction()
                        wct.setBounds(windowDecoration.taskInfo.token, taskBoundsAtDragStart)
                        pendingResizeTransition =
                            transitions.startTransition(WindowManager.TRANSIT_CHANGE, wct, this)
                    }
                    shouldRestoreBoundsOnMove = false
                    return DragPositioningCallback.OnDragPositioningResult(
                        taskBoundsAtDragStart,
                        changeBoundsResult.violatingSizeConstraints,
                    )
                }

                multiDisplayDragMoveIndicatorController.onDragMove(
                    boundsDp,
                    displayId,
                    startDisplayId,
                    windowDecoration.taskSurface,
                    windowDecoration.taskInfo,
                    displayIds,
                    t,
                )
                // Move the original task surface off-screen to hide it. A mirrored surface is
                // used for the drag indicator on all displays, including the start display.
                // This is necessary for independent opacity control, as a mirror's alpha is
                // capped by its source.
                if (!hasMovedTaskSurfaceOffScreen) {
                    hasMovedTaskSurfaceOffScreen = true
                    t.setPosition(
                        windowDecoration.taskSurface,
                        startDisplayLayout.width().toFloat(),
                        startDisplayLayout.height().toFloat(),
                    )
                }
            }
            t.setFrameTimeline(Choreographer.getInstance().vsyncId)
        }
        if (!hasMoved) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "(taskId=%d) onDragPositioningMove: first move event, displayId=%d, " +
                    "repositionTaskBounds=%s",
                windowDecoration.taskInfo.taskId,
                displayId,
                repositionTaskBounds,
            )
            // Update taskbar rounding once the drag/resize has registered a move event - in case
            // the moved task is no longer maximized. Only call this once per resize/drag so we
            // don't call into Launcher with each drag/resize frame to try to update the taskbar.
            desktopTasksController
                .getDesktopScrimController()
                .updateDesktopScrimOnResize(
                    displayId,
                    windowDecoration.taskInfo.taskId,
                    Rect(repositionTaskBounds),
                )
            hasMoved = true
        }

        windowDecoration.commitTaskCornerRadius(
            t,
            onlyCommitWhenChanged = true,
            displayId = displayId,
            taskBounds = repositionTaskBounds,
        )
        t.apply()
        onDragPositioningResult.violatingSizeConstraints =
            changeBoundsResult.violatingSizeConstraints
        return onDragPositioningResult
    }

    override fun onDragPositioningEnd(displayId: Int, x: Float, y: Float): Rect {
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "(taskId=%d) onDragPositioningEnd: taskId=%d, displayId=%d, x=%f, y=%f",
            windowDecoration.taskInfo.taskId,
            windowDecoration.taskInfo.taskId,
            displayId,
            x,
            y,
        )

        // Reset violatingSizeConstraints at the end of the drag
        onDragPositioningResult.violatingSizeConstraints = false

        val repositionTaskBounds = onDragPositioningResult.repositionTaskBounds
        val delta = DragPositioningCallbackUtility.calculateDelta(x, y, repositionStartPoint)
        if (isResizing) {
            val boundsChanged = taskBoundsAtDragStart != repositionTaskBounds
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "(taskId=%d) onDragPositioningEnd: boundsChanged=%b",
                windowDecoration.taskInfo.taskId,
                boundsChanged,
            )
            if (boundsChanged) {
                DragPositioningCallbackUtility.changeBounds(
                    ctrlType,
                    repositionTaskBounds,
                    taskBoundsAtDragStart,
                    stableBounds,
                    delta,
                    displayController,
                    windowDecoration,
                    desktopState.canEnterDesktopMode,
                    changeBoundsResult,
                )
                for (dragEventListener in dragEventListeners) {
                    dragEventListener.onDragResizeEnded(
                        windowDecoration.taskInfo.taskId,
                        resizeTrigger,
                        inputMethod,
                        repositionTaskBounds,
                    )
                }
                windowDecoration.updateResizeVeil(repositionTaskBounds)
                val wct = WindowContainerTransaction()
                wct.setBounds(windowDecoration.taskInfo.token, repositionTaskBounds)

                val t = transitions.startTransition(WindowManager.TRANSIT_CHANGE, wct, this)
                desktopTasksController.onDragResizeTransitionStarted(
                    t,
                    windowDecoration.taskInfo.taskId,
                )
            } else {
                // If bounds haven't changed, perform necessary veil reset here as startAnimation
                // won't be called.
                resetVeilIfVisible()
            }
            if (Flags.updateDesktopScrimOnDragResizeEnd()) {
                // Update desktop scrim for b/484100709. This covers drag-resize cases like
                // (maximized ->) unmaximized -> maximized.
                desktopTasksController
                    .getDesktopScrimController()
                    .updateDesktopScrimOnResize(
                        displayId,
                        windowDecoration.taskInfo.taskId,
                        repositionTaskBounds,
                    )
            }
        } else {
            val startDisplayLayout = displayController.getDisplayLayout(startDisplayId)
            val currentDisplayLayout = displayController.getDisplayLayout(displayId)

            if (
                startDisplayId == displayId ||
                    startDisplayLayout == null ||
                    currentDisplayLayout == null
            ) {
                ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "(taskId=%d) onDragPositioningEnd: falling back to single-display " +
                        "move (sameDisplay=%b, startLayout=%s, currentLayout=%s)",
                    windowDecoration.taskInfo.taskId,
                    startDisplayId == displayId,
                    startDisplayLayout,
                    currentDisplayLayout,
                )
                // Fall back to single-display drag behavior if:
                // 1. The drag destination display is the same as the start display. This prevents
                // unnecessary animations caused by minor width/height changes due to DPI scaling.
                // 2. Either the starting or current display layout is unavailable.
                DragPositioningCallbackUtility.updateTaskBounds(
                    repositionTaskBounds,
                    taskBoundsAtDragStart,
                    repositionStartPoint,
                    x,
                    y,
                )
            } else {
                val boundsDp =
                    MultiDisplayDragMoveBoundsCalculator.calculateGlobalDpBoundsForDrag(
                        startDisplayLayout,
                        repositionStartPoint,
                        taskBoundsAtDragStart,
                        currentDisplayLayout,
                        x,
                        y,
                    )
                repositionTaskBounds.set(
                    MultiDisplayDragMoveBoundsCalculator.convertGlobalDpToLocalPxForRect(
                        boundsDp,
                        currentDisplayLayout,
                    )
                )
            }
            if (startDisplayId != displayId) {
                interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW)
                interactionJankMonitor.cancel(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
            } else {
                interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
                interactionJankMonitor.cancel(Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW)
            }
        }

        ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED
        taskBoundsAtDragStart.setEmpty()
        repositionStartPoint[0f] = 0f
        hasMovedTaskSurfaceOffScreen = false
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "(taskId=%d) onDragPositioningEnd: bounds=%s",
            windowDecoration.taskInfo.taskId,
            repositionTaskBounds,
        )
        return Rect(repositionTaskBounds)
    }

    override fun onDragCancelled() {
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "(taskId=%d) onDragCancelled",
            windowDecoration.taskInfo.taskId,
        )
        if (isResizing) {
            for (dragEventListener in dragEventListeners) {
                dragEventListener.onDragResizeEnded(
                    windowDecoration.taskInfo.taskId,
                    resizeTrigger,
                    inputMethod,
                    taskBoundsAtDragStart,
                )
            }
            resetVeilIfVisible()
            interactionJankMonitor.cancel(Cuj.CUJ_DESKTOP_MODE_RESIZE_WINDOW)
        } else if (hasMovedTaskSurfaceOffScreen) {
            val t = transactionSupplier()
            t.setPosition(
                windowDecoration.taskSurface,
                taskBoundsAtDragStart.left.toFloat(),
                taskBoundsAtDragStart.top.toFloat(),
            )
            multiDisplayDragMoveIndicatorController.onDragEnd(windowDecoration.taskInfo.taskId, t)
            t.apply()
            interactionJankMonitor.cancel(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
            interactionJankMonitor.cancel(Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW)
        }

        ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED
        taskBoundsAtDragStart.setEmpty()
        repositionStartPoint[0f] = 0f
        hasMovedTaskSurfaceOffScreen = false
    }

    override fun close() {
        displayController.removeDisplayWindowListener(this)
    }

    private fun resetVeilIfVisible() {
        if (isResizingOrAnimatingResize) {
            windowDecoration.hideResizeVeil()
            isResizingOrAnimatingResize = false
        }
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

    private fun createLongTimeoutJankConfigBuilder(@Cuj.CujType cujType: Int) =
        InteractionJankMonitor.Configuration.Builder.withSurface(
                cujType,
                windowDecoration.decorWindowContext,
                windowDecoration.taskSurface,
                handler,
            )
            .setTimeout(LONG_CUJ_TIMEOUT_MS)

    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ): Boolean {
        for (change in info.changes) {
            if (change.taskInfo == null) {
                // Ignore non-task (e.g., display, activity) changes.
                continue
            }
            val sc = change.leash
            val endBounds = change.endAbsBounds
            val endPosition = change.endRelOffset
            startTransaction
                .setWindowCrop(sc, endBounds.width(), endBounds.height())
                .setPosition(sc, endPosition.x.toFloat(), endPosition.y.toFloat())
            finishTransaction
                .setWindowCrop(sc, endBounds.width(), endBounds.height())
                .setPosition(sc, endPosition.x.toFloat(), endPosition.y.toFloat())
        }

        startTransaction.apply()
        resetVeilIfVisible()
        ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED
        finishCallback.onTransitionFinished(null /* wct */)
        isResizingOrAnimatingResize = false
        // This is only called when drag resize ends as the class is working as the transition
        // handler of the drag resize end event only.
        interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_RESIZE_WINDOW)
        return true
    }

    override fun onTransitionReady(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
    ) {
        if (transition == pendingResizeTransition) {
            pendingResizeTransition = null
            transitions.unregisterObserver(this)
        }
    }

    override fun onTransitionConsumed(
        transition: IBinder,
        aborted: Boolean,
        finishTransaction: SurfaceControl.Transaction?,
    ) {
        if (transition == pendingResizeTransition) {
            pendingResizeTransition = null
            transitions.unregisterObserver(this)
        }
    }

    /**
     * We should never reach this as this handler's transitions are only started from shell
     * explicitly.
     */
    override fun handleRequest(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): WindowContainerTransaction? {
        return null
    }

    override fun isResizingOrAnimating() = isResizingOrAnimatingResize

    override fun addDragEventListener(
        dragEventListener: DragPositioningCallbackUtility.DragEventListener
    ) {
        dragEventListeners.add(dragEventListener)
    }

    override fun removeDragEventListener(
        dragEventListener: DragPositioningCallbackUtility.DragEventListener
    ) {
        dragEventListeners.remove(dragEventListener)
    }

    override fun onTopologyChanged(topology: DisplayTopology?) {
        // TODO: b/383069173 - Cancel window drag when topology changes happen during drag.

        displayIds.clear()
        if (topology == null) return
        displayIds.addAll(topology.allNodesIdMap().keys)
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "(taskId=%d) onTopologyChanged: displayIds=%s",
            windowDecoration.taskInfo.taskId,
            displayIds,
        )
    }

    companion object {
        private const val TAG = "MultiDisplayVeiledResizeTaskPositioner"

        // Timeout used for resize and drag CUJs, this is longer than the default timeout to avoid
        // timing out in the middle of a resize or drag action.
        private val LONG_CUJ_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(/* duration= */ 10L)

        private val ALPHA_FOR_WINDOW_ON_DISPLAY_WITH_CURSOR = 1.0f
        private val ALPHA_FOR_WINDOW_ON_NON_CURSOR_DISPLAY = 0.7f
    }
}
