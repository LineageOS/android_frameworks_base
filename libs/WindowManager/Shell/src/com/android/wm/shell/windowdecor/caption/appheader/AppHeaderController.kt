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

package com.android.wm.shell.windowdecor.caption.appheader

import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.graphics.Point
import android.graphics.Rect
import android.os.Binder
import android.os.Handler
import android.os.Trace
import android.view.Display
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.View
import android.view.View.OnLongClickListener
import android.view.WindowInsets
import android.window.TaskSnapshot
import android.window.WindowContainerTransaction
import com.android.app.tracing.traceSection
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.apptoweb.AppToWebRepository
import com.android.wm.shell.apptoweb.DialogLifecycleListener
import com.android.wm.shell.apptoweb.OpenByDefaultDialog
import com.android.wm.shell.apptoweb.canShowAppLinks
import com.android.wm.shell.apptoweb.isBrowserApp
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.MultiInstanceHelper
import com.android.wm.shell.common.SyncTransactionQueue
import com.android.wm.shell.desktopmode.CaptionState
import com.android.wm.shell.desktopmode.CaptionState.AppHeader
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.WindowDecorCaptionRepository
import com.android.wm.shell.desktopmode.isTaskMaximized
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION
import com.android.wm.shell.shared.FocusTransitionListener
import com.android.wm.shell.shared.annotations.ShellBackgroundThread
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.annotations.ShellMainThreadImmediate
import com.android.wm.shell.shared.bubbles.BubbleFeatureConfig
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.transition.FocusTransitionObserver
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.DefaultLayoutMenuFactory
import com.android.wm.shell.windowdecor.DesktopHeaderManageWindowsMenu
import com.android.wm.shell.windowdecor.HandleMenu
import com.android.wm.shell.windowdecor.HandleMenu.Companion.shouldShowChangeAspectRatioButton
import com.android.wm.shell.windowdecor.HandleMenu.Companion.shouldShowGameControlsButton
import com.android.wm.shell.windowdecor.HandleMenu.Companion.shouldShowRestartButton
import com.android.wm.shell.windowdecor.HandleMenu.HandleMenuFactory
import com.android.wm.shell.windowdecor.HandleMenuController
import com.android.wm.shell.windowdecor.LayoutMenu
import com.android.wm.shell.windowdecor.LayoutMenuController
import com.android.wm.shell.windowdecor.LayoutMenuFactory
import com.android.wm.shell.windowdecor.ManageWindowsMenuController
import com.android.wm.shell.windowdecor.WindowDecorLinearLayout
import com.android.wm.shell.windowdecor.WindowDecoration2.RelayoutParams
import com.android.wm.shell.windowdecor.WindowDecorationActions
import com.android.wm.shell.windowdecor.WindowManagerWrapper
import com.android.wm.shell.windowdecor.caption.CaptionController
import com.android.wm.shell.windowdecor.caption.OccludingElement
import com.android.wm.shell.windowdecor.caption.WindowDecorationViewHolder
import com.android.wm.shell.windowdecor.caption.appheader.AppHeaderViewHolder.HeaderData
import com.android.wm.shell.windowdecor.caption.util.DefaultHeaderDimensions
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoader
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHost
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHostSupplier
import com.android.wm.shell.windowdecor.extension.isDragResizable
import com.android.wm.shell.windowdecor.extension.requestingImmersive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.launch

/**
 * Controller for the app header. Creates, updates, and removes the views of the caption and its
 * menus.
 */
