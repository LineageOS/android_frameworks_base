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
package com.android.wm.shell.windowdecor.caption

import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Region
import android.graphics.RegionIterator
import android.os.Binder
import android.os.Handler
import android.os.Trace
import com.android.internal.jank.Cuj
import com.android.internal.jank.InteractionJankMonitor
import android.view.Display
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.View
import android.view.WindowManager
import android.window.DesktopExperienceFlags
import android.window.WindowContainerTransaction
import com.android.app.tracing.traceSection
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION
import com.android.wm.shell.shared.annotations.ShellBackgroundThread
import com.android.wm.shell.shared.annotations.ShellMainThreadImmediate
import com.android.wm.shell.windowdecor.HandleMenuController
import com.android.wm.shell.windowdecor.LayoutMenuController
import com.android.wm.shell.windowdecor.ManageWindowsMenuController
import com.android.wm.shell.windowdecor.TaskFocusStateConsumer
import com.android.wm.shell.windowdecor.WindowDecoration2.RelayoutParams
import com.android.wm.shell.windowdecor.WindowDecorationInsets
import com.android.wm.shell.windowdecor.common.CaptionRegionHelper
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHost
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHostSupplier
import com.android.wm.shell.windowdecor.extension.identityHashCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Creates, updates, and removes the caption and its related menus based on [RunningTaskInfo]
 * changes and user interactions.
 *
 * @param <T> The type of the caption's root view
 */
