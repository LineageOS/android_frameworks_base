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

package com.android.wm.shell.windowdecor.caption.apphandle

import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.content.pm.ActivityInfo.CONFIG_FONT_SCALE
import android.content.pm.ActivityInfo.CONFIG_LOCALE
import android.content.pm.ActivityInfo.CONFIG_UI_MODE
import android.graphics.Point
import android.graphics.PointF
import android.graphics.Rect
import android.os.Binder
import android.os.Handler
import android.os.Trace
import android.view.Display
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.View
import android.window.DesktopExperienceFlags
import android.window.TaskSnapshot
import android.window.WindowContainerTransaction
import com.android.app.tracing.traceSection
import com.android.internal.policy.SystemBarUtils
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.Flags
import com.android.wm.shell.R
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.apptoweb.AppToWebRepository
import com.android.wm.shell.apptoweb.DialogLifecycleListener
import com.android.wm.shell.apptoweb.OpenByDefaultDialog
import com.android.wm.shell.apptoweb.canShowAppLinks
import com.android.wm.shell.apptoweb.isBrowserApp
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.LockTaskChangeListener
import com.android.wm.shell.common.MultiInstanceHelper
import com.android.wm.shell.common.split.SplitScreenUtils
import com.android.wm.shell.desktopmode.CaptionState
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.WindowDecorCaptionRepository
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION
import com.android.wm.shell.recents.RecentsTransitionStateTracker
import com.android.wm.shell.shared.annotations.ShellBackgroundThread
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.annotations.ShellMainThreadImmediate
import com.android.wm.shell.shared.bubbles.BubbleFeatureConfig
import com.android.wm.shell.shared.bubbles.BubbleFlagHelper
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_BOTTOM_OR_RIGHT
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.transition.FocusTransitionObserver
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.DesktopHandleManageWindowsMenu
import com.android.wm.shell.windowdecor.HandleMenu
import com.android.wm.shell.windowdecor.HandleMenu.Companion.shouldShowChangeAspectRatioButton
import com.android.wm.shell.windowdecor.HandleMenu.Companion.shouldShowGameControlsButton
import com.android.wm.shell.windowdecor.HandleMenu.Companion.shouldShowRestartButton
import com.android.wm.shell.windowdecor.HandleMenu.HandleMenuFactory
import com.android.wm.shell.windowdecor.HandleMenuController
import com.android.wm.shell.windowdecor.ManageWindowsMenuController
import com.android.wm.shell.windowdecor.WindowDecorLinearLayout
import com.android.wm.shell.windowdecor.WindowDecoration2.RelayoutParams
import com.android.wm.shell.windowdecor.WindowDecorationActions
import com.android.wm.shell.windowdecor.WindowManagerWrapper
import com.android.wm.shell.windowdecor.caption.CaptionController
import com.android.wm.shell.windowdecor.caption.OccludingElement
import com.android.wm.shell.windowdecor.caption.WindowDecorationViewHolder
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandleIdentifier.AppHandleWindowingMode
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandleViewHolder.HandleData
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoader
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHost
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHostSupplier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.launch

/**
 * Controller for the app handle. Creates, updates, and removes the views of the caption and its
 * menus.
 */
