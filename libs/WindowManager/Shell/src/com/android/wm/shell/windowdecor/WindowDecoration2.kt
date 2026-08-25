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

package com.android.wm.shell.windowdecor

import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import com.android.internal.jank.Cuj
import com.android.internal.jank.InteractionJankMonitor
import android.content.pm.ActivityInfo.CONFIG_ASSETS_PATHS
import android.content.pm.ActivityInfo.CONFIG_FONT_WEIGHT_ADJUSTMENT
import android.content.pm.ActivityInfo.CONFIG_UI_MODE
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Region
import android.graphics.drawable.ColorDrawable
import android.gui.BorderSettings
import android.gui.BoxShadowSettings
import android.os.Binder
import android.os.Handler
import android.os.Trace
import android.view.Display
import android.view.InsetsSource
import android.view.InsetsState
import android.view.SurfaceControl
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowlessWindowManager
import android.window.DesktopExperienceFlags
import android.window.TaskConstants
import android.window.WindowContainerTransaction
import androidx.core.content.res.use
import com.android.app.tracing.traceSection
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.BoxShadowHelper
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayController.OnDisplaysChangedListener
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION
import com.android.wm.shell.shared.animation.Interpolators
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.caption.CaptionController
import com.android.wm.shell.windowdecor.dragresize.TaskDragResizer
import com.android.wm.shell.windowdecor.extension.getDimensionPixelSize
import com.android.wm.shell.windowdecor.extension.isVisible
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Manages a container surface and a windowless window to show window decorations. Responsible to
 * update window decoration window state and layout parameters on task info changes and so that
 * window decoration is in correct state and bounds.
 *
 * The container surface is a child of the task display area in the same display, so that window
 * decorations can be drawn out of the task bounds and receive input events from out of the task
 * bounds to support drag resizing.
 *
 * The windowless window that hosts window decorations is positioned in front of all activities, to
 * allow the foreground activity to draw its own background behind window decorations, such as the
 * window captions.
 *
 * @param <T> The type of the root view
 */