abstract class CaptionController<T>(
    protected var taskInfo: RunningTaskInfo,
    private val windowDecorViewHostSupplier: WindowDecorViewHostSupplier<WindowDecorViewHost>,
    protected val taskOrganizer: ShellTaskOrganizer,
    @field:ShellBackgroundThread protected val bgScope: CoroutineScope,
    mainScope: CoroutineScope,
    @field:ShellMainThreadImmediate protected val mainScopeImmediate: CoroutineScope,
) where T : View, T : TaskFocusStateConsumer {

    protected val mainControllerScope =
        CoroutineScope(mainScope.coroutineContext + SupervisorJob(mainScope.coroutineContext[Job]))

    protected val mainControllerScopeImmediate =
        CoroutineScope(
            mainScopeImmediate.coroutineContext + mainControllerScope.coroutineContext[Job]!!
        )

    private var captionViewHost: WindowDecorViewHost? = null
    private var windowDecorationViewHolder: WindowDecorationViewHolder<*>? = null
    protected lateinit var captionLayoutResult: CaptionRelayoutResult
    private lateinit var decorWindowContext: Context
    private val windowDecorationInsetsOwner = Binder()
    private var windowDecorationInsets: WindowDecorationInsets? = null
    protected lateinit var display: Display

    /**
     * Creates an [InteractionJankMonitor.Configuration.Builder] for Jank tracking.
     */
    fun createJankConfigBuilder(
        @Cuj.CujType cujType: Int,
        timeoutMs: Long,
        handler: Handler,
    ): InteractionJankMonitor.Configuration.Builder? {
        val view = windowDecorationViewHolder?.rootView ?: return null
        return InteractionJankMonitor.Configuration.Builder
            .withView(cujType, view)
            .setTimeout(timeoutMs)
    }

    @Deprecated("Use shouldShowCaption or CaptionLayoutResult.isCaptionVisible instead")
    protected var isCaptionVisible = false
    var hasGlobalFocus = false
    var setExcludeLayerJob: Job? = null
    private var captionWindowTitle: String = "Caption of Task=${taskInfo.taskId}"

    /**
     * Whether this class is receiving a gesture started inside the root view through
     * [injectMotionEvent]
     */
    private var injectingGestureOfInterest = false

    /** Controller for layout menu or null if caption does not implement a layout menu. */
    open val layoutMenuController: LayoutMenuController? = null
    /** Controller for handle menu or null if caption does not implement a handle menu. */
    open val handleMenuController: HandleMenuController? = null
    /**
     * Controller for manage windows menu or null if caption does not implement a manage windows
     * menu.
     */
    open val manageWindowsMenuController: ManageWindowsMenuController? = null

    /** Inflates the correct caption view and returns the view's view holder. */
    protected abstract fun createCaptionView(): WindowDecorationViewHolder<*>

    /** Type of caption. */
    abstract val captionType: CaptionType

    /**
     * Returns the caption height including any additional padding that will be added to the
     * caption.
     */
    abstract fun getCaptionHeight(): Int

    /** Returns the width of the caption. */
    protected abstract fun getCaptionWidth(): Int

    /**
     * Updates the UI elements within the view holder. This is called right after the view holder is
     * created and at other times when the controller believes there is enough new data to update
     * the view holder again (e.g. when TaskInfo is ready, or updated).
     */
    protected abstract fun updateViewHolder(
        captionLayoutResult: CaptionRelayoutResult? = null,
        useFocusedStyle: Boolean = false,
        animatingTaskResizeOrReposition: Boolean = false,
    )

    /** The occluding elements inside the caption. */
    abstract val occludingElements: List<OccludingElement>

    /** Returns the valid drag area for a task or null if task cannot be dragged. */
    open fun calculateValidDragArea(displayId: Int = taskInfo.displayId): Rect? = null

    /** Called when a task is animating after being repositioned or resized. */
    open fun onAnimatingTaskRepositioningOrResize(animatingTaskResizeOrReposition: Boolean) {}

    /** Defines caption visibility, deferring to [forceCaptionShow] regardless of task state. */
    private fun shouldShowCaptionProtected(forceCaptionShow: Boolean): Boolean =
        if (Flags.enableDelegateShouldShowCaptionToController()) {
            forceCaptionShow || shouldShowCaption()
        } else {
            isCaptionVisible
        }

    /** Defines caption visibility. */
    protected open fun shouldShowCaption(): Boolean {
        // If window decoration for all tasks flag is enabled, task visibility check happens
        // in CaptionVisibilityHelper.
        return DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue ||
            taskInfo.isVisible
    }

    /**
     * Whether the caption surface should be excluded from the task snapshot (e.g. the one used in
     * recents).
     */
    abstract fun shouldExcludeCaptionFromTaskSnapshot(): Boolean

    /** Sets the application display name used for accessibility descriptions. */
    fun setCaptionAppName(appName: CharSequence) {
        captionWindowTitle = "Caption of $appName"
        if (!this::captionLayoutResult.isInitialized) {
            return
        }
        val lp = captionLayoutResult.layoutParams ?: return
        val viewHost = captionViewHost ?: return
        val viewHolder = windowDecorationViewHolder ?: return
        lp.title = captionWindowTitle
        viewHost.updateViewAsync(
            taskInfo.token,
            viewHolder.rootView,
            lp,
            taskInfo.configuration,
            captionLayoutResult.touchableRegion,
        )
    }

    /**
     * Called by [WindowDecoration2] to trigger a new relayout to update the caption and its views.
     */
    open fun relayout(
        params: RelayoutParams,
        parentContainer: SurfaceControl,
        display: Display,
        decorWindowContext: Context,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        insetsOwner: Binder,
    ): CaptionRelayoutResult =
        traceSection(
            traceTag = Trace.TRACE_TAG_WINDOW_MANAGER,
            name = "CaptionController#relayout",
        ) {
            this.display = display
            taskInfo = params.runningTaskInfo
            hasGlobalFocus = params.hasGlobalFocus
            this.decorWindowContext = decorWindowContext

            val creatingNewViewHolder = windowDecorationViewHolder == null
            val viewHolder = getOrCreateViewHolder()
            isCaptionVisible = taskInfo.isVisible && params.isCaptionVisible
            val viewHost = getOrCreateViewHost(decorWindowContext, display)
            val taskBounds = taskInfo.getConfiguration().windowConfiguration.bounds
            val captionTopPadding = getCaptionTopPadding()
            val captionHeight = getCaptionHeight()
            val captionWidth = getCaptionWidth()
            val captionX = (taskBounds.width() - captionWidth) / 2
            val captionY = 0
            val elements = occludingElements
            val localCaptionBounds =
                Rect(captionX, captionY, captionX + captionWidth, captionY + captionHeight)
            val customizableCaptionRegion =
                CaptionRegionHelper.calculateCustomizableRegion(
                    context = decorWindowContext,
                    taskInfo = taskInfo,
                    elements = elements,
                    localCaptionBounds = localCaptionBounds,
                )
            val touchableRegion =
                if (shouldShowCaptionProtected(params.shouldForceShowCaption)) {
                    CaptionRegionHelper.calculateLimitedTouchableRegion(
                        context = decorWindowContext,
                        taskInfo = taskInfo,
                        displayExclusionRegion = params.displayExclusionRegion,
                        elements = elements,
                        localCaptionBounds = localCaptionBounds,
                    )
                } else {
                    Region()
                }
            val excludeCaptionFromTaskSnapshot = shouldExcludeCaptionFromTaskSnapshot()

            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "relayout with taskBounds=%s captionSize=%dx%d captionTopPadding=%d " +
                    "captionX=%d captionY=%d elements=%s customizableCaptionRegion=%s " +
                    "touchableRegion=%s excludeCaptionFromTaskSnapshot=%b",
                taskBounds,
                captionHeight,
                captionWidth,
                captionTopPadding,
                captionX,
                captionY,
                elements,
                customizableCaptionRegion.toReadableString(),
                touchableRegion,
                excludeCaptionFromTaskSnapshot,
            )

            updateCaptionContainerSurface(
                parentContainer,
                startT,
                captionWidth,
                captionHeight,
                captionX,
                excludeFromTaskSnapshot = excludeCaptionFromTaskSnapshot,
            )
            val newInsets =
                calculateCaptionInsets(
                    params = params,
                    elements = elements,
                    decorWindowContext = decorWindowContext,
                    captionHeight = captionHeight,
                    taskBounds = taskBounds,
                    localCaptionBounds = localCaptionBounds,
                    insetsOwner = insetsOwner,
                )

            val layoutParams: WindowManager.LayoutParams =
                WindowManager.LayoutParams(
                    captionWidth,
                    captionHeight,
                    WindowManager.LayoutParams.TYPE_APPLICATION_CAPTION_BAR,
                    0,
                    PixelFormat.TRANSPARENT,
                )
            traceSection(
                traceTag = Trace.TRACE_TAG_WINDOW_MANAGER,
                name = "CaptionController#relayout-updateViewHost",
            ) {
                viewHolder.setTopPadding(captionTopPadding)
                viewHolder.setTaskFocusState(params.latchedGlobalFocusDuringRecents)
                updateViewHierarchy(
                    params,
                    viewHost,
                    viewHolder.rootView,
                    captionWidth,
                    captionHeight,
                    startT,
                    touchableRegion,
                    layoutParams,
                )
                val matrix = Matrix().apply { setTranslate(captionX.toFloat(), 0f) }
                viewHost.setWindowMatrix(matrix)
            }

            captionLayoutResult =
                CaptionRelayoutResult(
                    captionHeight = captionHeight,
                    captionWidth = captionWidth,
                    captionX = captionX,
                    captionY = captionY,
                    captionTopPadding = captionTopPadding,
                    customizableCaptionRegion = customizableCaptionRegion,
                    isCaptionVisible = shouldShowCaptionProtected(params.shouldForceShowCaption),
                    captionInsets = newInsets,
                    layoutParams = layoutParams,
                    touchableRegion = touchableRegion,
                )
            if (creatingNewViewHolder) {
                updateViewHolder()
            }
            return captionLayoutResult
        }

    protected open fun getCaptionTopPadding(): Int = 0

    /** Updates the caption's view hierarchy. */
    @OptIn(ExperimentalStdlibApi::class)
    private fun updateViewHierarchy(
        params: RelayoutParams,
        viewHost: WindowDecorViewHost,
        view: View,
        captionWidth: Int,
        captionHeight: Int,
        startT: SurfaceControl.Transaction,
        touchableRegion: Region?,
        layoutParams: WindowManager.LayoutParams,
    ) =
        traceSection(
            traceTag = Trace.TRACE_TAG_WINDOW_MANAGER,
            name = "CaptionController#updateViewHierarchy",
        ) {
            val taskId = taskInfo.taskId
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "updateViewHierarchy of taskId=%d size=%dx%d touchableRegion=%s " +
                    "view=%s viewParent=%s viewHost=%s",
                taskId,
                captionWidth,
                captionHeight,
                touchableRegion,
                view.identityHashCode.toHexString(),
                view.parent.identityHashCode.toHexString(),
                viewHost,
            )
            // TODO (b/458497344): See if we can get around not using this to unblock
            // touch inputs getting consumed by the ViewHost's RootView
            val captionFlags =
                if (shouldShowCaptionProtected(params.shouldForceShowCaption)) {
                    if (android.view.flags.Flags.enableGlobalKeyboardWindowNavigation()) {
                        0
                    } else {
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    }
                } else {
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                }
            layoutParams.apply {
                flags = captionFlags
                title = captionWindowTitle
                setTrustedOverlay()
                inputFeatures = params.inputFeatures
            }
            if (params.asyncViewHost) {
                require(!params.applyStartTransactionOnDraw) {
                    "Cannot use sync draw tx with async relayout"
                }
                viewHost.updateViewAsync(
                    taskInfo.token,
                    view,
                    layoutParams,
                    taskInfo.configuration,
                    touchableRegion,
                )
            } else if (
                com.android.window.flags.Flags.perfectEdge() && params.applyStartTransactionOnDraw
            ) {
                val seqId = taskInfo.seqId
                viewHost.updateView(
                    taskInfo.token,
                    view,
                    layoutParams,
                    taskInfo.configuration,
                    touchableRegion,
                    startT,
                ) { t ->
                    startT.merge(t)
                    if (taskInfo.seqId > 0) {
                        bgScope.launch {
                            synchronized(taskOrganizer) {
                                taskOrganizer.applyTransaction(
                                    WindowContainerTransaction()
                                        .setWindowDecorationTransaction(
                                            taskInfo.token,
                                            seqId,
                                            startT,
                                        )
                                )
                            }
                        }
                    } else {
                        startT.apply()
                    }
                }
            } else {
                viewHost.updateView(
                    taskInfo.token,
                    view,
                    layoutParams,
                    taskInfo.configuration,
                    touchableRegion,
                    if (params.applyStartTransactionOnDraw) startT else null,
                    null,
                )
            }
        }

    private fun updateCaptionContainerSurface(
        parentContainer: SurfaceControl,
        startT: SurfaceControl.Transaction,
        captionWidth: Int,
        captionHeight: Int,
        captionX: Int,
        excludeFromTaskSnapshot: Boolean,
    ) {
        val captionSurface = captionViewHost?.surfaceControl ?: return
        startT
            .reparent(captionSurface, parentContainer)
            .setWindowCrop(captionSurface, captionWidth, captionHeight)
            .setPosition(captionSurface, captionX.toFloat(), /* y= */ 0f)
            .setLayer(captionSurface, CAPTION_LAYER_Z_ORDER)
            .show(captionSurface)
        val layers = arrayOf<SurfaceControl?>(captionSurface)
        clearExcludeLayerJob()
        if (excludeFromTaskSnapshot) {
            setExcludeLayerJob = bgScope.launch {
                synchronized(taskOrganizer) {
                    if (layers[0]?.isValid == true) {
                        taskOrganizer.setExcludeLayersFromTaskSnapshot(taskInfo.token, layers)
                    }
                }
            }
        }
    }

    /**
     * A temporary function to get cached caption visibility from either
     * [captionLayoutResult.isCaptionVisible] if [Flags.enableDelegateShouldShowCaptionToController]
     * is enabled and [isCaptionVisible] otherwise.
     *
     * TODO: b/503763965 - remove function once flag is removed
     */
    protected fun isVisibleInRecentLayout() =
        if (Flags.enableDelegateShouldShowCaptionToController()) {
            captionLayoutResult.isCaptionVisible
        } else {
            isCaptionVisible
        }

    /** Adds caption inset source to a WCT */
    fun addCaptionInset(wct: WindowContainerTransaction) {
        if (!this::captionLayoutResult.isInitialized) {
            return
        }
        val captionHeight = getCaptionHeight()
        if (captionHeight == 0 || !isVisibleInRecentLayout()) {
            return
        }

        val captionInsets = Rect(0, 0, 0, captionHeight)
        val newInsets =
            WindowDecorationInsets(
                token = taskInfo.token,
                owner = windowDecorationInsetsOwner,
                frame = captionInsets,
                boundingRects = emptyList(),
                insetsBoundingRects = emptyList(),
                flags = 0,
                shouldAddCaptionInset = true,
            )
        if (newInsets != windowDecorationInsets) {
            windowDecorationInsets = newInsets.apply { update(wct) }
        }
    }

    private fun calculateCaptionInsets(
        params: RelayoutParams,
        elements: List<OccludingElement>,
        decorWindowContext: Context,
        captionHeight: Int,
        taskBounds: Rect,
        localCaptionBounds: Rect,
        insetsOwner: Binder,
    ): WindowDecorationInsets? {
        if (!shouldShowCaptionProtected(params.shouldForceShowCaption) || !params.isInsetSource) {
            return null
        }
        // Caption inset is the full width of the task with the |captionHeight| and
        // positioned at the top of the task bounds, also in absolute coordinates.
        // So just reuse the task bounds and adjust the bottom coordinate.
        val captionInsetsRect = Rect(taskBounds)
        captionInsetsRect.bottom = captionInsetsRect.top + captionHeight

        // Caption bounding rectangles: these are optional, and are used to present finer
        // insets than traditional |Insets| to apps about where their content is occluded.
        // These are in coordinates relative to the caption frame.
        val boundingRects =
            if (!com.android.window.flags.Flags.improveFluidResizingPerformance()) {
                CaptionRegionHelper.calculateBoundingRectsInsets(
                    context = decorWindowContext,
                    captionFrame = localCaptionBounds,
                    elements = elements,
                )
            } else {
                emptyList()
            }
        val insetsBoundingRects =
            if (com.android.window.flags.Flags.improveFluidResizingPerformance()) {
                CaptionRegionHelper.calculateInsetsBoundingRectsInsets(
                    context = decorWindowContext,
                    captionFrame = localCaptionBounds,
                    elements = elements,
                )
            } else {
                emptyList()
            }

        return WindowDecorationInsets(
            token = taskInfo.token,
            owner = insetsOwner,
            frame = captionInsetsRect,
            boundingRects = boundingRects,
            insetsBoundingRects = insetsBoundingRects,
            flags = params.insetSourceFlags,
            shouldAddCaptionInset = params.isInsetSource,
        )
    }

    /** Checks whether the touch event falls inside the customizable caption region. */
    fun checkTouchEventInCustomizableRegion(ev: MotionEvent): Boolean {
        if (!this::captionLayoutResult.isInitialized) {
            ProtoLog.e(
                WM_SHELL_WINDOW_DECORATION,
                "%s: Unexpected call: checkTouchEventInCustomizableRegion " +
                    "called before initialization",
                TAG,
            )
            return false
        }
        return captionLayoutResult.customizableCaptionRegion.contains(
            ev.rawX.toInt(),
            ev.rawY.toInt(),
        )
    }

    /**
     * Returns caption's view holder if not null. Otherwise, inflates caption view and returns new
     * view holder.
     */
    private fun getOrCreateViewHolder(): WindowDecorationViewHolder<*> {
        val currentViewHolder = windowDecorationViewHolder
        if (currentViewHolder != null) {
            return currentViewHolder
        }
        val viewHolder = createCaptionView()
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "getOrCreateViewHolder() created new caption view: %s",
            viewHolder,
        )
        windowDecorationViewHolder = viewHolder
        return viewHolder
    }

    /** Releases all caption views. Returns true if caption view host is released. */
    open fun close(wct: WindowContainerTransaction, t: SurfaceControl.Transaction): Boolean =
        traceSection(
            traceTag = Trace.TRACE_TAG_WINDOW_MANAGER,
            name = "CaptionController#releaseViews",
        ) {
            mainControllerScope.cancel()
            windowDecorationInsets?.remove(wct)
            windowDecorationInsets = null
            windowDecorationViewHolder = null

            val viewHost = captionViewHost ?: return false
            clearExcludeLayerJob()
            synchronized(taskOrganizer) { windowDecorViewHostSupplier.release(viewHost, t) }
            captionViewHost = null
            bgScope.launch { taskOrganizer.clearExcludeLayersFromTaskSnapshot(taskInfo.token) }
            return true
        }

    /** Returns whether any part of the caption managed by this controller is currently hovered. */
    fun isHovered(): Boolean {
        return windowDecorationViewHolder?.isHovered() ?: false
    }

    private fun clearExcludeLayerJob() {
        setExcludeLayerJob?.cancel()
        setExcludeLayerJob = null
    }

    private fun getOrCreateViewHost(context: Context, display: Display): WindowDecorViewHost =
        traceSection(
            traceTag = Trace.TRACE_TAG_WINDOW_MANAGER,
            name = "CaptionController#getOrCreateViewHost",
        ) {
            val currentViewHost = captionViewHost
            if (currentViewHost != null) {
                return currentViewHost
            }
            val viewHost = windowDecorViewHostSupplier.acquire(context, display)
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "getOrCreateViewHost() acquired viewHost: %s",
                viewHost,
            )
            captionViewHost = viewHost
            return viewHost
        }

    /**
     * Inject the given [MotionEvent] into the root view if it exists and the gesture started in it.
     */
    fun injectMotionEvent(e: MotionEvent) {
        val rootView = windowDecorationViewHolder?.rootView ?: return

        val isDown = e.action == MotionEvent.ACTION_DOWN
        val isUpOrCancel =
            e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL
        val left = rootView.left.toFloat()
        val top = rootView.top.toFloat()
        e.offsetLocation(left, top)
        if (isDown) {
            injectingGestureOfInterest =
                e.x >= 0 && e.y >= 0 && e.x < rootView.width && e.y < rootView.height
        }
        if (injectingGestureOfInterest) {
            rootView.dispatchTouchEvent(e)
        }
        if (isUpOrCancel) {
            injectingGestureOfInterest = false
        }
        e.offsetLocation(-left, -top)
    }

    private fun Region.toReadableString(): String {
        val iterator = RegionIterator(this)
        val rect = Rect()
        val sb = StringBuilder()
        sb.append("Region[")
        var first = true
        while (iterator.next(rect)) {
            if (!first) {
                sb.append(", ")
            }
            sb.append(rect.toShortString())
            first = false
        }
        sb.append("]")
        return sb.toString()
    }

    /** Caption data calculated during [relayout]. */
    data class CaptionRelayoutResult(
        // The caption height with caption padding included
        val captionHeight: Int,
        val captionWidth: Int,
        // The caption x position relative to its parent task
        val captionX: Int,
        // The caption y position relative to its parent task
        val captionY: Int,
        val captionTopPadding: Int,
        // The region within the caption that is allowed to be customized by the app, in display
        // coordinates.
        val customizableCaptionRegion: Region,
        // Whether the caption is visible
        val isCaptionVisible: Boolean,
        // The recalculated insets for the caption.
        val captionInsets: WindowDecorationInsets? = null,
        // The layout params for the caption
        val layoutParams: WindowManager.LayoutParams? = null,
        // The touchable region for the caption
        val touchableRegion: Region? = null,
    )

    /** The type of caption added by this controller. */
    enum class CaptionType {
        APP_HANDLE,
        APP_HEADER,
        APP_PINNED,
        FULLSCREEN_HEADER,
        NO_CAPTION,
    }

    companion object {
        private const val TAG = "CaptionController"

        /**
         * The Z-order of the caption surface.
         *
         * We use [decorationContainerSurface] to define input window for task resizing; by layering
         * it in front of the caption surface, we can allow it to handle input prior to caption view
         * itself, treating corner inputs as resize events rather than repositioning.
         */
        private const val CAPTION_LAYER_Z_ORDER: Int = -1
    }
}