class AppHandleController(
    taskInfo: RunningTaskInfo,
    windowDecorViewHostSupplier: WindowDecorViewHostSupplier<WindowDecorViewHost>,
    private val userContext: Context,
    private val transitions: Transitions,
    private val displayController: DisplayController,
    private val taskResourceLoader: WindowDecorTaskResourceLoader,
    private val splitScreenController: SplitScreenController,
    taskOrganizer: ShellTaskOrganizer,
    private val taskSurface: SurfaceControl,
    private val decorationSurface: SurfaceControl,
    @ShellMainThread private val mainHandler: Handler,
    @ShellMainThread private val mainDispatcher: MainCoroutineDispatcher,
    @ShellMainThread mainScope: CoroutineScope,
    @ShellMainThreadImmediate mainScopeImmediate: CoroutineScope,
    @ShellBackgroundThread bgScope: CoroutineScope,
    private val windowManagerWrapper: WindowManagerWrapper,
    private val multiInstanceHelper: MultiInstanceHelper,
    private val windowDecorHandleRepository: WindowDecorCaptionRepository,
    private val desktopModeUiEventLogger: DesktopModeUiEventLogger,
    private val desktopState: DesktopState,
    private val windowDecorationActions: WindowDecorationActions,
    private val decorWindowContext: Context,
    private val onCaptionTouchListener: View.OnTouchListener,
    private val appToWebRepository: AppToWebRepository,
    private val recentsTransitionStateTracker: RecentsTransitionStateTracker,
    private val focusTransitionObserver: FocusTransitionObserver,
    private val pinnedLayerController: PinnedLayerController?,
    private val desktopTasksController: DesktopTasksController,
    private val statusBarVisibilityFunction: () -> Boolean,
    private val lockTaskChangeListener: LockTaskChangeListener,
    private val keyguardVisibleAndOccludedFunction: () -> Boolean,
    private val decorThemeUtilFactory: DecorThemeUtil.Factory,
    private val bubbleFeatureConfig: BubbleFeatureConfig,
    private val handleMenuFactory: HandleMenuFactory = HandleMenuFactory,
    private val appHandleViewHolderFactory: AppHandleViewHolder.Factory =
        AppHandleViewHolder.Factory(),
    private val surfaceControlTransactionSupplier: () -> SurfaceControl.Transaction = {
        SurfaceControl.Transaction()
    },
) :
    CaptionController<WindowDecorLinearLayout>(
        taskInfo,
        windowDecorViewHostSupplier,
        taskOrganizer,
        bgScope,
        mainScope,
        mainScopeImmediate,
    ),
    HandleMenuController,
    ManageWindowsMenuController {

    override val captionType = CaptionType.APP_HANDLE
    private lateinit var viewHolder: AppHandleViewHolder

    var handleMenu: HandleMenu? = null
    private var openByDefaultDialog: OpenByDefaultDialog? = null
    private var manageWindowsMenu: DesktopHandleManageWindowsMenu? = null

    override val handleMenuController = this
    override val manageWindowsMenuController = this

    private var handleMenuCreationJob: Job? = null
    override val isHandleMenuActive: Boolean
        get() = handleMenu != null

    private val isOpenByDefaultDialogActive
        get() = openByDefaultDialog != null

    private val isRecentsTransitionRunning
        get() =
            recentsTransitionStateTracker
                .forDisplay(display.displayId)
                ?.isRecentsTransitionRunning() ?: false

    private val showInputLayer
        // Don't show the input layer while the task is not visible otherwise it will continue
        // stealing input from the status bar even when there isn't a handle bar underneath.
        get() = taskInfo.isVisibleRequested && isVisibleInRecentLayout()

    override fun relayout(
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
            name = "AppHandleController#relayout",
        ) {
            // Check for relevant configuration changes
            val oldConfig = this.taskInfo.configuration
            val newConfig = params.runningTaskInfo.configuration
            val diff = newConfig.diff(oldConfig)
            // Check for UI mode (dark/light), locale, or font scale changes
            val configChanged =
                (diff and (CONFIG_UI_MODE or CONFIG_LOCALE or CONFIG_FONT_SCALE)) != 0

            val captionLayout =
                super.relayout(
                    params = params,
                    parentContainer = parentContainer,
                    display = display,
                    decorWindowContext = decorWindowContext,
                    startT = startT,
                    finishT = finishT,
                    insetsOwner = insetsOwner,
                )

            handleMenu?.relayout(
                startT,
                taskInfo.configuration,
                captionLayout.captionX,
                captionLayout.captionY,
            )

            if (configChanged && isOpenByDefaultDialogActive) {
                // Config changed, so destroy the old dialog and create a new one.
                // The new one will inflate with the correct resources.
                openByDefaultDialog?.dismiss() // Triggers onDialogDismissed, setting it to null
                createOpenByDefaultDialog()
            } else {
                // No config change, just relayout the existing dialog for size/position changes.
                openByDefaultDialog?.relayout(taskInfo)
            }

            updateViewHolder()

            if (
                !params.hasGlobalFocus ||
                    (Flags.hideAppHandleInSplitPortrait() && !captionLayout.isCaptionVisible)
            ) {
                closeHandleMenu()
                closeManageWindowsMenu()
            }

            notifyCaptionStateChanged()
            return captionLayout
        }

    private fun notifyNoCaption() {
        windowDecorHandleRepository.notifyCaptionChanged(CaptionState.NoCaption(taskInfo.taskId))
    }

    private fun notifyCaptionStateChanged() {
        val captionLayoutResult = captionLayoutResult ?: return
        if (!isVisibleInRecentLayout()) {
            notifyNoCaption()
            return
        }
        val captionState =
            CaptionState.AppHandle(
                runningTaskInfo = taskInfo,
                isHandleMenuExpanded = isHandleMenuActive,
                globalAppHandleTouchBounds = getCurrentAppHandleTouchBounds(captionLayoutResult),
                globalAppHandleBounds = getCurrentAppHandleBounds(captionLayoutResult),
                appHandleIdentifier = getAppHandleIdentifier(captionLayoutResult),
                isFocused = hasGlobalFocus,
            )
        windowDecorHandleRepository.notifyCaptionChanged(captionState)
    }

    /** Updates app handle position and notifies [AppHandleNotifier] of any changes. */
    private fun getAppHandleIdentifier(
        captionLayoutResult: CaptionRelayoutResult
    ): AppHandleIdentifier =
        AppHandleIdentifier(
            getCurrentAppHandleTouchBounds(captionLayoutResult),
            taskInfo.displayId,
            taskInfo.taskId,
            getAppHandleIdentifierWindowingMode(),
        )

    /** Returns the windowing mode of the App Handle. */
    private fun getAppHandleIdentifierWindowingMode(): AppHandleWindowingMode =
        if (
            BubbleFlagHelper.enableBubbleToFullscreen() &&
                !desktopState.isDesktopModeSupportedOnDisplay(display)
        ) {
            AppHandleWindowingMode.APP_HANDLE_WINDOWING_MODE_BUBBLE
        } else if (splitScreenController.isTaskInSplitScreen(taskInfo.taskId)) {
            AppHandleWindowingMode.APP_HANDLE_WINDOWING_MODE_SPLIT_SCREEN
        } else {
            AppHandleWindowingMode.APP_HANDLE_WINDOWING_MODE_FULLSCREEN
        }

    /** Returns the current touch bounds relative to the parent task. */
    private fun getCurrentAppHandleTouchBounds(captionLayoutResult: CaptionRelayoutResult): Rect {
        val bounds =
            Rect(
                captionLayoutResult.captionX,
                captionLayoutResult.captionY,
                captionLayoutResult.captionX + captionLayoutResult.captionWidth,
                captionLayoutResult.captionY + captionLayoutResult.captionHeight,
            )

        if (
            splitScreenController.getSplitPosition(taskInfo.taskId) ==
                SPLIT_POSITION_BOTTOM_OR_RIGHT
        ) {
            if (splitScreenController.isLeftRightSplit) {
                // If this is the right split task, add left stage's width.
                val rightStageBounds =
                    Rect().also { splitScreenController.getStageBounds(Rect(), it) }
                bounds.offset(rightStageBounds.left, /* dy= */ 0)
            } else {
                val bottomStageBounds =
                    Rect().also { splitScreenController.getRefStageBounds(Rect(), it) }
                bounds.offset(/* dx= */ 0, bottomStageBounds.top)
            }
        }
        return bounds
    }

    /** Returns the current view visual bounds relative to the parent task. */
    private fun getCurrentAppHandleBounds(captionLayoutResult: CaptionRelayoutResult): Rect {
        val appHandleBounds = getCurrentAppHandleTouchBounds(captionLayoutResult)
        val appHandleHeight = appHandleBounds.height()
        val pillHeight =
            decorWindowContext.resources.getDimensionPixelSize(R.dimen.app_handle_height)
        val bounds =
            Rect(
                appHandleBounds.left,
                appHandleBounds.top + (appHandleHeight - pillHeight) / 2,
                appHandleBounds.right,
                appHandleBounds.bottom - (appHandleHeight - pillHeight) / 2,
            )
        return bounds
    }

    /**
     * Dispose of the view used to forward inputs in status bar region. Intended to be used any time
     * handle is no longer visible.
     */
    private fun disposeStatusBarInputLayer() {
        viewHolder.disposeStatusBarInputLayer()
    }

    /** Gets the global coordinates of the app handle's position. */
    private fun getHandlePosition(captionLayoutResult: CaptionRelayoutResult): Point {
        val position = Point(captionLayoutResult.captionX, captionLayoutResult.captionY)
        if (
            splitScreenController.getSplitPosition(taskInfo.taskId) ==
                SPLIT_POSITION_BOTTOM_OR_RIGHT
        ) {
            if (splitScreenController.isLeftRightSplit) {
                // If this is the right split task, add left stage's width.
                val leftStageBounds = Rect()
                splitScreenController.getStageBounds(leftStageBounds, Rect())
                position.x += leftStageBounds.width()
            } else {
                val bottomStageBounds = Rect()
                splitScreenController.getRefStageBounds(Rect(), bottomStageBounds)
                position.y += bottomStageBounds.top
            }
        }
        return position
    }

    /** Update the view holder for app handle. */
    override fun updateViewHolder(
        useFocusedStyle: Boolean,
        animatingTaskResizeOrReposition: Boolean,
    ) =
        traceSection("AppHandleController#updateViewHolder") {
            val captionLayoutResult =
                requireNotNull(captionLayoutResult) {
                    "Attempted to update view holder when captionLayoutResult is null"
                }
            viewHolder.bindData(
                HandleData(
                    taskInfo,
                    getHandlePosition(captionLayoutResult),
                    captionLayoutResult.captionWidth,
                    captionLayoutResult.captionHeight,
                    showInputLayer,
                    isVisibleInRecentLayout(),
                )
            )
        }

    private fun createOpenByDefaultDialog() {
        if (isOpenByDefaultDialogActive) return
        openByDefaultDialog =
            OpenByDefaultDialog(
                decorWindowContext,
                userContext,
                transitions,
                taskInfo,
                taskSurface,
                displayController,
                taskResourceLoader,
                surfaceControlTransactionSupplier,
                mainControllerScope,
                object : DialogLifecycleListener {
                    override fun onDialogDismissed() {
                        openByDefaultDialog = null
                    }
                },
                desktopModeUiEventLogger,
            )
    }

    override fun shouldShowCaption(): Boolean {
        if (isTaskLockedOrHidden() || shouldHideInSplitPortrait()) {
            return false
        }

        val isStatusBarVisible = statusBarVisibilityFunction()
        if (splitScreenController.isTaskInAppHandleImmersiveSplitScreen(taskInfo.taskId)) {
            val isDividerMoving = splitScreenController.isDividerMoving
            return !isStatusBarVisible && !isDividerMoving
        }

        return isStatusBarVisible
    }

    private fun isTaskLockedOrHidden(): Boolean =
        !DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue &&
            (lockTaskChangeListener.isTaskLocked ||
                keyguardVisibleAndOccludedFunction() ||
                !taskInfo.isVisible)

    private fun shouldHideInSplitPortrait(): Boolean {
        val displayConfig =
            displayController.getDisplayContext(taskInfo.displayId)?.resources?.configuration
        return SplitScreenUtils.shouldHideAppHandleInSplitPortrait(
            splitScreenController,
            taskInfo.taskId,
            displayConfig,
            userContext.resources,
        )
    }

    override fun shouldExcludeCaptionFromTaskSnapshot(): Boolean = true

    /** Updates app info and creates and displays handle menu window. */
    override fun createHandleMenu(minimumInstancesFound: Boolean) {
        if (isHandleMenuActive || handleMenuCreationJob?.isActive == true) return

        // Only enable app App-to-Web if desktop state is supported on the display
        val isAppToWebEnabled = desktopState.isDesktopModeSupportedOnDisplay(taskInfo.displayId)
        handleMenuCreationJob = mainControllerScopeImmediate.launch {
            val appToWebData =
                if (isAppToWebEnabled) {
                    val isBrowserApp = isBrowserApp()
                    HandleMenu.AppToWebData(
                        isBrowserApp = isBrowserApp,
                        openInAppOrBrowserIntent =
                            if (canShowAppLinks(display, desktopState)) {
                                appToWebRepository.getAppToWebIntent(taskInfo, isBrowserApp)
                            } else {
                                // Skip request for assist content as it is only used for links,
                                // which are not supported
                                null
                            },
                    )
                } else {
                    // Pass null App-to-web state if feature is disabled
                    null
                }
            createHandleMenu(appToWebData, minimumInstancesFound)
        }
    }

    /** Creates and shows the handle menu. */
    private fun createHandleMenu(
        appToWebData: HandleMenu.AppToWebData?,
        minimumInstancesFound: Boolean,
    ) {
        val captionLayoutResult =
            requireNotNull(captionLayoutResult) {
                "Attempted to create handle menu when captionLayoutResult is null"
            }
        val supportsMultiInstance =
            multiInstanceHelper.supportsMultiInstanceSplit(taskInfo.baseActivity, taskInfo.userId)
        val supportDesktopWindowing: Boolean =
            desktopState.isDesktopModeSupportedOnDisplay(taskInfo.displayId)
        val shouldShowNewWindowButton = supportsMultiInstance && supportDesktopWindowing
        val shouldShowManageWindowsButton = shouldShowNewWindowButton && minimumInstancesFound
        val shouldShowChangeAspectRatioButton = shouldShowChangeAspectRatioButton(taskInfo)
        val shouldShowGameControlsButton = shouldShowGameControlsButton(userContext, taskInfo)
        val shouldShowRestartButton = shouldShowRestartButton(taskInfo)
        viewHolder.onHandleMenuOpened()
        handleMenu =
            handleMenuFactory
                .create(
                    mainDispatcher = mainDispatcher,
                    mainScope = mainControllerScope,
                    context = decorWindowContext,
                    taskInfo = taskInfo,
                    parentSurface = decorationSurface,
                    display = display,
                    windowManagerWrapper = windowManagerWrapper,
                    windowDecorationActions = windowDecorationActions,
                    taskResourceLoader = taskResourceLoader,
                    // TODO(b/409648813): Have handle menus use [CaptionType]
                    layoutResId = R.layout.desktop_mode_app_handle,
                    splitScreenController = splitScreenController,
                    shouldShowAppPill = true,
                    shouldShowWindowingPill = desktopState.canEnterDesktopModeOrShowAppHandle,
                    shouldShowNewWindowButton = shouldShowNewWindowButton,
                    shouldShowManageWindowsButton = shouldShowManageWindowsButton,
                    shouldShowChangeAspectRatioButton = shouldShowChangeAspectRatioButton,
                    shouldShowGameControlsButton = shouldShowGameControlsButton,
                    shouldShowDesktopModeButton =
                        desktopState.isDesktopModeSupportedOnDisplay(display),
                    shouldShowRestartButton = shouldShowRestartButton,
                    shouldOffsetMenuBelowCaption = false,
                    appToWebData = appToWebData,
                    desktopModeUiEventLogger = desktopModeUiEventLogger,
                    captionView = viewHolder.captionHandle,
                    captionWidth = captionLayoutResult.captionWidth,
                    captionHeight = captionLayoutResult.captionHeight,
                    captionX = captionLayoutResult.captionX,
                    captionY = captionLayoutResult.captionY,
                    decorThemeUtilFactory = decorThemeUtilFactory,
                    bubbleFeatureConfig = bubbleFeatureConfig,
                )
                .apply {
                    show(
                        openInAppOrBrowserClickListener = { intent ->
                            windowDecorationActions.onOpenInBrowser(taskInfo.taskId, intent)
                            appToWebRepository.onCapturedLinkUsed(taskInfo.taskId)
                            windowDecorHandleRepository.onAppToWebUsage()
                        },
                        onOpenByDefaultClickListener = { createOpenByDefaultDialog() },
                        onCloseMenuClickListener = { closeHandleMenu() },
                        onOutsideTouchListener = { _, _ -> closeHandleMenu() },
                        onHandleMenuClicked = { closeHandleMenu() },
                        forceShowSystemBars =
                            !splitScreenController.isTaskInAppHandleImmersiveSplitScreen(
                                taskInfo.taskId
                            ),
                    )
                }
        notifyCaptionStateChanged()
    }

    /** Close the handle menu window. */
    private fun closeHandleMenu() {
        if (!isHandleMenuActive) return
        viewHolder.onHandleMenuClosed()
        handleMenu?.close()
        handleMenu = null
        notifyCaptionStateChanged()
    }

    /** Checks if a [MotionEvent] occurs in caption. */
    fun checkTouchEventInCaption(ev: MotionEvent): Boolean {
        val captionLayoutResult =
            captionLayoutResult
                ?: run {
                    ProtoLog.e(
                        WM_SHELL_WINDOW_DECORATION,
                        "%s: Unexpected call: checkTouchEventInCaption called before initialization",
                        TAG,
                    )
                    return false
                }
        val inputPoint = offsetCaptionLocation(ev)
        return inputPoint.x >= captionLayoutResult.captionX &&
            inputPoint.x <= captionLayoutResult.captionX + captionLayoutResult.captionWidth &&
            inputPoint.y >= 0 &&
            inputPoint.y <= captionLayoutResult.captionHeight
    }

    /** Offset the coordinates of a [MotionEvent] to be in the same coordinate space as caption. */
    private fun offsetCaptionLocation(ev: MotionEvent): PointF {
        val result = PointF(ev.x, ev.y)
        val taskInfo = taskOrganizer.getRunningTaskInfo(taskInfo.taskId) ?: return result
        val positionInParent = taskInfo.positionInParent
        result.offset(-positionInParent.x.toFloat(), -positionInParent.y.toFloat())
        return result
    }

    /**
     * Indicates that an app handle drag has been interrupted, this can happen e.g. if we receive an
     * unknown transition during the drag-to-desktop transition.
     */
    fun handleDragInterrupted() {
        viewHolder.setHandleHovered(false)
        viewHolder.setHandlePressed(false)
    }

    private fun isBrowserApp(): Boolean =
        taskInfo.baseActivity?.let { isBrowserApp(userContext, it.packageName, userContext.userId) }
            ?: false

    override fun createCaptionView(): WindowDecorationViewHolder<HandleData> {
        val appHandleViewHolder =
            appHandleViewHolderFactory.create(
                // View holder should inflate the caption's root view
                rootView = null,
                context = decorWindowContext,
                windowDecorationActions = windowDecorationActions,
                onCaptionTouchListener = onCaptionTouchListener,
                windowManagerWrapper = windowManagerWrapper,
                handler = mainHandler,
                desktopModeUiEventLogger = desktopModeUiEventLogger,
                decorThemeUtilFactory = decorThemeUtilFactory,
                shouldDisableHandleInput = { isRecentsTransitionRunning },
            )
        viewHolder = appHandleViewHolder
        mainControllerScopeImmediate.launch {
            taskResourceLoader.getAppName(taskInfo) { name -> setCaptionAppName(name) }
        }
        return appHandleViewHolder
    }

    /** Creates and shows the manage windows menu. */
    override fun createManageWindowsMenu(snapshotList: ArrayList<Pair<Int, TaskSnapshot>>) {
        val captionLayoutResult =
            requireNotNull(captionLayoutResult) {
                "Attempted to create manage windows menu when captionLayoutResult is null"
            }
        manageWindowsMenu =
            DesktopHandleManageWindowsMenu(
                callerTaskInfo = taskInfo,
                splitScreenController = splitScreenController,
                captionX = captionLayoutResult.captionX,
                captionWidth = captionLayoutResult.captionWidth,
                windowManagerWrapper = windowManagerWrapper,
                desktopState = desktopState,
                context = decorWindowContext,
                snapshotList = snapshotList,
                onIconClickListener = { requestedTaskId ->
                    closeManageWindowsMenu()
                    windowDecorationActions.onOpenInstance(taskInfo, requestedTaskId)
                },
                onCloseContainerRequested = { closeManageWindowsMenu() },
                onCloseInstanceListener = { requestedTaskId ->
                    windowDecorationActions.onClose(requestedTaskId)
                },
                decorThemeUtilFactory = decorThemeUtilFactory,
            )
    }

    private fun closeManageWindowsMenu() {
        manageWindowsMenu?.animateClose()
        manageWindowsMenu = null
    }

    override fun getCaptionHeight(): Int =
        SystemBarUtils.getStatusBarHeight(decorWindowContext.resources, display.cutout)

    override fun getCaptionWidth(): Int =
        decorWindowContext.resources.getDimensionPixelSize(
            R.dimen.desktop_mode_fullscreen_decor_caption_width
        )

    override val occludingElements: List<OccludingElement> = emptyList()

    override fun close(wct: WindowContainerTransaction, t: SurfaceControl.Transaction): Boolean {
        closeHandleMenu()
        closeManageWindowsMenu()
        disposeStatusBarInputLayer()
        viewHolder.close()
        notifyNoCaption()
        return super.close(wct, t)
    }

    companion object {
        private const val TAG = "AppHandleController"
    }
}