class AppHeaderController(
    taskInfo: RunningTaskInfo,
    windowDecorViewHostSupplier: WindowDecorViewHostSupplier<WindowDecorViewHost>,
    private val userContext: Context,
    private val displayController: DisplayController,
    private val taskResourceLoader: WindowDecorTaskResourceLoader,
    private val splitScreenController: SplitScreenController,
    private val desktopUserRepositories: DesktopUserRepositories,
    private val transitions: Transitions,
    private val taskSurface: SurfaceControl,
    private val decorationSurface: SurfaceControl,
    taskOrganizer: ShellTaskOrganizer,
    @ShellMainThread private val mainHandler: Handler,
    @ShellMainThread private val mainDispatcher: MainCoroutineDispatcher,
    @ShellMainThread mainScope: CoroutineScope,
    @ShellMainThreadImmediate mainScopeImmediate: CoroutineScope,
    @ShellBackgroundThread bgScope: CoroutineScope,
    private val syncQueue: SyncTransactionQueue,
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    private val windowManagerWrapper: WindowManagerWrapper,
    private val multiInstanceHelper: MultiInstanceHelper,
    private val windowDecorCaptionRepository: WindowDecorCaptionRepository,
    private val desktopModeUiEventLogger: DesktopModeUiEventLogger,
    private val desktopState: DesktopState,
    private val windowDecorationActions: WindowDecorationActions,
    private val decorWindowContext: Context,
    private val gestureInterceptor: WindowDecorLinearLayout.GestureInterceptor,
    private val onLongClickListener: OnLongClickListener,
    private val onCaptionGenericMotionListener: View.OnGenericMotionListener,
    private val appToWebRepository: AppToWebRepository,
    private val focusTransitionObserver: FocusTransitionObserver,
    private val layoutMenuFactory: LayoutMenuFactory = DefaultLayoutMenuFactory,
    private val handleMenuFactory: HandleMenuFactory = HandleMenuFactory,
    private val appHeaderViewHolderFactory: AppHeaderViewHolder.Factory =
        AppHeaderViewHolder.DefaultFactory(),
    private val surfaceControlBuilderSupplier: () -> SurfaceControl.Builder = {
        SurfaceControl.Builder()
    },
    private val surfaceControlTransactionSupplier: () -> SurfaceControl.Transaction = {
        SurfaceControl.Transaction()
    },
    private val decorThemeUtilFactory: DecorThemeUtil.Factory,
    private val bubbleFeatureConfig: BubbleFeatureConfig,
) :
    CaptionController<WindowDecorLinearLayout>(
        taskInfo,
        windowDecorViewHostSupplier,
        taskOrganizer,
        bgScope,
        mainScope,
        mainScopeImmediate,
    ),
    LayoutMenuController,
    HandleMenuController,
    ManageWindowsMenuController {

    override val captionType = CaptionType.APP_HEADER

    private lateinit var viewHolder: AppHeaderViewHolder

    private var handleMenu: HandleMenu? = null
    private var openByDefaultDialog: OpenByDefaultDialog? = null
    private var layoutMenu: LayoutMenu? = null
    private var manageWindowsMenu: DesktopHeaderManageWindowsMenu? = null
    private var focusButtonOnLayoutMenuClose = false

    override val layoutMenuController = this
    override val handleMenuController = this
    override val manageWindowsMenuController = this

    override val isLayoutMenuActive: Boolean
        get() = layoutMenu != null

    private var handleMenuCreationJob: Job? = null
    override val isHandleMenuActive: Boolean
        get() = handleMenu != null

    private val isOpenByDefaultDialogActive
        get() = openByDefaultDialog != null

    private val inFullImmersive
        get() =
            desktopUserRepositories
                .getProfile(taskInfo.userId)
                .isTaskInFullImmersiveState(taskInfo.taskId)

    private val taskPositionInParent
        get() = taskInfo.positionInParent

    private val closeLayoutMenuRunnable = Runnable { closeLayoutMenu() }
    private val dimensions = DefaultHeaderDimensions(decorWindowContext.resources)

    private var isLayoutMenuHovered = false
    private var isAppHeaderMaximizeButtonHovered = false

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
            name = "AppHeaderController#relayout",
        ) {
            var isTaskFocused: Boolean
            if (FocusTransitionListener.isDisplayLocalIsFocusedMigrationEnabled()) {
                isTaskFocused = focusTransitionObserver.isFocusedOnDisplay(taskInfo)
            } else {
                isTaskFocused = taskInfo.isFocused
            }

            // If we get a relayout call while hovering over maximize button in the app header but
            // the task has lost focus, explicitly cancel the hover (since we don't get a HOVER_EXIT
            // signal in this case).
            if (!isTaskFocused && isAppHeaderMaximizeButtonHovered) {
                setHeaderMaximizeButtonHovered(hovered = false)
                onLayoutButtonHoverExit()
            }

            if (hasGlobalFocus && !params.hasGlobalFocus) {
                closeHandleMenu()
                closeManageWindowsMenu()
                closeLayoutMenu()
            }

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
                // Add top padding to the caption Y so that the menu is shown over what is the
                // actual contents of the caption, ignoring padding. This is currently relevant
                // to the Header in desktop immersive.
                captionLayout.captionY + captionLayout.captionTopPadding,
            )

            updateLayoutMenu(startT)
            updateViewHolder(useFocusedStyle = params.latchedGlobalFocusDuringRecents)

            notifyCaptionStateChanged()
            return captionLayout
        }

    override fun shouldExcludeCaptionFromTaskSnapshot(): Boolean {
        // Keep the caption visible in the snapshot. This is critical for recents/quick-switch
        // animations where we want the app header to remain visible at all times. In Overview, the
        // header is occluded by the "Exploded View" launcher-drawn header, so it doesn't matter if
        // the real header remains visible behind it. See b/521311261.
        return false
    }

    override fun getCaptionTopPadding(): Int {
        if (!inFullImmersive) {
            return 0
        }
        val displayInsetsState = displayController.getInsetsState(taskInfo.displayId)
        val taskBounds = taskInfo.configuration.windowConfiguration.bounds
        val systemBarInsets =
            displayInsetsState.calculateInsets(
                /* frame= */ taskBounds,
                /* hostBounds= */ taskBounds,
                /* types= */ WindowInsets.Type.systemBars() and
                    WindowInsets.Type.captionBar().inv(),
                /* ignoreVisibility= */ false,
            )
        return systemBarInsets.top
    }

    private fun notifyCaptionStateChanged() {
        val captionLayoutResult = captionLayoutResult ?: return
        if (!isVisibleInRecentLayout() || !hasGlobalFocus) {
            notifyNoCaption()
            return
        }
        viewHolder.runOnAppChipGlobalLayout { notifyAppHeaderStateChanged() }
    }

    private fun notifyNoCaption() {
        windowDecorCaptionRepository.notifyCaptionChanged(CaptionState.NoCaption(taskInfo.taskId))
    }

    private fun notifyAppHeaderStateChanged() {
        val appChipPositionInWindow = viewHolder.getAppChipLocationInWindow()
        val taskBounds = taskInfo.configuration.windowConfiguration.bounds
        val appChipGlobalPosition =
            Rect(
                taskBounds.left + appChipPositionInWindow.left,
                taskBounds.top + appChipPositionInWindow.top,
                taskBounds.left + appChipPositionInWindow.right,
                taskBounds.top + appChipPositionInWindow.bottom,
            )
        val captionState =
            AppHeader(
                runningTaskInfo = taskInfo,
                isHeaderMenuExpanded = isHandleMenuActive,
                globalAppChipBounds = appChipGlobalPosition,
                isFocused = hasGlobalFocus,
            )

        windowDecorCaptionRepository.notifyCaptionChanged(captionState)
    }

    private fun updateLayoutMenu(startT: SurfaceControl.Transaction) {
        if (!taskInfo.isDragResizable(inFullImmersive) || !isLayoutMenuActive) return
        if (!taskInfo.isVisible()) {
            closeLayoutMenu()
        } else {
            layoutMenu?.positionMenu(startT)
        }
    }

    private fun calculateLayoutMenuPosition(menuWidth: Int, menuHeight: Int): Point {
        val position = Point()
        val displayLayout =
            displayController.getDisplayLayout(taskInfo.displayId) ?: return position

        val displayWidth = displayLayout.width()
        val displayHeight = displayLayout.height()
        val captionHeight = getCaptionHeight()

        val maximizeButtonLocation = viewHolder.getMaximizeButtonPosition()

        var menuLeft =
            taskPositionInParent.x + maximizeButtonLocation[0] -
                (menuWidth - viewHolder.maximizeButtonWidth) / 2
        var menuTop = taskPositionInParent.y + captionHeight
        val menuRight = menuLeft + menuWidth
        val menuBottom = menuTop + menuHeight

        // If the menu is out of screen bounds, shift it as needed
        if (menuLeft < 0) {
            menuLeft = 0
        } else if (menuRight > displayWidth) {
            menuLeft = (displayWidth - menuWidth)
        }
        if (menuBottom > displayHeight) {
            menuTop = (displayHeight - menuHeight)
        }

        return Point(menuLeft, menuTop)
    }

    /** Create and display layout menu window */
    override fun createLayoutMenu() {
        if (isLayoutMenuActive) return
        val shouldFocus = viewHolder.isMaximizeButtonFocused
        focusButtonOnLayoutMenuClose = shouldFocus
        desktopModeUiEventLogger.log(
            taskInfo,
            DesktopUiEventEnum.DESKTOP_WINDOW_MAXIMIZE_BUTTON_REVEAL_MENU,
        )
        layoutMenu =
            layoutMenuFactory
                .create(
                    syncQueue = syncQueue,
                    rootTdaOrganizer = rootTaskDisplayAreaOrganizer,
                    displayController = displayController,
                    windowDecorationActions = windowDecorationActions,
                    taskInfo = taskInfo,
                    decorWindowContext = decorWindowContext,
                    positionSupplier = { width, height ->
                        calculateLayoutMenuPosition(width, height)
                    },
                    transactionSupplier = surfaceControlTransactionSupplier,
                    desktopModeUiEventLogger = desktopModeUiEventLogger,
                    splitScreenController = splitScreenController,
                    decorThemeUtilFactory = decorThemeUtilFactory,
                    bubbleFeatureConfig = bubbleFeatureConfig,
                )
                .apply {
                    show(
                        isTaskInImmersiveMode = inFullImmersive,
                        showImmersiveOption = taskInfo.requestingImmersive,
                        showSnapOptions = taskInfo.isResizeable,
                        onHoverListener = { hovered: Boolean ->
                            isLayoutMenuHovered = hovered
                            onLayoutButtonHoverStateChanged()
                        },
                        onOutsideTouchListener = { closeLayoutMenu() },
                        onLayoutMenuClickedListener = { closeLayoutMenu() },
                    )
                }
        if (shouldFocus) {
            layoutMenu?.requestWindowFocus()
        }
    }

    /** Set whether the header's maximize button is hovered. */
    override fun setHeaderMaximizeButtonHovered(hovered: Boolean) {
        isAppHeaderMaximizeButtonHovered = hovered
        onLayoutButtonHoverStateChanged()
    }

    /**
     * Called when either one of the maximize button in the header or the layout menu has changed
     * its hover state.
     */
    override fun onLayoutButtonHoverStateChanged() {
        if (!isLayoutMenuHovered && !isAppHeaderMaximizeButtonHovered) {
            // Neither is hovered, close the menu.
            if (isLayoutMenuActive) {
                mainHandler.postDelayed(closeLayoutMenuRunnable, CLOSE_LAYOUT_MENU_DELAY_MS)
            }
            return
        }
        // At least one of the two is hovered, cancel the close if needed.
        mainHandler.removeCallbacks(closeLayoutMenuRunnable)
    }

    /** Close the layout menu window if open. */
    override fun closeLayoutMenu() {
        layoutMenu?.close {
            // Request the accessibility service to refocus on the maximize button after closing
            // the menu.
            a11yFocusMaximizeButton()
            if (focusButtonOnLayoutMenuClose) {
                viewHolder.focusMaximizeButton()
            }
        }
        layoutMenu = null
    }

    /** Request direct a11y focus on the maximize button */
    fun a11yFocusMaximizeButton() = viewHolder.requestAccessibilityFocus()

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

    private fun canOpenLayoutMenu(animatingTaskResizeOrReposition: Boolean): Boolean {
        val inImmersiveAndRequesting = inFullImmersive && taskInfo.requestingImmersive
        return !animatingTaskResizeOrReposition && !inImmersiveAndRequesting
    }

    /**
     * Called when there is a [MotionEvent.ACTION_HOVER_EXIT] on the maximize window button.
     *
     * TODO(b/409648813): Move all hover logic to view holder
     */
    override fun onLayoutButtonHoverExit() {
        viewHolder.onMaximizeWindowHoverExit()
    }

    /**
     * Called when there is a [MotionEvent.ACTION_HOVER_ENTER] on the maximize window button.
     *
     * TODO(b/409648813): Move all hover logic to view holder
     */
    override fun onLayoutButtonHoverEnter() {
        viewHolder.onMaximizeWindowHoverEnter()
    }

    /** Updates app info and creates and displays handle menu window. */
    override fun createHandleMenu(minimumInstancesFound: Boolean) {
        if (isHandleMenuActive || handleMenuCreationJob?.isActive == true) return
        handleMenuCreationJob = mainControllerScopeImmediate.launch {
            val isBrowserApp = isBrowserApp()
            val appToWebIntent =
                if (canShowAppLinks(display, desktopState)) {
                    appToWebRepository.getAppToWebIntent(taskInfo, isBrowserApp)
                } else {
                    // Skip request for assist content as it is only used for links, which are
                    // not supported
                    null
                }
            createHandleMenu(
                appToWebData = HandleMenu.AppToWebData(isBrowserApp, appToWebIntent),
                minimumInstancesFound = minimumInstancesFound,
            )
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
        val shouldShowManageWindowsButton = supportsMultiInstance && minimumInstancesFound
        val shouldShowChangeAspectRatioButton = shouldShowChangeAspectRatioButton(taskInfo)
        val shouldShowGameControlsButton =
            shouldShowGameControlsButton(decorWindowContext, taskInfo)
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
                    layoutResId = R.layout.desktop_mode_app_header,
                    splitScreenController = splitScreenController,
                    shouldShowAppPill = !Flags.enableHandleMenuBelowHeader(),
                    shouldShowWindowingPill =
                        !Flags.enableConsolidatedWindowOptions() &&
                            desktopState.canEnterDesktopModeOrShowAppHandle,
                    shouldShowNewWindowButton = supportsMultiInstance,
                    shouldShowManageWindowsButton = shouldShowManageWindowsButton,
                    shouldShowChangeAspectRatioButton = shouldShowChangeAspectRatioButton,
                    shouldShowGameControlsButton = shouldShowGameControlsButton,
                    shouldShowDesktopModeButton =
                        desktopState.isDesktopModeSupportedOnDisplay(display),
                    shouldShowRestartButton = shouldShowRestartButton,
                    shouldOffsetMenuBelowCaption = Flags.enableHandleMenuBelowHeader(),
                    appToWebData = appToWebData,
                    desktopModeUiEventLogger = desktopModeUiEventLogger,
                    captionView = viewHolder.rootView,
                    captionWidth = captionLayoutResult.captionWidth,
                    captionHeight = captionLayoutResult.captionHeight,
                    captionX = captionLayoutResult.captionX,
                    // Add top padding to the caption Y so that the menu is shown over what is the
                    // actual contents of the caption, ignoring padding. This is currently relevant
                    // to the Header in desktop immersive.
                    captionY = captionLayoutResult.captionY + captionLayoutResult.captionTopPadding,
                    decorThemeUtilFactory = decorThemeUtilFactory,
                    bubbleFeatureConfig = bubbleFeatureConfig,
                )
                .apply {
                    show(
                        openInAppOrBrowserClickListener = { intent ->
                            windowDecorationActions.onOpenInBrowser(taskInfo.taskId, intent)
                            appToWebRepository.onCapturedLinkUsed(taskInfo.taskId)
                            windowDecorCaptionRepository.onAppToWebUsage()
                        },
                        onOpenByDefaultClickListener = { createOpenByDefaultDialog() },
                        onCloseMenuClickListener = { closeHandleMenu() },
                        onOutsideTouchListener = { x, y ->
                            if (!Flags.enableHandleMenuBelowHeader()) {
                                closeHandleMenu()
                                return@show
                            }
                            // Ignore outside touch if it interacts with the open handle menu button
                            val taskBounds = taskInfo.configuration.windowConfiguration.bounds
                            val openMenuButtonBounds =
                                viewHolder.getOpenMenuButtonBounds().apply {
                                    offset(taskBounds.left, taskBounds.top)
                                }
                            if (!openMenuButtonBounds.contains(x.toInt(), y.toInt())) {
                                closeHandleMenu()
                            }
                        },
                        onHandleMenuClicked = { closeHandleMenu() },
                        forceShowSystemBars = inFullImmersive,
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

    private fun isBrowserApp(): Boolean =
        taskInfo.baseIntent.component?.let {
            isBrowserApp(userContext, it.packageName, userContext.userId)
        } ?: false

    /** Creates and shows the manage windows menu. */
    override fun createManageWindowsMenu(snapshotList: ArrayList<Pair<Int, TaskSnapshot>>) {
        val captionLayoutResult =
            requireNotNull(captionLayoutResult) {
                "Attempted to create manage windows menu when captionLayoutResult is null"
            }
        // The menu uses display-wide coordinates for positioning, so make position the sum
        // of task position and caption position.
        val taskBounds = taskInfo.configuration.windowConfiguration.bounds
        manageWindowsMenu =
            DesktopHeaderManageWindowsMenu(
                callerTaskInfo = taskInfo,
                captionX = taskBounds.left + captionLayoutResult.captionX,
                captionY =
                    taskBounds.top +
                        captionLayoutResult.captionY +
                        captionLayoutResult.captionTopPadding,
                captionWidth = captionLayoutResult.captionWidth,
                displayController = displayController,
                rootTdaOrganizer = rootTaskDisplayAreaOrganizer,
                context = decorWindowContext,
                desktopUserRepositories = desktopUserRepositories,
                surfaceControlBuilderSupplier = surfaceControlBuilderSupplier,
                surfaceControlTransactionSupplier = surfaceControlTransactionSupplier,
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

    /** Update the view holder for app header. */
    override fun updateViewHolder(
        useFocusedStyle: Boolean,
        animatingTaskResizeOrReposition: Boolean,
    ) =
        traceSection("AppHeaderController#updateViewHolder") {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "%s: updateViewHolder, useFocusedStyle=%b",
                TAG,
                useFocusedStyle,
            )
            val displayId = taskInfo.displayId
            val displayLayout = displayController.getDisplayLayout(displayId) ?: return@traceSection
            viewHolder.bindData(
                HeaderData(
                    taskInfo,
                    isTaskMaximized(taskInfo, displayLayout),
                    inFullImmersive,
                    useFocusedStyle,
                    canOpenLayoutMenu(animatingTaskResizeOrReposition),
                    isVisibleInRecentLayout(),
                )
            )
            taskResourceLoader.loadIfInvalid(taskInfo) { name, icon ->
                viewHolder.setAppName(name)
                viewHolder.setAppIcon(icon)
                setCaptionAppName(name)
                notifyCaptionStateChanged()
            }
        }

    override fun onAnimatingTaskRepositioningOrResize(animatingTaskResizeOrReposition: Boolean) {
        updateViewHolder(
            useFocusedStyle = hasGlobalFocus,
            animatingTaskResizeOrReposition = animatingTaskResizeOrReposition,
        )
    }

    override fun createCaptionView(): WindowDecorationViewHolder<HeaderData> {
        val appHeaderViewHolder =
            appHeaderViewHolderFactory.create(
                // View holder should inflate the caption's root view
                rootView = null,
                context = decorWindowContext,
                windowDecorationActions = windowDecorationActions,
                gestureInterceptor = gestureInterceptor,
                onLongClickListener = onLongClickListener,
                onCaptionGenericMotionListener = onCaptionGenericMotionListener,
                onMaximizeHoverAnimationFinishedListener = { createLayoutMenu() },
                onOpenMenuClickedListener = {
                    if (isHandleMenuActive) {
                        closeHandleMenu()
                    } else {
                        windowDecorationActions.onOpenHandleMenu(taskInfo.taskId)
                    }
                },
                desktopModeUiEventLogger = desktopModeUiEventLogger,
                dimensions = dimensions,
                focusTransitionObserver = focusTransitionObserver,
                decorThemeUtilFactory = decorThemeUtilFactory,
            )

        viewHolder = appHeaderViewHolder
        mainControllerScopeImmediate.launch {
            val (name, icon) = taskResourceLoader.getNameAndHeaderIcon(taskInfo)
            viewHolder.setAppName(name)
            viewHolder.setAppIcon(icon)
            setCaptionAppName(name)
            notifyCaptionStateChanged()
        }

        return appHeaderViewHolder
    }

    /** Returns the valid drag area for a task based on elements in the app chip. */
    override fun calculateValidDragArea(displayId: Int): Rect {
        val resources = decorWindowContext.resources
        val leftButtonsWidth =
            resources.getDimensionPixelSize(R.dimen.desktop_mode_app_details_width_minus_text) +
                viewHolder.appNameTextWidth
        val requiredEmptySpace =
            resources.getDimensionPixelSize(R.dimen.freeform_required_visible_empty_space_in_header)
        val rightButtonsWidth =
            resources.getDimensionPixelSize(R.dimen.desktop_mode_right_edge_buttons_width)
        val taskWidth = taskInfo.configuration.windowConfiguration.bounds.width()
        val layout = displayController.getDisplayLayout(displayId) ?: return Rect()
        val displayWidth = layout.width()
        val stableBounds = Rect()
        layout.getStableBounds(stableBounds)
        return Rect(
            determineMinX(leftButtonsWidth, rightButtonsWidth, requiredEmptySpace, taskWidth),
            stableBounds.top,
            determineMaxX(
                leftButtonsWidth,
                rightButtonsWidth,
                requiredEmptySpace,
                taskWidth,
                displayWidth,
            ),
            determineMaxY(requiredEmptySpace, stableBounds),
        )
    }

    /** Determine the lowest x coordinate of a freeform task. Used for restricting drag inputs. */
    private fun determineMinX(
        leftButtonsWidth: Int,
        rightButtonsWidth: Int,
        requiredEmptySpace: Int,
        taskWidth: Int,
    ): Int =
        // Do not let apps with < 48dp empty header space go off the left edge at all.
        if (leftButtonsWidth + rightButtonsWidth + requiredEmptySpace > taskWidth) {
            0
        } else {
            -taskWidth + requiredEmptySpace + rightButtonsWidth
        }

    /** Determine the highest x coordinate of a freeform task. Used for restricting drag inputs. */
    private fun determineMaxX(
        leftButtonsWidth: Int,
        rightButtonsWidth: Int,
        requiredEmptySpace: Int,
        taskWidth: Int,
        displayWidth: Int,
    ): Int =
        // Do not let apps with < 48dp empty header space go off the right edge at all.
        if (leftButtonsWidth + rightButtonsWidth + requiredEmptySpace > taskWidth) {
            displayWidth - taskWidth
        } else {
            displayWidth - requiredEmptySpace - leftButtonsWidth
        }

    /** Determine the highest y coordinate of a freeform task. Used for restricting drag inputs. */
    private fun determineMaxY(requiredEmptySpace: Int, stableBounds: Rect): Int =
        stableBounds.bottom - requiredEmptySpace

    override fun getCaptionHeight(): Int = dimensions.height + getCaptionTopPadding()

    override fun getCaptionWidth(): Int =
        taskInfo.getConfiguration().windowConfiguration.bounds.width()

    override val occludingElements: List<OccludingElement>
        get() = viewHolder.getOccludingElements()

    override fun close(wct: WindowContainerTransaction, t: SurfaceControl.Transaction): Boolean {
        closeHandleMenu()
        closeManageWindowsMenu()
        closeLayoutMenu()
        viewHolder.close()
        notifyNoCaption()
        openByDefaultDialog?.dismiss()
        return super.close(wct, t)
    }

    private companion object {
        private const val TAG = "AppHeaderController"
        private const val CLOSE_LAYOUT_MENU_DELAY_MS = 150L
    }
}