abstract class WindowDecoration2<T>(
    var taskInfo: RunningTaskInfo,
    context: Context?,
    private val displayController: DisplayController,
    origTaskSurface: SurfaceControl,
    private val surfaceControlSupplier: () -> SurfaceControl,
    private val taskOrganizer: ShellTaskOrganizer,
    @ShellMainThread private val handler: Handler,
    @ShellMainThread private val mainScope: CoroutineScope,
    private val transitions: Transitions,
    private val surfaceControlBuilderSupplier: () -> SurfaceControl.Builder = {
        SurfaceControl.Builder()
    },
    private val surfaceControlTransactionSupplier: () -> SurfaceControl.Transaction = {
        SurfaceControl.Transaction()
    },
    private val windowContainerTransactionSupplier: () -> WindowContainerTransaction = {
        WindowContainerTransaction()
    },
) : TaskLayerPropertyHandoverTarget, AutoCloseable where T : View, T : TaskFocusStateConsumer {

    /** The controller responsible for managing the caption view and its interactions. */
    var captionController: CaptionController<T>? = null
    /** The binder that owns the caption insets for this task. */
    private var insetsOwner: Binder = Binder()
    private var captionInsets: WindowDecorationInsets? = null
    /** Returns the display associated with the task. */
    var display: Display? = displayController.getDisplay(taskInfo.displayId)
    private var windowDecorConfig: Configuration? = null
    /** The decor's context. */
    lateinit var decorWindowContext: Context
    /** Whether the task associated with the decor has global focus. */
    var hasGlobalFocus = false
    /** The exclusion region of the task's display. */
    val exclusionRegion = Region.obtain()
    /** The last calculated valid drag area of the task. */
    var lastValidDragArea: Rect? = null

    private val updateDecorWindowContext = updateDecor@{ newConfig: Configuration ->
        val displayContext =
            if (DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue) {
                displayController.getDisplayContext(taskInfo.displayId) ?: return@updateDecor
            } else {
                checkNotNull(context) {
                    "Expected non-null context when add window decoration for all tasks flag is" +
                        " disabled"
                }
            }
        decorWindowContext =
            displayContext.createConfigurationContext(newConfig).apply {
                setTheme(displayContext.themeResId)
            }
    }

    private val onDisplaysChangedListener: OnDisplaysChangedListener =
        object : OnDisplaysChangedListener {
            override fun onDisplayAdded(displayId: Int) {
                if (taskInfo.displayId != displayId) {
                    return
                }
                displayController.removeDisplayWindowListener(this)
                relayout(taskInfo, hasGlobalFocus, exclusionRegion)
            }
        }
    /** The surface control of the task that owns this decoration. */
    var taskSurface = cloneSurfaceControl(origTaskSurface, surfaceControlSupplier)
        private set

    protected var decorationContainerSurface: SurfaceControl? = null
    /** Sets the [TaskDragResizer] which allows task to be drag-resized. */
    var taskDragResizer: TaskDragResizer? = null

    /** Whether border settings are currently applied to [taskSurface]. */
    private var hasBorderApplied = false
    /** Whether box shadow settings are currently applied to [taskSurface]. */
    private var hasBoxShadowApplied = false

    protected var isKeyguardVisibleAndOccluded = false
    protected var isStatusBarVisible =
        displayController
            .getInsetsState(taskInfo.displayId)
            ?.isVisible(WindowInsets.Type.statusBars()) ?: false

    val taskLayerPropertyHandoverTarget: TaskLayerPropertyHandoverTarget?
        get() =
            if (Flags.enableRectMaximizedWindows()) {
                this
            } else {
                null
            }

    private val cornerRadiusPropertyAnimator =
        TaskSurfacePropertyAnimator.ofFloat(
            taskInfo.taskId,
            CORNER_RADIUS_PROPERTY,
            Interpolators.EMPHASIZED,
        ) { t, value ->
            t.setCornerRadius(taskSurface, value)
        }
    override val targetCornerRadius
        get() = cornerRadiusPropertyAnimator.targetValue

    /**
     * Creates an [InteractionJankMonitor.Configuration.Builder] for Jank tracking.
     */
    open fun createJankConfigBuilder(
        @Cuj.CujType cujType: Int,
        timeoutMs: Long,
        handler: Handler,
    ): InteractionJankMonitor.Configuration.Builder? {
        val builder =
            captionController?.createJankConfigBuilder(cujType, timeoutMs, handler)
                ?: if (::decorWindowContext.isInitialized && taskSurface.isValid) {
                    InteractionJankMonitor.Configuration.Builder.withSurface(
                        cujType,
                        decorWindowContext,
                        taskSurface,
                        handler,
                    ).setTimeout(timeoutMs)
                } else {
                    null
                } ?: return null
        val tag = taskInfo.realActivity?.packageName ?: taskInfo.baseActivity?.packageName
        if (!tag.isNullOrEmpty()) {
            builder.setTag(tag)
        }
        return builder
    }

    /**
     * Used by [DragPositioningCallback] to enforce drags ending in a valid position on [displayId].
     * Returns null if the task cannot be dragged.
     */
    open fun calculateValidDragArea(displayId: Int = taskInfo.displayId): Rect? = null

    /**
     * Returns the valid drag area of the task for [displayId]. Returns cached [lastValidDragArea]
     * if [displayId] matches the current task's display, or calculates it dynamically otherwise.
     */
    open fun getValidDragArea(displayId: Int = taskInfo.displayId): Rect? =
        if (displayId == taskInfo.displayId) {
            lastValidDragArea
        } else {
            calculateValidDragArea(displayId)
        }

    /** Creates the correct caption controller for the [CaptionType]. */
    abstract fun createCaptionController(
        captionType: CaptionController.CaptionType
    ): CaptionController<T>?

    /** Updates the window decorations when limited information is available. */
    abstract fun relayout(
        targetTaskInfo: RunningTaskInfo,
        hasGlobalFocus: Boolean,
        displayExclusionRegion: Region,
    )

    /**
     * Returns a [SurfaceControlPropertyValuesHolder] that contains any animation of the task
     * surface properties. Callers are responsible to run it synchronously with the pending
     * animation, a task resize animation in most cases.
     */
    fun createPropertyValuesHolderForAnimation(): SurfaceControlPropertyValuesHolder? =
        if (Flags.enableRectMaximizedWindows()) {
            cornerRadiusPropertyAnimator.createPropertyValuesHolder()
        } else {
            null
        }

    /**
     * Sets the latest target corner radius to the given transaction.
     *
     * <p>This method is only suitable to set the correct value at the end of a transition from
     * window states where window decorations don't manage task corner radius
     */
    override fun setTaskCornerRadiusAndHandOver(t: SurfaceControl.Transaction) {
        commitTaskCornerRadius(t, onlyCommitWhenChanged = false, cornerRadius = null)
    }

    /**
     * Sets the latest target corner radius to the given transaction. If [cornerRadius] is given,
     * update the target corner radius to it before sets the given transaction.
     *
     * <p>This method is only suitable to 1) set the correct value at the end of a transition from
     * window states where window decorations don't manage task corner radius; and 2) perform jump
     * cut for task resizing. In an ideal world we'd like to leverage window decoration to manage
     * task corner radius, and eliminate the first use.
     */
    fun commitTaskCornerRadius(
        t: SurfaceControl.Transaction,
        onlyCommitWhenChanged: Boolean,
        cornerRadius: Float? = null,
    ) {
        if (!Flags.enableRectMaximizedWindows()) {
            return
        }

        if (cornerRadius != null) {
            cornerRadiusPropertyAnimator.targetValue = cornerRadius
        }
        cornerRadiusPropertyAnimator.commitToTransaction(
            t,
            onlyCommitWhenChanged = onlyCommitWhenChanged,
            skipAnimation = true,
        )
    }

    /** Adds a listener to listen for changes on [targetCornerRadius]. */
    fun addOnTaskCornerRadiusChangeListener(listener: OnTaskCornerRadiusChangeListener) {
        if (!Flags.enableRectMaximizedWindows()) {
            return
        }
        cornerRadiusPropertyAnimator.addOnTargetValueChangeListener(listener)
    }

    /** Removes a listener added to listen for changes on [targetCornerRadius]. */
    fun removeOnTaskCornerRadiusChangeListener(listener: OnTaskCornerRadiusChangeListener) {
        if (!Flags.enableRectMaximizedWindows()) {
            return
        }
        cornerRadiusPropertyAnimator.removeTargetValueChangeListener(listener)
    }

    /**
     * Updates the task's window decorations given a change to the task (i.e. task visibility
     * change) or system (i.e. status bar showing/hiding).
     *
     * When a task info change occurs due to a [Transition], this function is called after a
     * transition is started but before the transition is animated. [startT] will be applied at the
     * start of [Transition#startAnimation] and [finishT] will be called on the transition's finish.
     *
     * If display associated with the task has not yet appeared or the task is not visible, returns
     * null. Otherwise, returns the [RelayoutResult].
     */
    fun relayout(
        params: RelayoutParams,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        wct: WindowContainerTransaction,
        newTaskSurface: SurfaceControl?,
    ): RelayoutResult<T>? =
        traceSection(
            traceTag = Trace.TRACE_TAG_WINDOW_MANAGER,
            name = "WindowDecoration2#relayout",
        ) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "%s: relayout(task=%d) startT=%d finishT=%d hasGlobalFocus=%b (ignoringRecents=%b)",
                TAG,
                taskInfo.taskId,
                startT.id,
                finishT.id,
                params.hasGlobalFocus,
                params.latchedGlobalFocusDuringRecents,
            )
            taskInfo = params.runningTaskInfo
            hasGlobalFocus = params.hasGlobalFocus
            exclusionRegion.set(params.displayExclusionRegion)

            if (
                decorationContainerSurface != null &&
                    newTaskSurface != null &&
                    !newTaskSurface.isSameSurface(taskSurface)
            ) {
                val containerSurface =
                    checkNotNull(decorationContainerSurface) {
                        "expected non-null decoration container surface"
                    }
                taskSurface.release()
                taskSurface = cloneSurfaceControl(newTaskSurface, surfaceControlSupplier)
                startT.reparent(containerSurface, taskSurface)
            }

            if (!taskInfo.isVisible) {
                lastValidDragArea = captionController?.calculateValidDragArea()
                // Do not remove insets, otherwise when the task becomes visible again the insets
                // will be brought back asynchronously (to the client) and will cause the app
                // content to jump/flicker. See b/409144747.
                releaseViews(wct, removeInsets = false)
                if (params.setTaskVisibilityPositionAndCrop) {
                    finishT.hide(taskSurface)
                }
                ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "relayout(task=%d) invisible task, skipping",
                    taskInfo.taskId,
                )
                return null
            }

            releaseViewsIfNeeded(params, wct)

            // If display has not yet appeared, return. Relayout will run again once display is
            // registered
            if (display == null) {
                ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "relayout(task=%d) null display, skipping",
                    taskInfo.taskId,
                )
                return null
            }

            val taskBounds = taskInfo.getConfiguration().windowConfiguration.bounds
            val taskWidth = taskBounds.width()
            val taskHeight = taskBounds.height()
            val borderSettings =
                if (params.borderSettingsId != Resources.ID_NULL) {
                    BoxShadowHelper.getBorderSettings(decorWindowContext, params.borderSettingsId)
                } else null

            val boxShadowSettings =
                if (params.boxShadowSettingsIds != null) {
                    BoxShadowHelper.getBoxShadowSettings(
                        decorWindowContext,
                        params.boxShadowSettingsIds,
                    )
                } else null

            val cornerRadius =
                decorWindowContext.resources.getDimensionPixelSize(
                    params.cornerRadiusId,
                    INVALID_CORNER_RADIUS,
                )

            val shadowRadius =
                decorWindowContext.resources.getDimensionPixelSize(
                    params.shadowRadiusId,
                    INVALID_SHADOW_RADIUS,
                )

            traceSection(
                traceTag = Trace.TRACE_TAG_WINDOW_MANAGER,
                name = "WindowDecoration2#relayout-updateSurfacesAndInsets",
            ) {
                updateDecorationContainerSurface(
                    startT,
                    taskWidth,
                    taskHeight,
                    params.isDecorationSurfaceNeeded,
                )
                updateTaskSurface(
                    params,
                    startT,
                    finishT,
                    taskWidth,
                    taskHeight,
                    borderSettings,
                    boxShadowSettings,
                    shadowRadius,
                    cornerRadius,
                )
            }

            val controller = getOrCreateCaptionController(params.captionType, wct, startT)
            if (controller == null) {
                val removedInsets = removeInsetsIfNeeded(wct)
                ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "relayout(task=%d) null caption controller, skipping (removedInsets=%b)",
                    taskInfo.taskId,
                    removedInsets,
                )
                return null
            }
            val captionResult =
                controller.relayout(
                    params = params,
                    parentContainer =
                        checkNotNull(decorationContainerSurface) {
                            "expected non-null decoration container surface control"
                        },
                    display = checkNotNull(display) { "expected non-null display" },
                    decorWindowContext = decorWindowContext,
                    startT = startT,
                    finishT = finishT,
                    insetsOwner = insetsOwner,
                )

            val newInsets = captionResult.captionInsets
            if (newInsets != captionInsets) {
                if (newInsets == null) {
                    if (removeInsetsIfNeeded(wct)) {
                        ProtoLog.d(
                            WM_SHELL_WINDOW_DECORATION,
                            "relayout(task=%d) removed insets",
                            taskInfo.taskId,
                        )
                    }
                } else {
                    newInsets.update(wct)
                }
                captionInsets = newInsets
            }
            lastValidDragArea = captionController?.calculateValidDragArea()

            return RelayoutResult(
                captionResult = captionResult,
                taskWidth = taskBounds.width(),
                taskHeight = taskBounds.height(),
                cornerRadius = cornerRadius,
                shadowRadius = shadowRadius,
                borderSettings = borderSettings,
                boxShadowSettings = boxShadowSettings,
            )
        }

    private fun getOrCreateCaptionController(
        captionType: CaptionController.CaptionType,
        wct: WindowContainerTransaction? = null,
        startT: SurfaceControl.Transaction? = null,
    ): CaptionController<T>? {
        if (captionController == null) {
            captionController = createCaptionController(captionType)
        } else if (captionController?.captionType != captionType) {
            releaseCaptionController(wct, startT)
            captionController = createCaptionController(captionType)
        }
        return captionController
    }

    /**
     * Releases current caption controller. When [wct] and [startT] are not-null then a caller is
     * expected to apply both of them, otherwise a new change transition is started and a [startT]
     * is applied. Returns `true` when the controller and its view is release, otherwise `false`.
     */
    private fun releaseCaptionController(
        wct: WindowContainerTransaction? = null,
        startT: SurfaceControl.Transaction? = null,
        removeInsets: Boolean = true,
    ): Boolean {
        val shouldApplyTransactions =
            when {
                wct != null && startT != null -> false // Let the upper layer apply them.
                wct == null && startT == null -> true
                else -> error("Unsupported null and non-null transactions")
            }
        val finalWct = wct ?: windowContainerTransactionSupplier()
        val t = startT ?: surfaceControlTransactionSupplier()

        val released = captionController?.close(finalWct, t) == true
        captionController = null
        val shouldRemoveInsets =
            if (Flags.enablePreserveCaptionInsetsForInvisibleTasks()) {
                removeInsets
            } else {
                true
            }
        if (shouldRemoveInsets) {
            if (removeInsetsIfNeeded(finalWct)) {
                ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "%s: releaseCaptionController: insets removed for taskId=%d",
                    TAG,
                    taskInfo.taskId,
                )
            }
        }

        if (!shouldApplyTransactions) {
            return released
        }

        t.apply()
        if (!finalWct.isEmpty) {
            mainScope.launch {
                transitions.startTransition(TRANSIT_CHANGE, finalWct, /* handler= */ null)
            }
        }
        return released
    }

    private fun updateTaskSurface(
        params: RelayoutParams,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        taskWidth: Int,
        taskHeight: Int,
        borderSettings: BorderSettings?,
        boxShadowSettings: BoxShadowSettings?,
        shadowRadius: Int,
        cornerRadius: Int,
    ) {
        if (params.setTaskVisibilityPositionAndCrop) {
            val taskPosition = taskInfo.positionInParent
            startT.setWindowCrop(taskSurface, taskWidth, taskHeight)
            finishT
                .setWindowCrop(taskSurface, taskWidth, taskHeight)
                .setPosition(taskSurface, taskPosition.x.toFloat(), taskPosition.y.toFloat())
        }

        if (params.setTaskVisibilityPositionAndCrop) {
            startT.show(taskSurface)
        }

        if (params.shouldSetBackground) {
            val backgroundColorInt =
                when {
                    DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue ||
                        Flags.useTaskDescriptionBackgroundColorBugfix() ->
                        params.runningTaskInfo.taskDescription?.backgroundColor?.takeIf { it != 0 }
                            ?: getBackgroundColor(decorWindowContext)
                    else -> getBackgroundColor(decorWindowContext)
                }
            val tmpColor =
                floatArrayOf(
                    Color.red(backgroundColorInt).toFloat() / 255f,
                    Color.green(backgroundColorInt).toFloat() / 255f,
                    Color.blue(backgroundColorInt).toFloat() / 255f,
                )
            startT.setColor(taskSurface, tmpColor)
        } else {
            startT.unsetColor(taskSurface)
        }

        updateTaskSurfaceOutline(
            params,
            startT,
            finishT,
            borderSettings,
            boxShadowSettings,
            shadowRadius,
            cornerRadius,
        )
    }

    private fun getBackgroundColor(context: Context): Int {
        return context
            .obtainStyledAttributes(
                intArrayOf(android.R.attr.windowBackground, android.R.attr.windowBackgroundFallback)
            )
            .use { typedArray ->
                val windowBackground = typedArray.getDrawable(0)
                val windowBackgroundFallback = typedArray.getDrawable(1)
                when {
                    windowBackground is ColorDrawable && windowBackground.color != 0 ->
                        windowBackground.color
                    windowBackgroundFallback is ColorDrawable &&
                        windowBackgroundFallback.color != 0 -> windowBackgroundFallback.color
                    else -> Color.BLACK
                }
            }
    }

    private fun updateTaskSurfaceOutline(
        params: RelayoutParams,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        borderSettings: BorderSettings?,
        boxShadowSettings: BoxShadowSettings?,
        shadowRadius: Int,
        cornerRadius: Int,
    ) {
        if (!params.inSyncWithTransition) {
            // Update these outline properties only when the relayout is driven by Transition
            // callbacks because they must be updated together with some of other properties (e.g.,
            // position) which is set by transition handler although the outline properties are
            // expected to be set by WindowDecoration instead of the transition handler.
            return
        }

        if (Flags.enableRectMaximizedWindows() && cornerRadius != INVALID_CORNER_RADIUS) {
            cornerRadiusPropertyAnimator.targetValue = cornerRadius.toFloat()

            // Always commit to the finish transaction to ensure the target value is committed
            // even if the caller doesn't run the animation properly.
            cornerRadiusPropertyAnimator.commitToTransaction(finishT, onlyCommitWhenChanged = false)
        }

        if (
            DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue &&
                !params.shouldUpdateTaskSurfaceOutline
        ) {
            // When leaving freeform to fullscreen, we must clear any existing border and box
            // shadow settings from the task surface before returning early so they do not persist
            // in fullscreen.
            if (hasBorderApplied) {
                startT.setBorderSettings(taskSurface, BorderSettings())
                finishT.setBorderSettings(taskSurface, BorderSettings())
                hasBorderApplied = false
            }
            if (hasBoxShadowApplied) {
                startT.setBoxShadowSettings(taskSurface, BoxShadowSettings())
                finishT.setBoxShadowSettings(taskSurface, BoxShadowSettings())
                hasBoxShadowApplied = false
            }
            return
        }

        val hasBorder = borderSettings != null && borderSettings.strokeWidth > 0
        if (hasBorder) {
            startT.setBorderSettings(taskSurface, borderSettings)
            finishT.setBorderSettings(taskSurface, borderSettings)
            hasBorderApplied = true
        } else if (hasBorderApplied) {
            startT.setBorderSettings(taskSurface, BorderSettings())
            finishT.setBorderSettings(taskSurface, BorderSettings())
            hasBorderApplied = false
        }

        val hasBoxShadow = boxShadowSettings != null && boxShadowSettings.boxShadows.isNotEmpty()
        if (hasBoxShadow) {
            startT.setBoxShadowSettings(taskSurface, boxShadowSettings)
            finishT.setBoxShadowSettings(taskSurface, boxShadowSettings)
            hasBoxShadowApplied = true
        } else if (hasBoxShadowApplied) {
            startT.setBoxShadowSettings(taskSurface, BoxShadowSettings())
            finishT.setBoxShadowSettings(taskSurface, BoxShadowSettings())
            hasBoxShadowApplied = false
        }

        if (shadowRadius != INVALID_SHADOW_RADIUS) {
            startT.setShadowRadius(taskSurface, shadowRadius.toFloat())
            finishT.setShadowRadius(taskSurface, shadowRadius.toFloat())
        }

        if (!Flags.enableRectMaximizedWindows() && cornerRadius != INVALID_CORNER_RADIUS) {
            startT.setCornerRadius(taskSurface, cornerRadius.toFloat())
            finishT.setCornerRadius(taskSurface, cornerRadius.toFloat())
        }
    }

    /**
     * Returns the [decorationContainerSurface] if not null. Otherwise, creates and returns a new
     * surface.
     */
    private fun getOrCreateDecorationSurface(
        taskInfo: RunningTaskInfo,
        t: SurfaceControl.Transaction,
    ): SurfaceControl {
        if (decorationContainerSurface != null) {
            return checkNotNull(decorationContainerSurface) {
                "expected non-null decoration container surface"
            }
        }
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "Creating new decoration container surface for taskId=%d",
            taskInfo.taskId,
        )
        val builder = surfaceControlBuilderSupplier()
        val containerSurface =
            builder
                .setName("Decor container of Task=" + taskInfo.taskId)
                .setContainerLayer()
                .setParent(taskSurface)
                .setCallsite("WindowDecoration2.getOrCreateDecorationSurface")
                .build()

        t.setTrustedOverlay(containerSurface, true)
            .setLayer(containerSurface, TaskConstants.TASK_CHILD_LAYER_WINDOW_DECORATIONS)
        decorationContainerSurface = containerSurface
        return containerSurface
    }

    /** Updates an existing decoration container surface. */
    private fun updateDecorationContainerSurface(
        startT: SurfaceControl.Transaction,
        taskWidth: Int,
        taskHeight: Int,
        isDecorationContainerSurfaceUsed: Boolean,
    ) {
        if (
            DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue &&
                !isDecorationContainerSurfaceUsed
        ) {
            // If decoration container surface is not needed, destroy it if it exists
            decorationContainerSurface?.let {
                ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Destroying decoration container surface for taskId=%d",
                    taskInfo.taskId,
                )
                startT.remove(it)
                decorationContainerSurface = null
            }
            return
        }

        getOrCreateDecorationSurface(taskInfo, startT).let {
            startT.setWindowCrop(it, taskWidth, taskHeight).show(it)
        }
    }

    private fun releaseViewsIfNeeded(params: RelayoutParams, wct: WindowContainerTransaction) =
        traceSection(
            traceTag = Trace.TRACE_TAG_WINDOW_MANAGER,
            name = "WindowDecoration2#relayout-releaseViewsIfNeeded",
        ) {
            val windowDecorConfigInitialized = windowDecorConfig != null
            val oldConfig = windowDecorConfig ?: taskInfo.configuration
            val newConfig = params.windowDecorConfig ?: taskInfo.configuration
            checkNotNull(newConfig) { "Expected Non-null Configuration for Window Decoration" }
            val fontScaleChanged = oldConfig.fontScale != taskInfo.configuration.fontScale
            val localeListChanged = oldConfig.locales != taskInfo.configuration.locales
            val densityDpiChanged = oldConfig.densityDpi != newConfig.densityDpi
            val oldNightMode = oldConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val newNightMode = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val diff = newConfig.diff(oldConfig)
            val themeChanged = (diff and CONFIG_ASSETS_PATHS) != 0 || (diff and CONFIG_UI_MODE) != 0
            val fontWeightChanged = (diff and CONFIG_FONT_WEIGHT_ADJUSTMENT) != 0
            windowDecorConfig = newConfig

            if (
                densityDpiChanged ||
                    display == null ||
                    display?.displayId != taskInfo.displayId ||
                    oldNightMode != newNightMode ||
                    !windowDecorConfigInitialized ||
                    fontScaleChanged ||
                    localeListChanged ||
                    themeChanged ||
                    fontWeightChanged
            ) {
                // Keep the insets, it's possible that after redrawing the views the end result
                // will be the same (e.g. if only the theme changed) so this will avoid an
                // unnecessary removal+addition. In the case the config change does affect the
                // resulting insets (e.g. density change), the caption will relayout with the same
                // |wct| and update the insets accordingly.
                releaseViews(wct, removeInsets = false)
                if (!obtainDisplayOrRegisterListener()) {
                    return
                }
                updateDecorWindowContext(newConfig)
            }
        }

    /** Updates the window decorations when keyguard visibility changes. */
    fun onKeyguardStateChanged(visible: Boolean, occluded: Boolean) {
        val prevVisAndOccluded = isKeyguardVisibleAndOccluded
        isKeyguardVisibleAndOccluded = visible && occluded
        val changed = prevVisAndOccluded != isKeyguardVisibleAndOccluded
        if (changed) {
            relayout(taskInfo, hasGlobalFocus, exclusionRegion)
        }
    }

    /** Updates the window decoration on status bar visibility changed. */
    fun onInsetsStateChanged(insetsState: InsetsState) {
        val prevStatusBarVisibility = isStatusBarVisible
        isStatusBarVisible = insetsState.isVisible(WindowInsets.Type.statusBars())
        val changed = prevStatusBarVisibility != isStatusBarVisible

        if (changed) {
            relayout(taskInfo, hasGlobalFocus, exclusionRegion)
        }
    }

    /** Updates the window decorations when exclusion region changes. */
    open fun onExclusionRegionChanged(exclusionRegion: Region) {
        relayout(taskInfo, hasGlobalFocus, exclusionRegion)
    }

    /** Updates the window decoration on status bar hover changes. */
    open fun onStatusBarHoverChanged(hovered: Boolean, x: Float, y: Float) {}

    /** Updates the window decoration on swipe-from-top gesture. */
    open fun onSwipeFromTop() {}

    /** Updates the window decoration on caption hover changes. */
    open fun onCaptionHoveredChanged() {}

    /**
     * Obtains the [Display] instance for the display ID in [taskInfo] if it exists or registers
     * [OnDisplaysChangedListener] if it doesn't.
     *
     * @return [true] if the [Display] instance exists; or [false] otherwise
     */
    private fun obtainDisplayOrRegisterListener(): Boolean {
        display = displayController.getDisplay(taskInfo.displayId)
        if (display == null) {
            // Post to the handler to avoid an infinite loop. See b/415631133 for more details.
            // TODO(b/419398609): Remove this whole work around once the root timing issue is
            //  resolved.
            handler.post { displayController.addDisplayWindowListener(onDisplaysChangedListener) }
            return false
        }
        return true
    }

    /**
     * Releases all window decoration views.
     *
     * @param wct The window container transaction to add removal operations to.
     * @param isFromClose True if this release is happening because the window decoration is
     *   closing permanently.
     * @param removeInsets True if caption insets should also be removed from WindowManager (e.g.
     *   when closing permanently), or false if they should be preserved (e.g. when task becomes
     *   invisible).
     */
    private fun releaseViews(
        wct: WindowContainerTransaction,
        isFromClose: Boolean = false,
        removeInsets: Boolean = isFromClose,
    ) =
        traceSection(
            traceTag = Trace.TRACE_TAG_WINDOW_MANAGER,
            name = "WindowDecoration2#releaseViews",
        ) {
            val t = surfaceControlTransactionSupplier()

            var released = false

            decorationContainerSurface?.let {
                when {
                    isFromClose &&
                        !DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue &&
                        Flags.useTaskDescriptionBackgroundColorBugfix() &&
                        taskSurface.isValid -> t.unsetColor(taskSurface)
                }
                t.remove(it)
                decorationContainerSurface = null
                released = true
            }

            released = released or releaseCaptionController(wct, t, removeInsets = removeInsets)
            if (released) {
                t.apply()
            }
        }

    override fun close() =
        traceSection(traceTag = Trace.TRACE_TAG_WINDOW_MANAGER, name = "WindowDecoration2#close") {
            displayController.removeDisplayWindowListener(onDisplaysChangedListener)
            taskDragResizer?.close()
            val wct = windowContainerTransactionSupplier()
            releaseViews(wct, isFromClose = true, removeInsets = true)
            if (!wct.isEmpty) {
                mainScope.launch {
                    transitions.startTransition(TRANSIT_CHANGE, wct, /* handler= */ null)
                }
            }
            taskSurface.release()
        }

    private fun removeInsetsIfNeeded(wct: WindowContainerTransaction): Boolean {
        if (captionInsets == null) {
            return false
        }
        captionInsets?.remove(wct)
        captionInsets = null
         if (!Flags.enablePreserveCaptionInsetsForInvisibleTasks()) {
            // Make |insetsOwner| a |val| when this flag is removed.
            insetsOwner = Binder()
        }
        return true
    }

    private fun cloneSurfaceControl(
        sc: SurfaceControl,
        surfaceControlSupplier: () -> SurfaceControl,
    ) = surfaceControlSupplier().apply { copyFrom(sc, TAG) }

    /** Holds the data required to update the window decorations. */
    data class RelayoutParams(
        val runningTaskInfo: RunningTaskInfo,
        val captionType: CaptionController.CaptionType,
        val inputFeatures: Int = 0,
        val isInsetSource: Boolean = true,
        @InsetsSource.Flags val insetSourceFlags: Int = 0,
        val displayExclusionRegion: Region = Region.obtain(),
        val shadowRadiusId: Int = Resources.ID_NULL,
        val cornerRadiusId: Int = Resources.ID_NULL,
        val borderSettingsId: Int = Resources.ID_NULL,
        val boxShadowSettingsIds: IntArray? = null,
        @Deprecated("Use CaptionController#shouldShowCaption")
        val isCaptionVisible: Boolean = false,
        val windowDecorConfig: Configuration? = null,
        val asyncViewHost: Boolean = false,
        val applyStartTransactionOnDraw: Boolean = false,
        val setTaskVisibilityPositionAndCrop: Boolean = false,
        val hasGlobalFocus: Boolean = false,
        val latchedGlobalFocusDuringRecents: Boolean = false,
        val shouldSetAppBounds: Boolean = false,
        val shouldSetBackground: Boolean = false,
        val shouldUpdateTaskSurfaceOutline: Boolean = true,
        val inSyncWithTransition: Boolean = false,
        val isDecorationSurfaceNeeded: Boolean = true,
        // If true, caption controllers must show captions, regardless of state
        val shouldForceShowCaption: Boolean = false,
    )

    /** Data calculated and retrieved during a [relayout] call. */
    data class RelayoutResult<T>(
        val captionResult: CaptionController.CaptionRelayoutResult,
        val taskWidth: Int,
        val taskHeight: Int,
        val cornerRadius: Int = INVALID_CORNER_RADIUS,
        val shadowRadius: Int = INVALID_SHADOW_RADIUS,
        val borderSettings: BorderSettings? = null,
        val boxShadowSettings: BoxShadowSettings? = null,
    ) where T : View, T : TaskFocusStateConsumer

    /** Creates [SurfaceControlViewHost] for window decoration views. */
    interface SurfaceControlViewHostFactory {

        /** Returns a new [SurfaceControlViewHost]. */
        fun create(
            c: Context,
            d: Display,
            wmm: WindowlessWindowManager,
            callsite: String = TAG,
        ): SurfaceControlViewHost = SurfaceControlViewHost(c, d, wmm, callsite)
    }

    companion object {
        private const val TAG = "WindowDecoration2"

        private const val CORNER_RADIUS_PROPERTY = "window_decor_corner_radius"

        /**
         * The Z-order of the task input sink in [DragPositioningCallback].
         *
         * This task input sink is used to prevent undesired dispatching of motion events out of
         * task bounds; by layering it behind the caption surface, we allow captions to handle input
         * events first.
         */
        private const val INPUT_SINK_Z_ORDER: Int = -2

        /** Invalid corner radius that signifies that corner radius should not be set. */
        const val INVALID_CORNER_RADIUS: Int = -1

        /** Invalid corner radius that signifies that shadow radius should not be set. */
        const val INVALID_SHADOW_RADIUS: Int = -1
    }
}
