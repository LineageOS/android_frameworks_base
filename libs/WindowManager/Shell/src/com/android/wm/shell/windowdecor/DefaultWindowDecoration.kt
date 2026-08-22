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
import android.app.compat.CompatChanges
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ActivityInfo.CONFIG_FONT_SCALE
import android.content.pm.ActivityInfo.CONFIG_LOCALE
import android.content.pm.ActivityInfo.CONFIG_UI_MODE
import android.content.res.Configuration
import android.content.res.Resources.ID_NULL
import android.graphics.Point
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.Region
import android.os.Handler
import android.os.Trace
import android.os.UserHandle
import android.util.Size
import android.view.Choreographer
import android.view.InsetsSource.FLAG_FORCE_CONSUMING
import android.view.InsetsSource.FLAG_FORCE_CONSUMING_OPAQUE_CAPTION_BAR
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.View.OnGenericMotionListener
import android.view.View.OnLongClickListener
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.INPUT_FEATURE_SPY
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManagerGlobal
import android.window.DesktopExperienceFlags
import android.window.WindowContainerTransaction
import androidx.annotation.VisibleForTesting
import com.android.app.tracing.traceSection
import com.android.internal.policy.DesktopModeCompatPolicy
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.apptoweb.AppToWebRepository
import com.android.wm.shell.apptoweb.DialogLifecycleListener
import com.android.wm.shell.apptoweb.OpenByDefaultFirstRunPrompt
import com.android.wm.shell.common.ComponentUtils
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.LockTaskChangeListener
import com.android.wm.shell.common.MultiInstanceHelper
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.SyncTransactionQueue
import com.android.wm.shell.common.split.SplitScreenUtils.shouldHideAppHandleInSplitPortrait
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.WindowDecorCaptionRepository
import com.android.wm.shell.desktopmode.areTaskBoundsStableBounds
import com.android.wm.shell.desktopmode.desktopfirst.isDisplayDesktopFirst
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController
import com.android.wm.shell.recents.RecentsTransitionStateTracker
import com.android.wm.shell.shared.annotations.ShellBackgroundThread
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.annotations.ShellMainThreadImmediate
import com.android.wm.shell.shared.bubbles.BubbleFeatureConfig
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_BOTTOM_OR_RIGHT
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.transition.FocusTransitionObserver
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.caption.CaptionController
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandleController
import com.android.wm.shell.windowdecor.caption.appheader.AppHeaderController
import com.android.wm.shell.windowdecor.caption.appheader.AppHeaderViewHolder
import com.android.wm.shell.windowdecor.caption.fullscreenheader.FullscreenHeaderController
import com.android.wm.shell.windowdecor.caption.fullscreenheader.FullscreenHeaderViewHolder
import com.android.wm.shell.windowdecor.caption.pinnedheader.AppPinnedController
import com.android.wm.shell.windowdecor.common.CaptionVisibilityHelper
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.ExclusionRegionListener
import com.android.wm.shell.windowdecor.common.Theme
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoader
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHost
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHostSupplier
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallbackUtility.DragEventListener
import com.android.wm.shell.windowdecor.dragresize.DragResizeInputListener
import com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry
import com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.DisabledEdge
import com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.getFineResizeCornerSize
import com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.getLargeResizeCornerSize
import com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.getResizeEdgeHandleSize
import com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.getResizeHandleEdgeInset
import com.android.wm.shell.windowdecor.extension.getDimensionPixelSize
import com.android.wm.shell.windowdecor.extension.isDragResizable
import com.android.wm.shell.windowdecor.extension.isFullscreen
import com.android.wm.shell.windowdecor.extension.isTransparentCaptionBarAppearance
import com.android.wm.shell.windowdecor.extension.requestingImmersive
import java.util.Optional
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.launch

/**
 * Default window decoration implementation that controls both the app handle and the app header
 * captions. This class also adds various decorations to the window including the [ResizeVeil].
 */
