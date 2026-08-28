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

package com.android.wm.shell.windowdecor.caption.fullscreenheader

import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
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
import android.view.View.OnLongClickListener
import android.view.WindowInsets
import android.window.TaskSnapshot
import android.window.WindowContainerTransaction
import androidx.annotation.VisibleForTesting
import com.android.app.tracing.traceSection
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
import com.android.wm.shell.desktopmode.CaptionState.FullscreenHeader
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.WindowDecorCaptionRepository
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
import com.android.wm.shell.windowdecor.DefaultWindowDecoration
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
import com.android.wm.shell.windowdecor.caption.customizable.HeaderThemeResolver
import com.android.wm.shell.windowdecor.caption.fullscreenheader.FullscreenHeaderViewHolder.HeaderData
import com.android.wm.shell.windowdecor.caption.util.DefaultHeaderDimensions
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoader
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHost
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHostSupplier
import com.android.wm.shell.windowdecor.extension.requestingImmersive
import java.util.Optional
import kotlin.properties.Delegates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Controller for the fullscreen header. Creates, updates, and removes the views of the caption and
 * its menus.
 */
@OptIn(FlowPreview::class)
class FullscreenHeaderController(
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
    private val statusBarHoverPositionProvider: (displayId: Int) -> Optional<PointF>,
    private val isStatusBarVisible: () -> Boolean,
    onCaptionVisibilityChangedListener: () -> Unit,
    initialShowCaption: Boolean,
    private val layoutMenuFactory: LayoutMenuFactory = DefaultLayoutMenuFactory,
    private val handleMenuFactory: HandleMenuFactory = HandleMenuFactory,
    private val decorThemeUtilFactory: DecorThemeUtil.Factory,
    private val bubbleFeatureConfig: BubbleFeatureConfig,
    private val fullscreenHeaderViewHolderFactory: FullscreenHeaderViewHolder.Factory =
        FullscreenHeaderViewHolder.DefaultFactory(),
    private val surfaceControlBuilderSupplier: () -> SurfaceControl.Builder = {
        SurfaceControl.Builder()
    },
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
    LayoutMenuController,
    HandleMenuController,
    ManageWindowsMenuController {

    override val captionType = CaptionType.FULLSCREEN_HEADER

    private lateinit var viewHolder: FullscreenHeaderViewHolder

    private var handleMenu: HandleMenu? by
        Delegates.observable(null) { _, _, _ -> updateMenuOpenState() }

    private var openByDefaultDialog: OpenByDefaultDialog? = null
    private var layoutMenu: LayoutMenu? by
        Delegates.observable(null) { _, _, _ -> updateMenuOpenState() }
    private var focusButtonOnLayoutMenuClose = false

    private var manageWindowsMenu: DesktopHeaderManageWindowsMenu? by
        Delegates.observable(null) { _, _, _ -> updateMenuOpenState() }

    private val isMenuOpen = MutableStateFlow(false)

    private fun updateMenuOpenState() {
        isMenuOpen.value = handleMenu != null || layoutMenu != null || manageWindowsMenu != null
    }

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

    private val closeLayoutMenuRunnable = Runnable { closeLayoutMenu() }
    private val dimensions = DefaultHeaderDimensions(decorWindowContext.resources)

    private var isLayoutMenuHovered = false
    private var isFullscreenHeaderExitFullscreenButtonHovered = false

    private val isInitialPersistenceActive = MutableStateFlow(true)
    private val hasCustomHeader: MutableStateFlow<Boolean> =
        MutableStateFlow(HeaderThemeResolver.isCustomHeader(taskInfo))
    private val isRequestingImmersive: MutableStateFlow<Boolean> =
        MutableStateFlow(taskInfo.requestingImmersive)
    private val inFullImmersive
        get() =
            desktopUserRepositories
                .getProfile(taskInfo.userId)
                .isTaskInFullImmersiveState(taskInfo.taskId)

    private val isTaskAndStatusBarHovered: MutableStateFlow<Boolean> =
        MutableStateFlow(
            isTaskAndStatusBarHoveredAt(
                statusBarHoverPositionProvider(taskInfo.displayId).orElse(null)
            )
        )

    private val swipeEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val visibleByTransientSwipe: StateFlow<Boolean> =
        swipeEvents
            .flatMapLatest {
                flow {
                    emit(true)
                    delay(AUTO_HIDE_TIMEOUT_MS)
                    emit(false)
                }
            }
            .stateIn(mainControllerScope, SharingStarted.Eagerly, false)

    private val isCaptionHovered: MutableStateFlow<Boolean> = MutableStateFlow(isHovered())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val isHoveredState: StateFlow<Boolean> =
        combine(isTaskAndStatusBarHovered, isCaptionHovered, isMenuOpen) {
                statusBar,
                caption,
                menuOpen ->
                statusBar || caption || menuOpen
            }
            .distinctUntilChanged()
            .flatMapLatest(::getHoverDelayFlow)
            .stateIn(
                scope = mainControllerScope,
                started = SharingStarted.Eagerly,
                initialValue =
                    isTaskAndStatusBarHovered.value || isCaptionHovered.value || isMenuOpen.value,
            )

    private val shouldShowCaptionFlow: StateFlow<Boolean> =
        combine(
                isHoveredState,
                visibleByTransientSwipe,
                isInitialPersistenceActive,
                hasCustomHeader,
                isRequestingImmersive,
            ) { hovered, swipe, initialPersistence, customHeader, requestingImmersive ->
                if (Flags.enableDelegateShouldShowCaptionToController() && requestingImmersive) {
                    isStatusBarVisible()
                } else {
                    customHeader ||
                        (Flags.enableCustomHeaderInFullscreen() && initialPersistence) ||
                        hovered ||
                        (Flags.enableSwipeDownToShowFullscreenHeader() && swipe)
                }
            }
            .distinctUntilChanged()
            .stateIn(
                scope = mainControllerScope,
                started = SharingStarted.Eagerly,
                initialValue = calculateInitialVisibility(),
            )
    private var lastShowCaption: Boolean = calculateInitialLastShowCaption(initialShowCaption)

    init {
        if (Flags.enableCustomHeaderInFullscreen()) {
            mainControllerScope.launch {
                delay(INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS)
                isInitialPersistenceActive.value = false
            }
        }
        mainControllerScopeImmediate.launch {
            shouldShowCaptionFlow.collect { showCaption ->
                if (showCaption != lastShowCaption) {
                    lastShowCaption = showCaption
                    onCaptionVisibilityChangedListener()
                }
            }
        }
    }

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
            name = "FullscreenHeaderController#relayout",
        ) {
            val isTaskFocused =
                if (FocusTransitionListener.isDisplayLocalIsFocusedMigrationEnabled()) {
                    focusTransitionObserver.isFocusedOnDisplay(taskInfo)
                } else {
                    taskInfo.isFocused
                }

            // If we get a relayout call while hovering over exit fullscreen button in the
            // fullscreen header but the task has lost focus, explicitly cancel the hover (since we
            // don't get a HOVER_EXIT signal in this case).
            if (!isTaskFocused && isFullscreenHeaderExitFullscreenButtonHovered) {
                setHeaderMaximizeButtonHovered(hovered = false)
                onLayoutButtonHoverExit()
            }

            if (hasGlobalFocus && !params.hasGlobalFocus) {
                closeHandleMenu()
                closeManageWindowsMenu()
                closeLayoutMenu()
            }

            hasCustomHeader.value = HeaderThemeResolver.isCustomHeader(params.runningTaskInfo)
            isRequestingImmersive.value = params.runningTaskInfo.requestingImmersive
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
                // actual contents of the caption, ignoring padding.
                captionLayout.captionY + captionLayout.captionTopPadding,
            )

            updateViewHolder(useFocusedStyle = params.hasGlobalFocus)

            notifyCaptionStateChanged()
            return captionLayout
        }

    override fun shouldExcludeCaptionFromTaskSnapshot(): Boolean = true

    /** Returns the top padding for the caption bar based on status bar insets. */
    @VisibleForTesting
    override fun getCaptionTopPadding(): Int {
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

    /** Returns whether the caption should be shown or not. */
    public override fun shouldShowCaption(): Boolean {
        return shouldShowCaptionFlow.value
    }

    private fun notifyCaptionStateChanged() {
        val captionLayoutResult = captionLayoutResult ?: return
        if (!isVisibleInRecentLayout() || !hasGlobalFocus) {
            notifyNoCaption()
            return
        }
        viewHolder.runOnAppChipGlobalLayout { notifyFullscreenHeaderStateChanged() }
    }

    private fun notifyNoCaption() {
        windowDecorCaptionRepository.notifyCaptionChanged(CaptionState.NoCaption(taskInfo.taskId))
    }

    private fun notifyFullscreenHeaderStateChanged() {
        val appChipPositionInWindow = viewHolder.getAppChipLocationInWindow()
        val taskBounds = taskInfo.configuration.windowConfiguration.bounds
        val appChipGlobalPosition =
            Rect(appChipPositionInWindow).apply { offset(taskBounds.left, taskBounds.top) }
        val captionState =
            FullscreenHeader(
                runningTaskInfo = taskInfo,
                isHeaderMenuExpanded = isHandleMenuActive,
                globalAppChipBounds = appChipGlobalPosition,
                isFocused = hasGlobalFocus,
            )

        windowDecorCaptionRepository.notifyCaptionChanged(captionState)
    }

    private fun calculateLayoutMenuPosition(menuWidth: Int, menuHeight: Int): Point {
        val position = Point()
        val displayLayout =
            displayController.getDisplayLayout(taskInfo.displayId) ?: return position

        val displayWidth = displayLayout.width()
        val displayHeight = displayLayout.height()
        val captionHeight = getCaptionHeight()
        val taskBounds = taskInfo.configuration.windowConfiguration.bounds
        val exitFullscreenButtonLocation = viewHolder.getExitFullscreenButtonPosition()

        var menuLeft =
            taskBounds.left + exitFullscreenButtonLocation[0] -
                (menuWidth - viewHolder.exitFullscreenButtonWidth) / 2
        var menuTop = taskBounds.top + captionHeight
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
        val shouldFocus = viewHolder.isExitFullscreenButtonFocused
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
                        showSnapOptions = false,
                        showSizeToggleOption = false,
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

    /** Set whether the header's exit fullscreen button is hovered. */
    override fun setHeaderMaximizeButtonHovered(hovered: Boolean) {
        isFullscreenHeaderExitFullscreenButtonHovered = hovered
        onLayoutButtonHoverStateChanged()
    }

    /**
     * Called when either one of the exit fullscreen button in the header or the layout menu has
     * change its hover state.
     */
    override fun onLayoutButtonHoverStateChanged() {
        if (!isLayoutMenuHovered && !isFullscreenHeaderExitFullscreenButtonHovered) {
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
            // Request the accessibility service to refocus on the exit fullscreen button after
            // closing the menu.
            a11yFocusExitFullscreenButton()
            if (focusButtonOnLayoutMenuClose) {
                viewHolder.focusExitFullscreenButton()
            }
        }
        layoutMenu = null
    }

    /** Request direct a11y focus on the exit fullscreen button */
    fun a11yFocusExitFullscreenButton() = viewHolder.requestAccessibilityFocus()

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

    /**
     * Called when there is a [MotionEvent.ACTION_HOVER_EXIT] on the maximize window button.
     *
     * TODO(b/409648813): Move all hover logic to view holder
     */
    override fun onLayoutButtonHoverExit() {
        viewHolder.onExitFullscreenWindowHoverExit()
    }

    /**
     * Called when there is a [MotionEvent.ACTION_HOVER_ENTER] on the maximize window button.
     *
     * TODO(b/409648813): Move all hover logic to view holder
     */
    override fun onLayoutButtonHoverEnter() {
        viewHolder.onExitFullscreenWindowHoverEnter()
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
                    layoutResId = R.layout.desktop_mode_fullscreen_header,
                    splitScreenController = splitScreenController,
                    shouldShowAppPill = false,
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
                    captionHeight =
                        if (Flags.enableHandleMenuBelowHeader()) {
                            dimensions.height
                        } else {
                            captionLayoutResult.captionHeight
                        },
                    captionX = captionLayoutResult.captionX,
                    // Add top padding to the caption Y so that the menu is shown over what is the
                    // actual contents of the caption, ignoring padding.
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
                            val openHandleMenuButtonBounds =
                                viewHolder.getOpenMenuButtonBounds().apply {
                                    offset(taskBounds.left, taskBounds.top)
                                }
                            if (!openHandleMenuButtonBounds.contains(x.toInt(), y.toInt())) {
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

    /** Update the view holder for fullscreen header. */
    override fun updateViewHolder(
        useFocusedStyle: Boolean,
        animatingTaskResizeOrReposition: Boolean,
    ) =
        traceSection("FullscreenHeaderController#updateViewHolder") {
            val displayId = taskInfo.displayId
            displayController.getDisplayLayout(displayId) ?: return@traceSection
            val enableMaximizeLongClick =
                !Flags.enableFullscreenImmersiveSupport() ||
                    shouldEnableLayoutMenu(animatingTaskResizeOrReposition)
            viewHolder.bindData(
                HeaderData(
                    taskInfo,
                    useFocusedStyle,
                    enableMaximizeLongClick,
                    isVisibleInRecentLayout(),
                    if (Flags.enableFullscreenImmersiveSupport()) inFullImmersive else false,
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
        if (!Flags.enableFullscreenImmersiveSupport()) return
        updateViewHolder(
            useFocusedStyle = hasGlobalFocus,
            animatingTaskResizeOrReposition = animatingTaskResizeOrReposition,
        )
    }

    private fun shouldEnableLayoutMenu(animatingTaskResizeOrReposition: Boolean): Boolean {
        val inImmersiveAndRequesting = inFullImmersive && taskInfo.requestingImmersive
        return !animatingTaskResizeOrReposition && !inImmersiveAndRequesting
    }

    override fun createCaptionView(): WindowDecorationViewHolder<HeaderData> {
        val fullscreenHeaderViewHolder =
            fullscreenHeaderViewHolderFactory.create(
                // View holder should inflate the caption's root view
                context = decorWindowContext,
                windowDecorationActions = windowDecorationActions,
                gestureInterceptor = gestureInterceptor,
                onLongClickListener = onLongClickListener,
                onCaptionGenericMotionListener = onCaptionGenericMotionListener,
                onExitFullscreenHoverAnimationFinishedListener = { createLayoutMenu() },
                desktopModeUiEventLogger = desktopModeUiEventLogger,
                dimensions = dimensions,
                focusTransitionObserver = focusTransitionObserver,
                decorThemeUtilFactory = decorThemeUtilFactory,
            )

        viewHolder = fullscreenHeaderViewHolder
        mainControllerScopeImmediate.launch {
            val (name, icon) = taskResourceLoader.getNameAndHeaderIcon(taskInfo)
            viewHolder.setAppName(name)
            viewHolder.setAppIcon(icon)
            setCaptionAppName(name)
            notifyCaptionStateChanged()
        }
        return fullscreenHeaderViewHolder
    }

    override fun getCaptionHeight(): Int = dimensions.height + getCaptionTopPadding()

    override fun getCaptionWidth(): Int =
        taskInfo.getConfiguration().windowConfiguration.bounds.width()

    override val occludingElements: List<OccludingElement>
        get() =
            if (Flags.enableCustomHeaderInFullscreen() && this::viewHolder.isInitialized) {
                val elements = viewHolder.getOccludingElements()
                val topPadding = getCaptionTopPadding()
                if (topPadding > 0) {
                    elements +
                        OccludingElement(
                            size = topPadding,
                            alignment = OccludingElement.Alignment.TOP,
                        )
                } else {
                    elements
                }
            } else {
                emptyList()
            }

    /**
     * Called when the hover state of the status bar changes. Updates the internal state for
     * [isStatusBarHovered].
     */
    fun onStatusBarHoverChanged(hovered: Boolean, x: Float, y: Float) {
        val position = if (hovered) PointF(x, y) else null
        isTaskAndStatusBarHovered.value = isTaskAndStatusBarHoveredAt(position)
    }

    private fun isTaskAndStatusBarHoveredAt(position: PointF?): Boolean {
        return DefaultWindowDecoration.isTaskAndStatusBarHovered(
            position,
            taskInfo,
            displayController,
            taskOrganizer,
        )
    }

    /**
     * Called when the hover state of the caption changes. Updates the internal state for
     * [isCaptionHovered].
     */
    fun onCaptionHoverChanged() {
        isCaptionHovered.value = isHovered()
    }

    /** Called when a swipe from the top of the screen is detected. */
    fun onSwipeFromTop() {
        swipeEvents.tryEmit(Unit)
    }

    override fun close(wct: WindowContainerTransaction, t: SurfaceControl.Transaction): Boolean {
        closeHandleMenu()
        closeManageWindowsMenu()
        closeLayoutMenu()
        viewHolder.close()
        notifyNoCaption()
        openByDefaultDialog?.dismiss()
        return super.close(wct, t)
    }

    private fun calculateInitialVisibility(): Boolean {
        if (Flags.enableDelegateShouldShowCaptionToController() && isRequestingImmersive.value) {
            return isStatusBarVisible()
        }
        // Force-show the caption to allow apps to see the insets and request
        // customization.
        // TODO: b/519778856 - remove once insets ignoring visibility are reported.
        return hasCustomHeader.value ||
            (Flags.enableCustomHeaderInFullscreen() && isInitialPersistenceActive.value) ||
            isHoveredState.value ||
            (Flags.enableSwipeDownToShowFullscreenHeader() && visibleByTransientSwipe.value)
    }

    private fun calculateInitialLastShowCaption(initialShowCaption: Boolean): Boolean =
        hasCustomHeader.value ||
            (Flags.enableCustomHeaderInFullscreen() && isInitialPersistenceActive.value) ||
            initialShowCaption

    private fun getHoverDelayFlow(hovered: Boolean): Flow<Boolean> = flow {
        val delayMs = getHoverDelayMs(hovered)
        if (delayMs > 0) {
            delay(delayMs)
        }
        emit(hovered)
    }

    private fun getHoverDelayMs(hovered: Boolean): Long =
        if (Flags.reduceHeaderAndTaskbarRevealDelay()) {
            if (hovered) NEW_HEADER_GESTURE_DELAY_MS else 0L
        } else {
            HEADER_GESTURE_DELAY_MS
        }

    companion object {
        private const val TAG = "FullscreenHeaderController"
        private const val CLOSE_LAYOUT_MENU_DELAY_MS = 150L

        // LINT.IfChange
        // MOUSE_GESTURE_DELAY_MS from DisplayPolicy.java
        const val HEADER_GESTURE_DELAY_MS: Long = 500L
        // New delay used with the reduce_header_and_taskbar_reveal_delay flag
        const val NEW_HEADER_GESTURE_DELAY_MS: Long = 200L
        // LINT.ThenChange(/services/core/java/com/android/server/wm/DisplayPolicy.java)

        @VisibleForTesting
        const val INITIAL_VISIBLE_FOR_CUSTOMIZATION_DELAY_MS: Long = HEADER_GESTURE_DELAY_MS

        // LINT.IfChange
        // AUTO_HIDE_TIMEOUT_MS from AutoHideControllerImpl.java
        @VisibleForTesting const val AUTO_HIDE_TIMEOUT_MS = 2250L
        // LINT.ThenChange(//frameworks/base/packages/SystemUI/src/com/android/systemui/statusbar/phone/AutoHideControllerImpl.java)
    }
}