class DefaultWindowDecoration
@JvmOverloads
constructor(
    initialTaskInfo: RunningTaskInfo,
    taskSurface: SurfaceControl,
    private val context: Context?,
    private val userContext: Context,
    private val displayController: DisplayController,
    private val taskResourceLoader: WindowDecorTaskResourceLoader,
    private val splitScreenController: SplitScreenController,
    private val desktopUserRepositories: DesktopUserRepositories,
    private val taskOrganizer: ShellTaskOrganizer,
    @ShellMainThread private val handler: Handler,
    @ShellMainThread private val mainExecutor: ShellExecutor,
    @ShellMainThread private val mainDispatcher: MainCoroutineDispatcher,
    @ShellMainThread private val mainScope: CoroutineScope,
    @ShellMainThreadImmediate private val mainImmediateScope: CoroutineScope,
    @ShellBackgroundThread private val bgExecutor: ShellExecutor,
    @ShellBackgroundThread private val bgScope: CoroutineScope,
    private val transitions: Transitions,
    private val choreographer: Choreographer,
    private val syncQueue: SyncTransactionQueue,
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    private val windowDecorViewHostSupplier: WindowDecorViewHostSupplier<WindowDecorViewHost>,
    private val multiInstanceHelper: MultiInstanceHelper,
    private val windowDecorCaptionRepository: WindowDecorCaptionRepository,
    private val desktopModeUiEventLogger: DesktopModeUiEventLogger,
    private val desktopModeCompatPolicy: DesktopModeCompatPolicy,
    private val desktopState: DesktopState,
    private val desktopConfig: DesktopConfig,
    private val windowDecorationActions: WindowDecorationActions,
    private val appToWebRepository: AppToWebRepository,
    private val captionVisibilityHelper: CaptionVisibilityHelper,
    private val focusTransitionObserver: FocusTransitionObserver,
    private val recentsTransitionStateTracker: RecentsTransitionStateTracker,
    private val statusBarHoverPositionProvider: (displayId: Int) -> Optional<PointF>,
    private val shouldLatchTaskFocus: (taskInfo: RunningTaskInfo) -> Boolean,
    private val surfaceControlBuilderSupplier: () -> SurfaceControl.Builder = {
        SurfaceControl.Builder()
    },
    private val surfaceControlTransactionSupplier: () -> SurfaceControl.Transaction = {
        SurfaceControl.Transaction()
    },
    private val windowContainerTransactionSupplier: () -> WindowContainerTransaction = {
        WindowContainerTransaction()
    },
    surfaceControlSupplier: () -> SurfaceControl = { SurfaceControl() },
    private val lockTaskChangeListener: LockTaskChangeListener,
    private val appHeaderViewHolderFactory: AppHeaderViewHolder.Factory =
        AppHeaderViewHolder.DefaultFactory(),
    private val fullscreenHeaderViewHolderFactory: FullscreenHeaderViewHolder.Factory =
        FullscreenHeaderViewHolder.DefaultFactory(),
    val pinnedLayerController: PinnedLayerController?,
    private val desktopTasksController: DesktopTasksController,
    private val decorThemeUtilFactory: DecorThemeUtil.Factory,
    private val bubbleFeatureConfig: BubbleFeatureConfig,
) :
    WindowDecoration2<WindowDecorLinearLayout>(
        initialTaskInfo,
        context,
        displayController,
        taskSurface,
        surfaceControlSupplier,
        taskOrganizer,
        handler,
        mainScope,
        transitions,
    ) {
    private lateinit var gestureInterceptor: WindowDecorLinearLayout.GestureInterceptor
    private lateinit var onLongClickListener: OnLongClickListener
    private lateinit var onGenericMotionListener: OnGenericMotionListener
    private lateinit var exclusionRegionListener: ExclusionRegionListener
    private lateinit var dragPositioningCallback: DragPositioningCallback

    private var disabledResizingEdge = DisabledEdge.NONE
    private val taskPositionInParent = Point()
    private var dragResizeListener: DragResizeInputListener? = null
    private var resizeVeil: ResizeVeil? = null
    private var openByDefaultFirstRunPrompt: OpenByDefaultFirstRunPrompt? = null
    private val isOpenByDefaultFirstRunPromptActive
        get() = openByDefaultFirstRunPrompt != null

    private val windowManagerWrapper: WindowManagerWrapper? = null

    private val positionInParent
        get() = taskInfo.positionInParent

    // True if task is in desktop windowing with fullscreen bounds while app is requesting
    // immersive mode.
    private val inFullImmersive
        get() = desktopUserRepositories.current.isTaskInFullImmersiveState(taskInfo.taskId)

    private val taskBounds: Rect
        get() = taskInfo.getConfiguration().windowConfiguration.bounds

    private val taskWidth
        get() = taskBounds.width()

    private val taskHeight
        get() = taskBounds.height()

    /** Returns the current user. */
    val user: UserHandle
        get() = userContext.user

    private val captionType
        get() = captionController?.captionType ?: CaptionController.CaptionType.NO_CAPTION

    val isAppHeader: Boolean
        get() = captionType == CaptionController.CaptionType.APP_HEADER

    val isAppPinned: Boolean
        get() = captionType == CaptionController.CaptionType.APP_PINNED

    val isFullscreenHeader: Boolean
        get() = captionType == CaptionController.CaptionType.FULLSCREEN_HEADER

    val layoutMenuController: LayoutMenuController?
        get() = captionController?.layoutMenuController

    val handleMenuController: HandleMenuController?
        get() = captionController?.handleMenuController

    val manageWindowsMenuController: ManageWindowsMenuController?
        get() = captionController?.manageWindowsMenuController

    private val appTheme = { taskInfo: RunningTaskInfo ->
        val themeContext =
            if (DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue) {
                userContext
            } else {
                checkNotNull(context) {
                    "Expected non-null context when add window decoration for all tasks flag is" +
                        " disabled"
                }
            }
        decorThemeUtilFactory.create(themeContext).getAppTheme(taskInfo)
    }

    init {
        taskResourceLoader.onWindowDecorCreated(taskInfo)
    }

    /** Declares whether the window decoration is being dragged. */
    var isDragging = false
        set(value) {
            field = value
            // If we are dragging, close the layout menu if it's open
            if (value) {
                layoutMenuController?.closeLayoutMenu()
            }
        }

    /**
     * Declares whether a real Recents transition is currently active.
     *
     * <p>When a real Recents transition is active we allow that transition to take ownership of the
     * corner radius of its task surfaces, so each window decoration should stop updating the corner
     * radius of its task surface during that time.
     *
     * <p>On the other hand, a synthetic Recents transition holds no task leashes and assumes no
     * responsibilities of corner radius management.
     */
    private val isRealRecentsTransitionRunning
        get() =
            display
                ?.let { recentsTransitionStateTracker.forDisplay(it.displayId) }
                ?.let { it.isRecentsTransitionRunning() && !it.isSyntheticTransition() } ?: false

    /**
     * Represents the effective focus state of the app, which latches onto focus during a recents
     * transition. While a transition is running, focus can be granted (if [hasGlobalFocus] becomes
     * true) but cannot be taken away. Once the decoration runs through [relayout] after the
     * transition, this value resets to strictly mirror [hasGlobalFocus]. See [hasGlobalFocus] and
     * [isRealRecentsTransitionRunning].
     *
     * This is used for edge cases where captions need to differentiate between the true focus state
     * and the visual focus state for styling. For example, an app technically loses focus when
     * swiping up to recents/overview, but due to the transient nature of the recents screen, its
     * caption should still be styled as if it were focused.
     */
    private var latchedGlobalFocusDuringRecents = false

    /** Adds the [dragResizeListener] which gets notified on the task being drag resized. */
    fun addDragResizeListener(dragResizeListener: DragEventListener?) {
        taskDragResizer?.addDragEventListener(dragResizeListener)
    }

    /** Removes the [dragResizeListener] if previously added. */
    fun removeDragResizeListener(dragResizeListener: DragEventListener?) {
        taskDragResizer?.removeDragEventListener(dragResizeListener)
    }

    /** Set the listeners for the decorations. */
    fun setListeners(
        gestureInterceptor: WindowDecorLinearLayout.GestureInterceptor,
        onLongClickListener: OnLongClickListener,
        onGenericMotionListener: OnGenericMotionListener,
    ) {
        this.gestureInterceptor = gestureInterceptor
        this.onLongClickListener = onLongClickListener
        this.onGenericMotionListener = onGenericMotionListener
    }

    /**
     * Sets the [exclusionRegionListener] which is notified when the exclusion region is changed or
     * dismissed.
     */
    fun setExclusionRegionListener(exclusionRegionListener: ExclusionRegionListener) {
        this.exclusionRegionListener = exclusionRegionListener
    }

    /** Sets the [dragPositioningCallback] which is called when a task is repositioned via drag. */
    fun setDragPositioningCallback(dragPositioningCallback: DragPositioningCallback) {
        this.dragPositioningCallback = dragPositioningCallback
    }

    /**
     * To be called when exclusion region is changed to allow [relayout] to be called if necessary.
     */
    override fun onExclusionRegionChanged(exclusionRegion: Region) {
        if (
            captionType == CaptionController.CaptionType.APP_HANDLE ||
                (DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue &&
                    captionType == CaptionController.CaptionType.NO_CAPTION)
        ) {
            // Avoid unnecessary relayouts for app handle and no caption cases. See b/383672263
            return
        }
        relayout(taskInfo, hasGlobalFocus, exclusionRegion)
    }

    /**
     * Disables resizing for the [disabledResizingEdge]. Executes immediately or delays if
     * [shouldDelayUpdate].
     */
    fun updateDisabledResizingEdge(disabledResizingEdge: DisabledEdge, shouldDelayUpdate: Boolean) {
        this.disabledResizingEdge = disabledResizingEdge
        if (shouldDelayUpdate) return
        decorationContainerSurface?.let { updateDragResizeListenerIfNeeded(it, it) }
    }

    private fun isFluidResizingApp(): Boolean {
        if (!desktopConfig.isVeiledResizeEnabled) {
            return true
        }
        if (!Flags.enableFluidResizingForListedApps()) {
            return false
        }
        val packageName = ComponentUtils.getPackageName(taskInfo) ?: return false
        return CompatChanges.isChangeEnabled(
            ActivityInfo.ENABLE_FLUID_RESIZING,
            packageName,
            userContext.getUser(),
        )
    }

    /** Updates all window decorations, including any existing caption. */
    override fun relayout(
        targetTaskInfo: RunningTaskInfo,
        hasGlobalFocus: Boolean,
        displayExclusionRegion: Region,
    ) {
        val t = surfaceControlTransactionSupplier.invoke()
        // The visibility, crop and position of the task should only be set when a task is
        // fluid resizing. In all other cases, it is expected that the transition handler sets
        // those task properties to allow the handler time to animate with full control of the task
        // leash. In general, allowing the window decoration to set any of these is likely to cause
        // incorrect frames and flickering because relayouts from TaskListener#onTaskInfoChanged
        // aren't synchronized with shell transition callbacks, so if they come too early it
        // might show/hide or crop the task at a bad time.
        // Fluid resizing is exempt from this because it intentionally doesn't use shell
        // transitions to resize the task, so onTaskInfoChanged relayouts is the only way to make
        // sure the crop is set correctly.
        val shouldSetTaskVisibilityPositionAndCrop =
            isFluidResizingApp() &&
                (taskDragResizer?.isResizingOrAnimating() == true || taskInfo.seqId > 0)

        // For headers only (i.e. in freeform): use |applyStartTransactionOnDraw| so that the
        // transaction (that applies task crop) is synced with the buffer transaction (that draws
        // the View). Both will be shown on screen at the same, whereas applying them independently
        // causes flickering. See b/270202228.
        val applyTransactionOnDraw = targetTaskInfo.isFreeform
        relayout(
            targetTaskInfo,
            t,
            t,
            applyTransactionOnDraw,
            shouldSetTaskVisibilityPositionAndCrop,
            hasGlobalFocus,
            displayExclusionRegion,
            inSyncWithTransition = false,
            taskSurface,
        )
        if (!applyTransactionOnDraw) {
            t.apply()
        }
    }

    /** Updates all window decorations, including any existing caption. */
    fun relayout(
        targetTaskInfo: RunningTaskInfo,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        applyStartTransactionOnDraw: Boolean,
        shouldSetTaskVisibilityPositionAndCrop: Boolean,
        hasGlobalFocus: Boolean,
        displayExclusionRegion: Region,
        inSyncWithTransition: Boolean,
        taskSurface: SurfaceControl?,
    ) =
        traceSection("DefaultWindowDecoration#relayout") {
            val configChanged = updateTaskInfo(targetTaskInfo)
            taskInfo.capturedLink?.let {
                appToWebRepository.setCapturedLink(
                    taskInfo.taskId,
                    it,
                    taskInfo.capturedLinkTimestamp,
                )
            }
            // Focus can be granted when task focus is latched, but not taken away.
            if (!shouldLatchTaskFocus(taskInfo) || hasGlobalFocus) {
                latchedGlobalFocusDuringRecents = hasGlobalFocus
            }
            val relayoutParams =
                getRelayoutParams(
                    splitScreenController,
                    applyStartTransactionOnDraw,
                    shouldSetTaskVisibilityPositionAndCrop,
                    hasGlobalFocus,
                    latchedGlobalFocusDuringRecents,
                    displayExclusionRegion,
                    desktopModeCompatPolicy.shouldExcludeCaptionFromAppBounds(targetTaskInfo),
                    desktopConfig,
                    inSyncWithTransition,
                )

            val wct = windowContainerTransactionSupplier.invoke()
            val oldDecorationSurface = decorationContainerSurface
            relayout(relayoutParams, startT, finishT, wct, taskSurface)

            // Apply window container transactions if needed
            if (!wct.isEmpty) {
                if (relayoutParams.shouldSetAppBounds) {
                    // When expanding from PiP to freeform, we need to start a Transition for
                    // applying
                    // the inset changes so that PiP receives the insets for the final bounds. This
                    // is
                    // because |mShouldSetAppBounds| applies the insets by modifying app bounds,
                    // which
                    // can cause a bounds offset that needs to be reported to transition handlers.
                    traceSection("DesktopModeWindowDecoration#relayout-startTransition") {
                        handler.post {
                            transitions.startTransition(TRANSIT_CHANGE, wct, /* handler= */ null)
                        }
                    }
                } else {
                    traceSection("DesktopModeWindowDecoration#relayout-applyWCT") {
                        bgExecutor.execute { taskOrganizer.applyTransaction(wct) }
                    }
                }
                Trace.endSection()
            }

            decorationContainerSurface?.let { surface ->
                updateDragResizeListenerIfNeeded(surface, oldDecorationSurface)
            } ?: closeDragResizeListener()
            updateOpenByDefaultFirstRunPromptIfNeeded(configChanged, taskInfo)
        }

    private fun getOrCreateWindowManagerWrapper(): WindowManagerWrapper {
        val wmWrapper =
            windowManagerWrapper
                ?: WindowManagerWrapper(
                    decorWindowContext.getSystemService(WindowManager::class.java)
                )
        displayController.getDisplayContext(taskInfo.displayId)?.let {
            wmWrapper.updateWindowManager(it.getSystemService(WindowManager::class.java))
        }
        return wmWrapper
    }

    /**
     * Updates [taskInfo] to [targetTaskInfo] and checks if a relevant configuration change occurred
     * (such as UI mode, locale, or font scale changes).
     *
     * @param targetTaskInfo The new [RunningTaskInfo] for the task.
     * @return `true` if relevant configuration changes occurred; `false` otherwise.
     */
    private fun updateTaskInfo(targetTaskInfo: RunningTaskInfo): Boolean {
        val oldConfig = taskInfo.configuration
        // Check for relevant configuration changes
        val newConfig = targetTaskInfo.configuration
        val diff = newConfig.diff(oldConfig)
        // Check for UI mode (dark/light), locale, or font scale changes
        val configChanged = (diff and (CONFIG_UI_MODE or CONFIG_LOCALE or CONFIG_FONT_SCALE)) != 0
        taskInfo = targetTaskInfo
        return configChanged
    }

    /**
     * Returns `true` if the task should use the FULLSCREEN_HEADER.
     *
     * This is distinct from an app requesting immersive mode while in freeform.
     */
    private fun shouldUseFullscreenHeader(
        targetTaskInfo: RunningTaskInfo,
        splitScreenController: SplitScreenController,
    ): Boolean =
        if (DesktopExperienceFlags.ENABLE_FULLSCREEN_WINDOW_CONTROLS.isTrue()) {
            val isFullscreenOrInSplitScreen =
                targetTaskInfo.isFullscreen ||
                    (Flags.enableSplitscreenFullscreenHeader() &&
                        splitScreenController.isTaskInSplitScreen(targetTaskInfo.taskId))
            isFullscreenOrInSplitScreen &&
                rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(targetTaskInfo.displayId)
        } else {
            false
        }

    @VisibleForTesting
    fun getRelayoutParams(
        splitScreenController: SplitScreenController,
        applyStartTransactionOnDraw: Boolean,
        shouldSetTaskVisibilityPositionAndCrop: Boolean,
        hasGlobalFocus: Boolean,
        latchedGlobalFocusDuringRecents: Boolean,
        displayExclusionRegion: Region,
        shouldExcludeCaptionFromAppBounds: Boolean,
        desktopConfig: DesktopConfig,
        inSyncWithTransition: Boolean,
    ): RelayoutParams {
        val shouldCreateCaption =
            !DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue ||
                captionVisibilityHelper.shouldCreateCaption(taskInfo, isKeyguardVisibleAndOccluded)
        val isPinnedLayer = pinnedLayerController?.isPinned(taskInfo.taskId) ?: false
        val captionType =
            when {
                !shouldCreateCaption -> CaptionController.CaptionType.NO_CAPTION
                isPinnedLayer -> CaptionController.CaptionType.APP_PINNED
                taskInfo.isFreeform -> CaptionController.CaptionType.APP_HEADER
                shouldUseFullscreenHeader(taskInfo, splitScreenController) ->
                    CaptionController.CaptionType.FULLSCREEN_HEADER
                else -> CaptionController.CaptionType.APP_HANDLE
            }
        val isAppHeader = captionType == CaptionController.CaptionType.APP_HEADER
        val isAppHandle = captionType == CaptionController.CaptionType.APP_HANDLE
        val isFullscreenHeader = captionType == CaptionController.CaptionType.FULLSCREEN_HEADER

        // Allow the handle view to be delayed since the handle is just a small addition to the
        // window, whereas the header cannot be delayed because it is expected to be visible from
        // the first frame.
        val asyncViewHost = isAppHandle || isFullscreenHeader

        val isBottomSplit =
            !splitScreenController.isLeftRightSplit &&
                (splitScreenController.getSplitPosition(taskInfo.taskId) ==
                    SPLIT_POSITION_BOTTOM_OR_RIGHT)
        val isInsetSource =
            !shouldExcludeCaptionFromAppBounds &&
                ((isAppHeader && !inFullImmersive) ||
                    isPinnedLayer ||
                    isBottomSplit ||
                    (Flags.enableCustomHeaderInFullscreen() &&
                        isFullscreenHeader &&
                        taskInfo.isTransparentCaptionBarAppearance))
        var inputFeatures = 0
        if (android.view.flags.Flags.enableGlobalKeyboardWindowNavigation()) {
            inputFeatures =
                inputFeatures or
                    WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_ON_TOUCH or
                    WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_DURING_SEARCH
        }
        var insetSourceFlags = 0
        if (
            isAppHeader ||
                isPinnedLayer ||
                (Flags.enableCustomHeaderInFullscreen() &&
                    isFullscreenHeader &&
                    taskInfo.isTransparentCaptionBarAppearance)
        ) {
            if (taskInfo.isTransparentCaptionBarAppearance) {
                // The app is requesting to customize the caption bar, which means input on
                // customizable/exclusion regions must go to the app instead of to the system.
                // Custom touchable regions OR spy windows are usually sufficient to satisfy this
                // requirement for the general case, but some edge cases make it so we actually
                // need both:
                // 1) Spy window by itself does not let a11y services "see" through the window and
                // focus the custom content. The touchable region carveout helps here. Note that
                // this is set by |CaptionController#calculateLimitedTouchableRegion|.
                // 2) When the app has a modal window on top of the window that reports exclusion
                // regions, the modal window actually blocks the exclusion region from being
                // reported to SystemUI, which prevents the window decoration from correctly
                // setting the touchable region (of the caption) and thus touching the
                // custom region has the input consumed by the caption and makes it impossible for
                // the modal to be closed in this region, see b/414521306.
                // So by setting the spy feature the input can fall through to the windows below,
                // but more precisely it allows the first motion event over a modal window to fall
                // through and dismiss the modal, even when the caption touchable region is not
                // being limited.
                inputFeatures = inputFeatures or WindowManager.LayoutParams.INPUT_FEATURE_SPY
            } else if (!shouldExcludeCaptionFromAppBounds) {
                // Force-consume the caption bar insets when the app tries to hide the
                // caption. This improves app compatibility of immersive apps.
                insetSourceFlags = insetSourceFlags or FLAG_FORCE_CONSUMING
            }
            if (!shouldExcludeCaptionFromAppBounds) {
                // Always force-consume the caption bar insets for maximum app compatibility,
                // including non-immersive apps that just don't handle caption insets properly.
                insetSourceFlags = insetSourceFlags or FLAG_FORCE_CONSUMING_OPAQUE_CAPTION_BAR
            }
            inputFeatures =
                inputFeatures or WindowManager.LayoutParams.INPUT_FEATURE_DISPLAY_TOPOLOGY_AWARE
        } else if (isAppHandle) {
            // Add input feature spy flag if caption is an app handle so that input is not stolen
            // when motion event exits caption view.
            inputFeatures = inputFeatures or INPUT_FEATURE_SPY
        }

        // The configuration used to layout the window decoration. A copy is made instead of using
        // the original reference so that the configuration isn't mutated on config changes and
        // diff checks can be made in WindowDecoration#relayout using the pre/post-relayout
        // configuration. See b/301119301.
        // TODO: b/301119301 - consider moving the config data needed for diffs to relayout params
        // instead of using a whole Configuration as a parameter.
        val windowDecorConfig =
            if (isAppHeader) {
                // Should match the density of the task. The task may have had its density
                // overridden
                // to be different that SysUI's.
                Configuration(taskInfo.configuration)
            } else if (desktopConfig.useDesktopOverrideDensity) {
                // The task has had its density overridden, but keep using the system's density to
                // layout the header.
                val config =
                    displayController
                        .getDisplayContext(taskInfo.displayId)
                        ?.resources
                        ?.configuration ?: taskInfo.configuration
                Configuration(config)
            } else {
                Configuration(taskInfo.configuration)
            }

        // Set opaque background for all freeform tasks to prevent freeform tasks below
        // from being visible if freeform task window above is translucent.
        // Otherwise if fluid resize is enabled, add a background to freeform tasks.
        val shouldSetBackground = desktopConfig.shouldSetBackground(taskInfo)

        val isCaptionVisible =
            when {
                Flags.enableDelegateShouldShowCaptionToController() -> {
                    // Caption visibility is delegated to the caption controller themselves
                    false
                }
                DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue ->
                    shouldShowCaption(captionType)
                else -> shouldShowCaption(captionType, lockTaskChangeListener.isTaskLocked)
            }

        // Task outline (i.e. corner radius and shadows) should update when a task is in desktop
        // windowing with non-fullscreen bounds
        val shouldUpdateTaskSurfaceOutline = taskInfo.isFreeform && !inFullImmersive

        // Decoration container surface is needed if (1) caption should be attached to task or
        // (2) task is drag resizable, requiring a DragResizeInputListener
        val isDecorationSurfaceNeeded =
            if (DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue) {
                captionType != CaptionController.CaptionType.NO_CAPTION ||
                    taskInfo.isDragResizable(inFullImmersive)
            } else {
                true
            }

        // Force controllers to show caption when dragging
        val forceCaptionShow = Flags.enableDelegateShouldShowCaptionToController() && isDragging

        return RelayoutParams(
            runningTaskInfo = taskInfo,
            captionType = captionType,
            inputFeatures = inputFeatures,
            isInsetSource = isInsetSource,
            insetSourceFlags = insetSourceFlags,
            displayExclusionRegion = Region.obtain(displayExclusionRegion),
            shadowRadiusId = getShadowRadiusId(captionType, hasGlobalFocus),
            cornerRadiusId =
                getCornerRadiusId(
                    captionType,
                    taskInfo.displayId,
                    taskInfo.configuration.windowConfiguration.bounds,
                ),
            borderSettingsId = getBorderSettingsId(captionType, taskInfo, hasGlobalFocus),
            boxShadowSettingsIds = getShadowSettingsIds(captionType, hasGlobalFocus),
            isCaptionVisible = isCaptionVisible,
            windowDecorConfig = windowDecorConfig,
            asyncViewHost = asyncViewHost,
            applyStartTransactionOnDraw = applyStartTransactionOnDraw,
            setTaskVisibilityPositionAndCrop = shouldSetTaskVisibilityPositionAndCrop,
            hasGlobalFocus = hasGlobalFocus,
            latchedGlobalFocusDuringRecents = latchedGlobalFocusDuringRecents,
            shouldSetBackground = shouldSetBackground,
            shouldUpdateTaskSurfaceOutline = shouldUpdateTaskSurfaceOutline,
            inSyncWithTransition = inSyncWithTransition,
            isDecorationSurfaceNeeded = isDecorationSurfaceNeeded,
            shouldForceShowCaption = forceCaptionShow,
        )
    }

    private fun getShadowSettingsIds(
        captionType: CaptionController.CaptionType,
        hasGlobalFocus: Boolean,
    ): IntArray? =
        if (
            !DesktopExperienceFlags.ENABLE_FREEFORM_BOX_SHADOWS_V2.isTrue ||
                !shouldDecorateBorders(captionType) ||
                !desktopConfig.useWindowShadow(isFocusedWindow = hasGlobalFocus)
        ) {
            null
        } else if (hasGlobalFocus) {
            intArrayOf(R.style.BoxShadowParamsKeyFocused, R.style.BoxShadowParamsAmbientFocused)
        } else {
            intArrayOf(R.style.BoxShadowParamsKeyUnfocused, R.style.BoxShadowParamsAmbientUnfocused)
        }

    private fun getBorderSettingsId(
        captionType: CaptionController.CaptionType,
        targetTaskInfo: RunningTaskInfo,
        hasGlobalFocus: Boolean,
    ): Int =
        if (
            !DesktopExperienceFlags.ENABLE_FREEFORM_BOX_SHADOWS_V2.isTrue ||
                !shouldDecorateBorders(captionType) ||
                !desktopConfig.useWindowShadow(isFocusedWindow = hasGlobalFocus)
        ) {
            ID_NULL
        } else if (appTheme(targetTaskInfo) == Theme.DARK) {
            if (hasGlobalFocus) {
                R.style.BorderSettingsFocusedDark
            } else {
                R.style.BorderSettingsUnfocusedDark
            }
        } else {
            if (hasGlobalFocus) R.style.BorderSettingsFocusedLight
            else R.style.BorderSettingsUnfocusedLight
        }

    private fun getShadowRadiusId(
        captionType: CaptionController.CaptionType,
        hasGlobalFocus: Boolean,
    ): Int =
        if (DesktopExperienceFlags.ENABLE_FREEFORM_BOX_SHADOWS_V2.isTrue) {
            ID_NULL
        } else if (
            !shouldDecorateBorders(captionType) ||
                !desktopConfig.useWindowShadow(isFocusedWindow = hasGlobalFocus)
        ) {
            ID_NULL
        } else if (hasGlobalFocus) {
            R.dimen.freeform_decor_shadow_focused_thickness
        } else {
            R.dimen.freeform_decor_shadow_unfocused_thickness
        }

    private fun getCornerRadiusId(
        captionType: CaptionController.CaptionType,
        displayId: Int,
        taskBounds: Rect,
    ): Int {
        if (!desktopConfig.useRoundedCorners || isRealRecentsTransitionRunning) {
            return ID_NULL
        }

        if (!shouldDecorateBorders(captionType) || inFullImmersive) {
            return com.android.wm.shell.shared.R.dimen.desktop_windowing_zero_rounded_corner_radius
        }

        val displayLayout = displayController.getDisplayLayout(displayId)
        if (
            Flags.enableRectMaximizedWindows() &&
                areTaskBoundsStableBounds(displayId, taskBounds, displayLayout)
        ) {
            return com.android.wm.shell.shared.R.dimen.desktop_windowing_zero_rounded_corner_radius
        }

        return com.android.wm.shell.shared.R.dimen.desktop_windowing_freeform_rounded_corner_radius
    }

    private fun shouldDecorateBorders(captionType: CaptionController.CaptionType) =
        when (captionType) {
            CaptionController.CaptionType.APP_HEADER,
            CaptionController.CaptionType.APP_PINNED -> true
            else -> false
        }

    override fun onStatusBarHoverChanged(hovered: Boolean, x: Float, y: Float) {
        if (captionType == CaptionController.CaptionType.FULLSCREEN_HEADER) {
            (captionController as? FullscreenHeaderController)?.onStatusBarHoverChanged(
                hovered,
                x,
                y,
            )
        }
    }

    override fun onCaptionHoveredChanged() {
        if (captionType == CaptionController.CaptionType.FULLSCREEN_HEADER) {
            (captionController as? FullscreenHeaderController)?.onCaptionHoverChanged()
        }
    }

    override fun onSwipeFromTop() {
        if (!Flags.enableSwipeDownToShowFullscreenHeader()) {
            return
        }
        if (captionType == CaptionController.CaptionType.FULLSCREEN_HEADER) {
            (captionController as? FullscreenHeaderController)?.onSwipeFromTop()
        }
    }

    private fun isTaskAndStatusBarHovered(targetTaskInfo: RunningTaskInfo): Boolean {
        return isTaskAndStatusBarHovered(
            statusBarHoverPositionProvider(targetTaskInfo.displayId).orElse(null),
            targetTaskInfo,
            displayController,
            taskOrganizer,
        )
    }

    /** Returns `true` if the app handle caption should be hidden based on current state. */
    private fun shouldHideAppHandleCaption(): Boolean {
        if (captionType != CaptionController.CaptionType.APP_HANDLE) {
            return false
        }
        val inImmersiveSplit =
            splitScreenController.isTaskInAppHandleImmersiveSplitScreen(taskInfo.taskId) &&
                (isStatusBarVisible || splitScreenController.isDividerMoving)
        val inSplitPortrait =
            shouldHideAppHandleInSplitPortrait(
                splitScreenController,
                taskInfo.taskId,
                displayController.getDisplayContext(taskInfo.displayId)?.resources?.configuration,
                context?.resources,
            )
        return inImmersiveSplit || inSplitPortrait
    }

    private fun shouldShowCaption(captionType: CaptionController.CaptionType) =
        when {
            // If caption is not created for this task, return false
            captionType == CaptionController.CaptionType.NO_CAPTION -> false
            captionType == CaptionController.CaptionType.APP_HANDLE &&
                shouldHideAppHandleCaption() -> false
            // If task is being dragged by caption, force caption to show to prevent loss of
            // drag input
            isDragging -> true
            captionType == CaptionController.CaptionType.FULLSCREEN_HEADER &&
                taskInfo.requestingImmersive -> {
                isStatusBarVisible
            }
            captionType == CaptionController.CaptionType.FULLSCREEN_HEADER -> {
                (captionController as? FullscreenHeaderController)?.shouldShowCaption()
                    ?: calculateDefaultFullscreenHeaderVisibility(taskInfo)
            }
            // Always show the caption when status bar is visible, regardless of the mode
            isStatusBarVisible -> true
            // The status bar is not visible, so fullscreen windows, whether due to a task being
            // in
            // WINDOWING_MODE_FULLSCREEN or full-immersive, should follow the status bar
            inFullImmersive || taskInfo.isFullscreen -> false
            // Caption should always be visible in freeform mode.
            //  TODO: b/447166117 - Investigate how it's possible for the status bar visibility
            // to be false while a freeform window is open if the status bar is always
            // forcibly-shown. It may be that the InsetsState (from which
            // |mIsStatusBarVisible|
            //   is set) still contains an invisible insets source in immersive cases even if
            // the
            //   status bar is shown?
            taskInfo.isFreeform -> true
            // Return true by default
            else -> true
        }

    @Deprecated("Use shouldShowCaption(captionType)")
    private fun shouldShowCaption(
        captionType: CaptionController.CaptionType,
        isTaskLocked: Boolean,
    ): Boolean {
        var showCaption: Boolean
        if (isDragging) {
            // If the task is being dragged, the caption should not be hidden so that it continues
            // receiving input
            showCaption = true
        } else if (
            captionType == CaptionController.CaptionType.APP_HANDLE && shouldHideAppHandleCaption()
        ) {
            showCaption = false
        } else if (captionType == CaptionController.CaptionType.FULLSCREEN_HEADER) {
            showCaption =
                if (taskInfo.requestingImmersive) {
                    isStatusBarVisible
                } else {
                    (captionController as? FullscreenHeaderController)?.shouldShowCaption()
                        ?: calculateDefaultFullscreenHeaderVisibility(taskInfo)
                }
        } else if (inFullImmersive) {
            showCaption = isStatusBarVisible && !isKeyguardVisibleAndOccluded

            if (!taskInfo.isFreeform) {
                showCaption = showCaption && !isTaskLocked
            }
        } else {
            // Caption should always be visible in freeform mode. When not in freeform,
            // align with the status bar except when showing over keyguard (where it should not
            // shown).
            //  TODO: b/447166117 - Investigate how it's possible for the status bar visibility to
            //   be false while a freeform window is open if the status bar is always
            //   forcibly-shown. It may be that the InsetsState (from which |mIsStatusBarVisible|
            //   is set) still contains an invisible insets source in immersive cases even if the
            //   status bar is shown?
            showCaption =
                taskInfo.isFreeform || (isStatusBarVisible && !isKeyguardVisibleAndOccluded)

            if (!taskInfo.isFreeform) {
                showCaption = showCaption && !isTaskLocked
            }
        }

        return showCaption
    }

    private fun updateDragResizeListenerIfNeeded(
        decorationContainerSurface: SurfaceControl,
        prevContainerSurface: SurfaceControl?,
    ) {
        val taskPositionChanged = !taskInfo.positionInParent.equals(taskPositionInParent)
        if (!taskInfo.isDragResizable(inFullImmersive)) {
            closeDragResizeListener()
            if (taskPositionChanged) {
                // We still want to track caption bar's exclusion region on a non-resizeable task.
                updateExclusionRegion()
            }
            return
        }
        updateDragResizeListener(decorationContainerSurface, prevContainerSurface) { geometryChanged
            ->
            if (geometryChanged || taskPositionChanged) {
                updateExclusionRegion()
            }
        }
    }

    private fun updateDragResizeListener(
        decorationContainerSurface: SurfaceControl,
        prevContainerSurface: SurfaceControl?,
        onUpdateFinished: (Boolean) -> Unit,
    ) {
        val containerSurfaceChanged = prevContainerSurface != decorationContainerSurface
        if (containerSurfaceChanged) {
            closeDragResizeListener()
        }
        val listener =
            dragResizeListener
                ?: DragResizeInputListener(
                    decorWindowContext,
                    WindowManagerGlobal.getWindowSession(),
                    mainExecutor,
                    bgExecutor,
                    handler,
                    choreographer,
                    checkNotNull(display?.displayId) { "expected non-null display" },
                    decorationContainerSurface,
                    dragPositioningCallback,
                    surfaceControlBuilderSupplier,
                ) {
                    captionController?.injectMotionEvent(it)
                }
        val touchSlop = ViewConfiguration.get(decorWindowContext).scaledTouchSlop
        val res = decorWindowContext.resources
        val newGeometry =
            DragResizeWindowGeometry(
                getCornerRadius(),
                Size(taskWidth, taskHeight),
                getResizeEdgeHandleSize(res),
                getResizeHandleEdgeInset(res),
                getFineResizeCornerSize(res),
                getLargeResizeCornerSize(res),
                disabledResizingEdge,
            )
        listener.addInitializedCallback {
            onUpdateFinished.invoke(listener.setGeometry(newGeometry, touchSlop))
        }
        dragResizeListener = listener
    }

    /**
     * Sets the latest target corner radius to the given transaction. If [taskBounds] is given,
     * update the target corner radius according to [taskBounds] and [displayId] before sets the
     * given transaction. If [cornerRadius] is given, update the target corner radius to it before
     * sets the given transaction.
     */
    fun commitTaskCornerRadius(
        t: SurfaceControl.Transaction,
        onlyCommitWhenChanged: Boolean,
        displayId: Int? = null,
        taskBounds: Rect? = null,
        cornerRadius: Float? = null,
    ) =
        if (taskBounds == null) {
            super.commitTaskCornerRadius(t, onlyCommitWhenChanged, cornerRadius = cornerRadius)
        } else {
            super.commitTaskCornerRadius(
                t,
                onlyCommitWhenChanged,
                cornerRadius = getCornerRadius(displayId, taskBounds).toFloat(),
            )
        }

    private fun getCornerRadius(displayId: Int? = null, taskBounds: Rect? = null): Int {
        val curDisplayId = displayId ?: taskInfo.displayId
        val curTaskBounds = taskBounds ?: taskInfo.configuration.windowConfiguration.bounds
        return decorWindowContext.resources.getDimensionPixelSize(
            getCornerRadiusId(captionType, curDisplayId, curTaskBounds),
            defaultValue = 0,
        )
    }

    /**
     * Returns the valid drag area for this task if the task can be dragged. Otherwise, returns
     * null.
     */
    override fun calculateValidDragArea(displayId: Int): Rect? =
        captionController?.calculateValidDragArea(displayId)

    private fun updateExclusionRegion() {
        exclusionRegionListener.onExclusionRegionChanged(
            taskInfo.taskId,
            getGlobalExclusionRegion(),
        )
    }

    /**
     * Create a new exclusion region from the corner rects (if resizeable) and caption bounds of
     * this task.
     */
    private fun getGlobalExclusionRegion(): Region {
        val exclusionRegion = dragResizeListener?.cornersRegion ?: Region()
        if (inFullImmersive) {
            // Task can't be moved in full immersive, so skip excluding the caption region.
            return exclusionRegion
        }
        exclusionRegion.union(Rect(0, 0, taskWidth, captionController?.getCaptionHeight() ?: 0))
        exclusionRegion.translate(positionInParent.x, positionInParent.y)
        return exclusionRegion
    }

    /** Returns [true] if [dragResizeListener] should handle the motion event. */
    fun shouldResizeListenerHandleEvent(e: MotionEvent, offset: Point): Boolean {
        return dragResizeListener?.shouldHandleEvent(e, offset) ?: false
    }

    /** Returns [true] if [dragResizeListener] is handling the motion event. */
    fun isHandlingDragResize(): Boolean {
        return dragResizeListener?.isHandlingDragResize ?: false
    }

    private fun closeDragResizeListener() {
        dragResizeListener?.close()
        dragResizeListener = null
    }

    /** Returns true if task resize or reposition is currently being animated. */
    fun setAnimatingTaskResizeOrReposition(animatingTaskResizeOrReposition: Boolean) {
        captionController?.onAnimatingTaskRepositioningOrResize(animatingTaskResizeOrReposition)
    }

    /**
     * Create the resize veil for this task. Note the veil's visibility is View.GONE by default
     * until a resize event calls showResizeVeil below.
     */
    private fun getOrCreateResizeVeil(): ResizeVeil {
        val veil =
            resizeVeil
                ?: ResizeVeil(
                    context = decorWindowContext,
                    displayController = displayController,
                    taskResourceLoader = taskResourceLoader,
                    mainDispatcher = mainDispatcher,
                    mainImmediateScope = mainImmediateScope,
                    parentSurface = taskSurface,
                    surfaceControlTransactionSupplier = surfaceControlTransactionSupplier,
                    decorThemeUtilFactory = decorThemeUtilFactory,
                    taskInfo = taskInfo,
                )
        resizeVeil = veil
        return veil
    }

    /** Show the resize veil. */
    fun showResizeVeil(taskBounds: Rect) {
        getOrCreateResizeVeil().showVeil(taskSurface, taskBounds, taskInfo)
    }

    /** Show the resize veil. */
    fun showResizeVeil(tx: SurfaceControl.Transaction, taskBounds: Rect) {
        getOrCreateResizeVeil()
            .showVeil(
                t = tx,
                parent = taskSurface,
                taskBounds = taskBounds,
                taskInfo = taskInfo,
                fadeIn = false,
            )
    }

    /** Set new bounds for the resize veil */
    fun updateResizeVeil(newBounds: Rect) {
        resizeVeil?.updateResizeVeil(newBounds)
    }

    /** Set new bounds for the resize veil */
    fun updateResizeVeil(tx: SurfaceControl.Transaction, newBounds: Rect) {
        resizeVeil?.updateResizeVeil(tx, newBounds)
    }

    /** Fade the resize veil out. */
    fun hideResizeVeil() {
        resizeVeil?.hideVeil()
    }

    /** Cancels any active drag resize session. */
    fun cancelDrag() {
        dragResizeListener?.cancelDrag()
        (gestureInterceptor as? DesktopModeTouchEventListener)?.cancelDrag()
    }

    private fun disposeResizeVeil() {
        resizeVeil?.dispose()
        resizeVeil = null
    }

    /** Handles a interruption to a drag event. */
    fun handleDragInterrupted() {
        (captionController as? AppHandleController)?.handleDragInterrupted()
    }

    /**
     * Check if touch event occurred in caption when caption is unable to receive touch events (i.e.
     * when caption is behind the status bar).
     */
    fun checkTouchEventInCaption(e: MotionEvent): Boolean =
        (captionController as? AppHandleController)?.checkTouchEventInCaption(e) ?: false

    /** Checks if touch event occurred in caption's customizable region. */
    fun checkTouchEventInCustomizableRegion(e: MotionEvent): Boolean =
        captionController?.checkTouchEventInCustomizableRegion(e) ?: false

    /**
     * Request direct a11y focus on the maximize button. This is used after a maximize/restore to
     * ensure that focus always goes back to the button.
     */
    fun a11yFocusMaximizeButton() {
        when (captionController) {
            is AppHeaderController ->
                (captionController as AppHeaderController).a11yFocusMaximizeButton()
            is FullscreenHeaderController ->
                (captionController as FullscreenHeaderController).a11yFocusExitFullscreenButton()
        }
    }

    private fun createOpenByDefaultFirstRunPrompt() {
        if (isOpenByDefaultFirstRunPromptActive) return
        openByDefaultFirstRunPrompt =
            OpenByDefaultFirstRunPrompt(
                decorWindowContext,
                userContext,
                transitions,
                taskInfo,
                taskSurface,
                displayController,
                taskResourceLoader,
                surfaceControlTransactionSupplier,
                mainScope,
                object : DialogLifecycleListener {
                    override fun onDialogDismissed() {
                        openByDefaultFirstRunPrompt = null
                    }

                    override fun onDialogCreated() {
                        appToWebRepository.onFirstRunPromptShown(taskInfo)
                    }
                },
                { appToWebRepository.onFirstRunPromptAcked(taskInfo) },
                {
                    mainScope.launch {
                        val intent =
                            appToWebRepository.getAppToWebIntent(taskInfo, isBrowserApp = false)
                                ?: return@launch
                        windowDecorationActions.onSwitchToBrowser(taskInfo, intent)
                    }
                },
            )
    }

    private fun updateOpenByDefaultFirstRunPromptIfNeeded(
        configChanged: Boolean,
        targetTaskInfo: RunningTaskInfo,
    ) {
        if (configChanged && isOpenByDefaultFirstRunPromptActive) {
            // Config changed, so destroy the old dialog and create a new one.
            // The new one will inflate with the correct resources.
            openByDefaultFirstRunPrompt?.dismiss()
            createOpenByDefaultFirstRunPrompt()
        } else {
            // No config change, just relayout the existing dialog for size/position changes.
            openByDefaultFirstRunPrompt?.relayout(targetTaskInfo)
        }

        if (appToWebRepository.shouldShowFirstRunPrompt(targetTaskInfo)) {
            createOpenByDefaultFirstRunPrompt()
        }
    }

    /** Closes the window decoration. */
    override fun close() {
        openByDefaultFirstRunPrompt?.dismiss()
        taskResourceLoader.onWindowDecorClosed(taskInfo)
        closeDragResizeListener()
        disposeResizeVeil()
        exclusionRegionListener.onExclusionRegionDismissed(taskInfo.taskId)
        super.close()
    }

    override fun createCaptionController(
        captionType: CaptionController.CaptionType
    ): CaptionController<WindowDecorLinearLayout>? =
        when (captionType) {
            CaptionController.CaptionType.APP_HEADER -> {
                AppHeaderController(
                    taskInfo = taskInfo,
                    windowDecorViewHostSupplier = windowDecorViewHostSupplier,
                    userContext = userContext,
                    displayController = displayController,
                    taskResourceLoader = taskResourceLoader,
                    splitScreenController = splitScreenController,
                    desktopUserRepositories = desktopUserRepositories,
                    transitions = transitions,
                    taskSurface = taskSurface,
                    decorationSurface =
                        checkNotNull(decorationContainerSurface) {
                            "Expected non-null decoration container surface"
                        },
                    taskOrganizer = taskOrganizer,
                    mainHandler = handler,
                    mainDispatcher = mainDispatcher,
                    mainScope = mainScope,
                    mainScopeImmediate = mainImmediateScope,
                    bgScope = bgScope,
                    syncQueue = syncQueue,
                    rootTaskDisplayAreaOrganizer = rootTaskDisplayAreaOrganizer,
                    windowManagerWrapper = getOrCreateWindowManagerWrapper(),
                    multiInstanceHelper = multiInstanceHelper,
                    windowDecorCaptionRepository = windowDecorCaptionRepository,
                    desktopModeUiEventLogger = desktopModeUiEventLogger,
                    desktopState = desktopState,
                    windowDecorationActions = windowDecorationActions,
                    decorWindowContext = decorWindowContext,
                    gestureInterceptor = gestureInterceptor,
                    onLongClickListener = onLongClickListener,
                    onCaptionGenericMotionListener = onGenericMotionListener,
                    appToWebRepository = appToWebRepository,
                    focusTransitionObserver = focusTransitionObserver,
                    appHeaderViewHolderFactory = appHeaderViewHolderFactory,
                    decorThemeUtilFactory = decorThemeUtilFactory,
                    bubbleFeatureConfig = bubbleFeatureConfig,
                )
            }

            CaptionController.CaptionType.APP_HANDLE -> {
                AppHandleController(
                    taskInfo,
                    windowDecorViewHostSupplier,
                    userContext,
                    transitions,
                    displayController,
                    taskResourceLoader,
                    splitScreenController,
                    taskOrganizer,
                    taskSurface,
                    checkNotNull(decorationContainerSurface) {
                        "Expected non-null decoration container surface"
                    },
                    handler,
                    mainDispatcher,
                    mainScope,
                    mainImmediateScope,
                    bgScope,
                    getOrCreateWindowManagerWrapper(),
                    multiInstanceHelper,
                    windowDecorCaptionRepository,
                    desktopModeUiEventLogger,
                    desktopState,
                    windowDecorationActions,
                    decorWindowContext,
                    gestureInterceptor,
                    appToWebRepository,
                    recentsTransitionStateTracker,
                    focusTransitionObserver,
                    pinnedLayerController,
                    desktopTasksController,
                    { isStatusBarVisible },
                    lockTaskChangeListener,
                    { isKeyguardVisibleAndOccluded },
                    decorThemeUtilFactory,
                    bubbleFeatureConfig,
                )
            }

            CaptionController.CaptionType.APP_PINNED -> {
                AppPinnedController(
                    taskInfo,
                    windowDecorViewHostSupplier,
                    decorWindowContext,
                    displayController,
                    onTouchListener = gestureInterceptor,
                    onGenericMotionEventListener = onGenericMotionListener,
                    gestureInterceptor,
                    windowDecorationActions,
                    taskResourceLoader,
                    taskOrganizer,
                    mainScope,
                    mainImmediateScope,
                    bgScope,
                    decorThemeUtilFactory,
                )
            }

            CaptionController.CaptionType.FULLSCREEN_HEADER -> {
                FullscreenHeaderController(
                    taskInfo = taskInfo,
                    windowDecorViewHostSupplier = windowDecorViewHostSupplier,
                    userContext = userContext,
                    displayController = displayController,
                    taskResourceLoader = taskResourceLoader,
                    splitScreenController = splitScreenController,
                    desktopUserRepositories = desktopUserRepositories,
                    transitions = transitions,
                    taskSurface = taskSurface,
                    decorationSurface =
                        checkNotNull(decorationContainerSurface) {
                            "Expected non-null decoration container surface"
                        },
                    taskOrganizer = taskOrganizer,
                    mainHandler = handler,
                    mainDispatcher = mainDispatcher,
                    mainScope = mainScope,
                    mainScopeImmediate = mainImmediateScope,
                    bgScope = bgScope,
                    syncQueue = syncQueue,
                    rootTaskDisplayAreaOrganizer = rootTaskDisplayAreaOrganizer,
                    windowManagerWrapper = getOrCreateWindowManagerWrapper(),
                    multiInstanceHelper = multiInstanceHelper,
                    windowDecorCaptionRepository = windowDecorCaptionRepository,
                    desktopModeUiEventLogger = desktopModeUiEventLogger,
                    desktopState = desktopState,
                    windowDecorationActions = windowDecorationActions,
                    decorWindowContext = decorWindowContext,
                    gestureInterceptor = gestureInterceptor,
                    onLongClickListener = onLongClickListener,
                    onCaptionGenericMotionListener = onGenericMotionListener,
                    appToWebRepository = appToWebRepository,
                    focusTransitionObserver = focusTransitionObserver,
                    statusBarHoverPositionProvider = statusBarHoverPositionProvider,
                    isStatusBarVisible = { isStatusBarVisible },
                    onCaptionVisibilityChangedListener = {
                        relayout(taskInfo, hasGlobalFocus, exclusionRegion)
                    },
                    initialShowCaption = isTaskAndStatusBarHovered(taskInfo),
                    fullscreenHeaderViewHolderFactory = fullscreenHeaderViewHolderFactory,
                    decorThemeUtilFactory = decorThemeUtilFactory,
                    bubbleFeatureConfig = bubbleFeatureConfig,
                )
            }

            CaptionController.CaptionType.NO_CAPTION -> null
        }

    private fun calculateDefaultFullscreenHeaderVisibility(
        targetTaskInfo: RunningTaskInfo
    ): Boolean {
        return if (Flags.enableCustomHeaderInFullscreen()) {
            true
        } else {
            isTaskAndStatusBarHovered(targetTaskInfo)
        }
    }

    companion object {
        /**
         * Checks if the status bar is hovered at a specific coordinate for a given task. Uses
         * ShellTaskOrganizer cache to guarantee checking against the absolute freshest bounds
         * during transitions.
         */
        @JvmStatic
        fun isTaskAndStatusBarHovered(
            position: PointF?,
            taskInfo: RunningTaskInfo,
            displayController: DisplayController,
            taskOrganizer: ShellTaskOrganizer? = null,
        ): Boolean {
            if (!Flags.enablePositionAwareStatusBarHover()) {
                return position != null
            }
            if (position == null) return false

            // Query the latest live task info to prevent state synchronization delay during
            // transitions
            val latestTaskInfo =
                if (taskOrganizer != null) {
                    taskOrganizer.getRunningTaskInfo(taskInfo.taskId) ?: return false
                } else {
                    taskInfo
                }
            val taskBounds = latestTaskInfo.configuration.windowConfiguration.bounds

            val inHorizontalBounds = taskBounds.left <= position.x && position.x <= taskBounds.right

            // Calculate top padding (status bar height) to check if the task is adjacent to the top
            val displayInsetsState = displayController.getInsetsState(taskInfo.displayId)
            val systemBarInsets =
                displayInsetsState?.calculateInsets(
                    taskBounds,
                    taskBounds,
                    android.view.WindowInsets.Type.systemBars() and
                        android.view.WindowInsets.Type.captionBar().inv(),
                    false,
                )
            val topPadding = systemBarInsets?.top ?: 0
            val isAtTop = taskBounds.top <= topPadding

            return inHorizontalBounds && isAtTop
        }
    }
}
