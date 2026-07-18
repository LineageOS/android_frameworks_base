/*
 * Copyright (C) 2023 The Android Open Source Project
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

import android.annotation.ColorInt
import android.annotation.DimenRes
import android.annotation.SuppressLint
import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.drawable.LayerDrawable
import android.view.Display
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.MotionEvent.ACTION_OUTSIDE
import android.view.SurfaceControl
import android.view.View
import android.view.View.OnClickListener
import android.view.ViewGroup
import android.view.WindowInsets.Type.systemBars
import android.view.WindowManager.LayoutParams
import android.view.WindowlessWindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.window.DesktopExperienceFlags
import android.window.DesktopModeFlags
import android.window.SurfaceSyncGroup
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.ViewCompat
import androidx.core.view.isGone
import com.android.window.flags.Flags
import com.android.wm.shell.Flags.enableAppHandleOnFoldable
import com.android.wm.shell.R
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum.DESKTOP_WINDOWING_APP_TO_WEB_OPEN_IN_APP
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum.DESKTOP_WINDOWING_APP_TO_WEB_OPEN_IN_BROWSER
import com.android.wm.shell.gamecontrols.GameControlsHelper
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.bubbles.BubbleFeatureConfig
import com.android.wm.shell.shared.bubbles.BubbleFlagHelper
import com.android.wm.shell.shared.bubbles.ContextUtils.isRtl
import com.android.wm.shell.shared.split.SplitScreenConstants
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.windowdecor.WindowDecoration2.SurfaceControlViewHostFactory
import com.android.wm.shell.windowdecor.additionalviewcontainer.AdditionalSystemViewContainer
import com.android.wm.shell.windowdecor.additionalviewcontainer.AdditionalViewContainer
import com.android.wm.shell.windowdecor.additionalviewcontainer.AdditionalViewHostViewContainer
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.DrawableInsets
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoader
import com.android.wm.shell.windowdecor.common.calculateMenuPosition
import com.android.wm.shell.windowdecor.common.createBackgroundDrawable
import com.android.wm.shell.windowdecor.extension.isFullscreen
import com.android.wm.shell.windowdecor.extension.isMultiWindow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Handle menu opened when the appropriate button is clicked on.
 *
 * Displays up to 3 pills that show the following: App Info: App name, app icon, and collapse button
 * to close the menu. Windowing Options(Proto 2 only): Buttons to change windowing modes. Additional
 * Options: Miscellaneous functions including screenshot and closing task.
 */
class HandleMenu
private constructor(
    @ShellMainThread private val mainDispatcher: CoroutineDispatcher,
    @ShellMainThread private val mainScope: CoroutineScope,
    private val context: Context,
    private val taskInfo: RunningTaskInfo,
    private val parentSurface: SurfaceControl,
    private val display: Display,
    private val parentDecor: DesktopModeWindowDecoration?,
    private val windowManagerWrapper: WindowManagerWrapper,
    private val windowDecorationActions: WindowDecorationActions,
    private val taskResourceLoader: WindowDecorTaskResourceLoader,
    private val layoutResId: Int,
    private val splitScreenController: SplitScreenController,
    private val shouldShowAppPill: Boolean,
    private val shouldShowWindowingPill: Boolean,
    private val shouldShowNewWindowButton: Boolean,
    private val shouldShowManageWindowsButton: Boolean,
    private val shouldShowChangeAspectRatioButton: Boolean,
    private val shouldShowGameControlsButton: Boolean,
    private val shouldShowDesktopModeButton: Boolean,
    private val shouldShowRestartButton: Boolean,
    private val shouldOffsetMenuBelowCaption: Boolean,
    private val appToWebData: AppToWebData?,
    private val desktopModeUiEventLogger: DesktopModeUiEventLogger,
    private val captionView: View,
    private val captionWidth: Int,
    private val captionHeight: Int,
    captionX: Int,
    captionY: Int,
    private val surfaceControlBuilderSupplier: () -> SurfaceControl.Builder,
    private val surfaceControlTransactionSupplier: () -> SurfaceControl.Transaction,
    private val surfaceControlViewHostFactory: SurfaceControlViewHostFactory,
    private val decorThemeUtilFactory: DecorThemeUtil.Factory,
    private val bubbleFeatureConfig: BubbleFeatureConfig,
) {
    private val isViewAboveStatusBar: Boolean
        get() = (DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue() && !taskInfo.isFreeform)

    private val pillTopMargin: Int =
        loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_pill_spacing_margin)
    private val menuWidth = loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_width)
    private val menuHeight = getHandleMenuHeight()
    private val marginMenuTop = loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_margin_top)
    private val marginMenuPadding =
        loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_padding_left_bottom_right)

    @VisibleForTesting var handleMenuViewContainer: AdditionalViewContainer? = null

    @VisibleForTesting var handleMenuView: HandleMenuView? = null

    // Position of the handle menu used for laying out the handle view.
    @VisibleForTesting val handleMenuPosition: PointF = PointF()

    // With the introduction of {@link AdditionalSystemViewContainer}, {@link mHandleMenuPosition}
    // may be in a different coordinate space than the input coordinates. Therefore, we still care
    // about the menu's coordinates relative to the display as a whole, so we need to maintain
    // those as well.
    private val globalMenuPosition: Point = Point()

    private val shouldShowBrowserPill: Boolean
        get() = appToWebData?.openInAppOrBrowserIntent != null

    private val shouldShowMoreActionsPill: Boolean
        get() =
            SHOULD_SHOW_APP_INFO_BUTTON ||
                SHOULD_SHOW_SCREENSHOT_BUTTON ||
                shouldShowNewWindowButton ||
                shouldShowManageWindowsButton ||
                shouldShowChangeAspectRatioButton ||
                shouldShowGameControlsButton ||
                shouldShowRestartButton

    private var loadAppInfoJob: Job? = null

    init {
        updateHandleMenuPillPositions(captionX, captionY)
    }

    fun show(
        openInAppOrBrowserClickListener: (Intent) -> Unit,
        onOpenByDefaultClickListener: () -> Unit,
        onCloseMenuClickListener: () -> Unit,
        onOutsideTouchListener: (Float, Float) -> Unit,
        onHandleMenuClicked: () -> Unit,
        forceShowSystemBars: Boolean = false,
    ) {
        val ssg = SurfaceSyncGroup(TAG)
        val t = SurfaceControl.Transaction()

        createHandleMenu(
            t = t,
            ssg = ssg,
            windowDecorationActions = windowDecorationActions,
            openInAppOrBrowserClickListener = openInAppOrBrowserClickListener,
            onOpenByDefaultClickListener = onOpenByDefaultClickListener,
            onCloseMenuClickListener = onCloseMenuClickListener,
            onOutsideTouchListener = onOutsideTouchListener,
            onHandleMenuClicked = onHandleMenuClicked,
            forceShowSystemBars = forceShowSystemBars,
        )
        ssg.addTransaction(t)
        ssg.markSyncReady()

        handleMenuView?.animateOpenMenu(shouldOpenBelowCaption = shouldOffsetMenuBelowCaption) {
            handleMenuViewContainer?.requestWindowFocus()
            handleMenuView?.requestMenuFocus()
        }
    }

    private fun createHandleMenu(
        t: SurfaceControl.Transaction,
        ssg: SurfaceSyncGroup,
        windowDecorationActions: WindowDecorationActions,
        openInAppOrBrowserClickListener: (Intent) -> Unit,
        onOpenByDefaultClickListener: () -> Unit,
        onCloseMenuClickListener: () -> Unit,
        onOutsideTouchListener: (Float, Float) -> Unit,
        onHandleMenuClicked: () -> Unit,
        forceShowSystemBars: Boolean = false,
    ) {
        val handleMenuView =
            HandleMenuView(
                    taskInfo = taskInfo,
                    context = context,
                    windowDecorationActions = windowDecorationActions,
                    desktopModeUiEventLogger = desktopModeUiEventLogger,
                    menuWidth = menuWidth,
                    captionView = captionView,
                    captionHeight = captionHeight,
                    shouldShowAppPill = shouldShowAppPill,
                    shouldShowWindowingPill = shouldShowWindowingPill,
                    shouldShowBrowserPill = shouldShowBrowserPill,
                    shouldShowNewWindowButton = shouldShowNewWindowButton,
                    shouldShowManageWindowsButton = shouldShowManageWindowsButton,
                    shouldShowChangeAspectRatioButton = shouldShowChangeAspectRatioButton,
                    shouldShowGameControlsButton = shouldShowGameControlsButton,
                    shouldShowDesktopModeButton = shouldShowDesktopModeButton,
                    shouldShowRestartButton = shouldShowRestartButton,
                    appToWebData = appToWebData,
                    splitScreenController = splitScreenController,
                    decorThemeUtilFactory = decorThemeUtilFactory,
                    bubbleFeatureConfig = bubbleFeatureConfig,
                )
                .apply {
                    bind(taskInfo, shouldShowMoreActionsPill)
                    this.onOpenInAppOrBrowserClickListener = {
                        val atwData =
                            checkNotNull(appToWebData) { "Expected non-null App-to-Web data" }
                        val intent =
                            checkNotNull(atwData.openInAppOrBrowserIntent) {
                                "Expected non-null app to web intent"
                            }
                        openInAppOrBrowserClickListener.invoke(intent)
                        val uiEvent =
                            if (atwData.isBrowserApp) {
                                DESKTOP_WINDOWING_APP_TO_WEB_OPEN_IN_APP
                            } else {
                                DESKTOP_WINDOWING_APP_TO_WEB_OPEN_IN_BROWSER
                            }
                        desktopModeUiEventLogger.log(taskInfo, uiEvent)
                        onHandleMenuClicked.invoke()
                    }
                    this.onOpenByDefaultClickListener = onOpenByDefaultClickListener
                    this.onCloseMenuClickListener = onCloseMenuClickListener
                    this.onOutsideTouchListener = onOutsideTouchListener
                    this.onHandleMenuClicked = onHandleMenuClicked
                }
        loadAppInfoJob = mainScope.launch {
            if (!isActive) return@launch
            val (name, icon) = taskResourceLoader.getNameAndHeaderIcon(taskInfo)
            handleMenuView.setAppName(name)
            handleMenuView.setAppIcon(icon)
        }
        val x = handleMenuPosition.x.toInt()
        val y = handleMenuPosition.y.toInt()
        val lpFlags = LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or LayoutParams.FLAG_NOT_TOUCH_MODAL
        handleMenuViewContainer =
            if (
                (!taskInfo.isFreeform && DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue()) ||
                    forceShowSystemBars
            ) {
                AdditionalSystemViewContainer(
                    windowManagerWrapper = windowManagerWrapper,
                    taskId = taskInfo.taskId,
                    x = x,
                    y = y,
                    width = menuWidth + 2 * marginMenuPadding,
                    height = menuHeight + marginMenuPadding,
                    flags = lpFlags,
                    view = handleMenuView.rootView,
                    forciblyShownTypes =
                        if (forceShowSystemBars) {
                            systemBars()
                        } else {
                            0
                        },
                    ignoreCutouts =
                        Flags.showAppHandleLargeScreens() ||
                            enableAppHandleOnFoldable() ||
                            BubbleFlagHelper.enableBubbleToFullscreen(),
                )
            } else if (DesktopExperienceFlags.ENABLE_WINDOW_DECORATION_REFACTOR.isTrue) {
                createAdditionalViewHostViewContainer(
                    handleMenuView.rootView,
                    t,
                    x,
                    y,
                    menuWidth + 2 * marginMenuPadding,
                    menuHeight + marginMenuPadding,
                    lpFlags,
                )
            } else {
                val decor = checkNotNull(parentDecor) { "Expected non-null parent decoration" }
                decor.addWindow(
                    handleMenuView.rootView,
                    "Handle Menu",
                    t,
                    ssg,
                    x,
                    y,
                    menuWidth + 2 * marginMenuPadding,
                    menuHeight + marginMenuPadding,
                )
            }

        this.handleMenuView = handleMenuView
    }

    /** Creates and returns an [AdditionalViewHostViewContainer] for the handle menu. */
    private fun createAdditionalViewHostViewContainer(
        v: View,
        t: SurfaceControl.Transaction,
        xPos: Int,
        yPos: Int,
        width: Int,
        height: Int,
        flags: Int,
    ): AdditionalViewHostViewContainer {
        val builder = surfaceControlBuilderSupplier()
        val windowSurfaceControl =
            builder
                .setName("Handle menu of Task=" + taskInfo.taskId)
                .setContainerLayer()
                .setParent(parentSurface)
                .setCallsite("HandleMenu.createAdditionalViewHostViewContainer")
                .build()
        t.setPosition(windowSurfaceControl, xPos.toFloat(), yPos.toFloat())
            .setWindowCrop(windowSurfaceControl, width, height)
            .show(windowSurfaceControl)
        val lp =
            LayoutParams(
                    width,
                    height,
                    LayoutParams.TYPE_APPLICATION,
                    flags,
                    PixelFormat.TRANSPARENT,
                )
                .apply {
                    title = "Handle menu of task=" + taskInfo.taskId
                    setTrustedOverlay()
                }
        val windowManager =
            WindowlessWindowManager(
                taskInfo.configuration,
                windowSurfaceControl,
                /* hostInputTransferToken= */ null,
            )
        val viewHost =
            surfaceControlViewHostFactory.create(context, display, windowManager).apply {
                setView(v, lp)
            }
        return AdditionalViewHostViewContainer(
            windowSurfaceControl,
            viewHost,
            surfaceControlTransactionSupplier,
        )
    }

    /** Updates handle menu's position variables to reflect its next position. */
    private fun updateHandleMenuPillPositions(captionX: Int, captionY: Int) {
        val menuX: Int
        val menuY: Int
        val taskBounds = taskInfo.getConfiguration().windowConfiguration.bounds
        val alignToStart =
            layoutResId == R.layout.desktop_mode_app_header ||
                layoutResId == R.layout.desktop_mode_fullscreen_header
        globalMenuPosition.set(
            calculateMenuPosition(
                splitScreenController,
                taskInfo,
                marginMenuTop,
                captionX,
                captionY,
                captionWidth,
                menuWidth,
                context.isRtl(),
                alignToStart,
            )
        )
        if (alignToStart) {
            if (isViewAboveStatusBar && Flags.enableFullscreenWindowControls()) {
                // Use the global position for fullscreen/split screen tasks.
                menuX = globalMenuPosition.x
                menuY =
                    if (Flags.enableHandleMenuBelowHeader() && shouldOffsetMenuBelowCaption) {
                        globalMenuPosition.y + captionHeight
                    } else {
                        globalMenuPosition.y
                    }
            } else {
                // Align the handle menu to the start of the header.
                menuX =
                    if (context.isRtl()) {
                        taskBounds.width() - menuWidth
                    } else {
                        0
                    }
                menuY =
                    if (Flags.enableHandleMenuBelowHeader() && shouldOffsetMenuBelowCaption) {
                        captionY + captionHeight + marginMenuTop
                    } else {
                        captionY + marginMenuTop
                    }
            }
        } else {
            if (DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue()) {
                // In a focused decor, we use global coordinates for handle menu. Therefore we
                // need to account for other factors like split stage and menu/handle width to
                // center the menu.
                menuX = globalMenuPosition.x
                menuY = globalMenuPosition.y
            } else {
                menuX = (taskBounds.width() / 2) - (menuWidth / 2)
                menuY = captionY + marginMenuTop
            }
        }
        // Handle Menu position setup.
        handleMenuPosition.set(menuX.toFloat(), menuY.toFloat())
    }

    /** Update pill layout, in case task changes have caused positioning to change. */
    fun relayout(
        t: SurfaceControl.Transaction,
        configuration: Configuration,
        captionX: Int,
        captionY: Int,
    ) {
        handleMenuViewContainer?.let { container ->
            updateHandleMenuPillPositions(captionX, captionY)
            container.setPosition(t, handleMenuPosition.x, handleMenuPosition.y)
            handleMenuView?.updateSplitScreenButtonOrientation(configuration)
        }
    }

    /**
     * Check a passed MotionEvent if a click or hover has occurred on any button on this caption
     * Note this should only be called when a regular onClick/onHover is not possible (i.e. the
     * button was clicked through status bar layer)
     *
     * @param ev the MotionEvent to compare against.
     */
    fun checkMotionEvent(ev: MotionEvent) {
        // If the menu view is above status bar, we can let the views handle input directly.
        if (isViewAboveStatusBar) return
        val inputPoint = translateInputToLocalSpace(ev)
        handleMenuView?.checkMotionEvent(ev, inputPoint)
    }

    // Translate the input point from display coordinates to the same space as the handle menu.
    private fun translateInputToLocalSpace(ev: MotionEvent): PointF {
        return PointF(ev.x - handleMenuPosition.x, ev.y - handleMenuPosition.y)
    }

    /**
     * A valid menu input is one of the following: An input that happens in the menu views. Any
     * input before the views have been laid out.
     *
     * @param inputPoint the input to compare against.
     */
    fun isValidMenuInput(inputPoint: PointF): Boolean {
        if (!viewsLaidOut()) return true
        if (!isViewAboveStatusBar) {
            return pointInView(
                handleMenuViewContainer?.view,
                inputPoint.x - handleMenuPosition.x,
                inputPoint.y - handleMenuPosition.y,
            )
        } else {
            // Handle menu exists in a different coordinate space when added to WindowManager.
            // Therefore we must compare the provided input coordinates to global menu coordinates.
            // This includes factoring for split stage as input coordinates are relative to split
            // stage position, not relative to the display as a whole.
            val inputRelativeToMenu =
                PointF(inputPoint.x - globalMenuPosition.x, inputPoint.y - globalMenuPosition.y)
            if (
                splitScreenController.getSplitPosition(taskInfo.taskId) ==
                    SplitScreenConstants.SPLIT_POSITION_BOTTOM_OR_RIGHT
            ) {
                val leftStageBounds = Rect()
                splitScreenController.getStageBounds(leftStageBounds, Rect())
                inputRelativeToMenu.x += leftStageBounds.width().toFloat()
            }
            return pointInView(
                handleMenuViewContainer?.view,
                inputRelativeToMenu.x,
                inputRelativeToMenu.y,
            )
        }
    }

    private fun pointInView(v: View?, x: Float, y: Float): Boolean {
        return v != null && v.left <= x && v.right >= x && v.top <= y && v.bottom >= y
    }

    /** Check if the views for handle menu can be seen. */
    private fun viewsLaidOut(): Boolean = handleMenuViewContainer?.view?.isLaidOut ?: false

    /** Determines handle menu height based the max size and the visibility of pills. */
    private fun getHandleMenuHeight(): Int {
        var menuHeight = loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_height)
        if (Flags.enableHandleMenuBelowHeader() && !shouldShowAppPill) {
            menuHeight -= loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_app_pill_height)
            menuHeight -= pillTopMargin
        }
        if (!shouldShowWindowingPill) {
            menuHeight -=
                loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_windowing_pill_height)
            menuHeight -= pillTopMargin
        }
        if (!SHOULD_SHOW_SCREENSHOT_BUTTON) {
            menuHeight -= loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_screenshot_height)
        }
        if (!shouldShowNewWindowButton) {
            menuHeight -= loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_new_window_height)
        }
        if (!shouldShowManageWindowsButton) {
            menuHeight -=
                loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_manage_windows_height)
        }
        if (!shouldShowChangeAspectRatioButton) {
            menuHeight -=
                loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_change_aspect_ratio_height)
        }
        if (!shouldShowGameControlsButton) {
            menuHeight -=
                loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_game_controls_height)
        }
        if (!shouldShowRestartButton) {
            menuHeight -=
                loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_restart_button_height)
        }
        if (!shouldShowMoreActionsPill) {
            menuHeight -= pillTopMargin
        }
        if (!shouldShowBrowserPill) {
            menuHeight -=
                loadDimensionPixelSize(R.dimen.desktop_mode_handle_menu_open_in_browser_pill_height)
            menuHeight -= pillTopMargin
        }
        return menuHeight
    }

    private fun loadDimensionPixelSize(@DimenRes resourceId: Int): Int {
        if (resourceId == Resources.ID_NULL) {
            return 0
        }
        return context.resources.getDimensionPixelSize(resourceId)
    }

    private fun Context.isRtl() =
        resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL

    fun close() {
        loadAppInfoJob?.cancel()
        handleMenuView?.animateCloseMenu(shouldOpenBelowCaption = shouldOffsetMenuBelowCaption) {
            handleMenuViewContainer?.releaseView()
            handleMenuViewContainer = null
        }
    }

    /** The view within the Handle Menu, with options to change the windowing mode and more. */
    @SuppressLint("ClickableViewAccessibility")
    class HandleMenuView(
        private var taskInfo: RunningTaskInfo,
        private val context: Context,
        private val windowDecorationActions: WindowDecorationActions,
        private val desktopModeUiEventLogger: DesktopModeUiEventLogger,
        menuWidth: Int,
        private val captionView: View,
        captionHeight: Int,
        shouldShowAppPill: Boolean,
        private val shouldShowWindowingPill: Boolean,
        private val shouldShowBrowserPill: Boolean,
        private val shouldShowNewWindowButton: Boolean,
        private val shouldShowManageWindowsButton: Boolean,
        private val shouldShowChangeAspectRatioButton: Boolean,
        private val shouldShowGameControlsButton: Boolean,
        private val shouldShowDesktopModeButton: Boolean,
        private val shouldShowRestartButton: Boolean,
        private val appToWebData: AppToWebData?,
        private val splitScreenController: SplitScreenController,
        private val decorThemeUtilFactory: DecorThemeUtil.Factory,
        bubbleFeatureConfig: BubbleFeatureConfig,
    ) : OnClickListener {
        val rootView =
            LayoutInflater.from(context)
                .inflate(R.layout.desktop_mode_window_decor_handle_menu, null /* root */)
                as ViewGroup
        // Insets for ripple effect of App Info Pill. and Windowing Pill. buttons
        val iconButtondrawableShiftInset =
            context.resources.getDimensionPixelSize(
                R.dimen.desktop_mode_handle_menu_icon_button_ripple_inset_shift
            )
        val iconButtondrawableBaseInset =
            context.resources.getDimensionPixelSize(
                R.dimen.desktop_mode_handle_menu_icon_button_ripple_inset_base
            )
        private val iconButtonRippleRadius =
            context.resources.getDimensionPixelSize(
                R.dimen.desktop_mode_handle_menu_icon_button_ripple_radius
            )
        private val handleMenuCornerRadius =
            context.resources.getDimensionPixelSize(R.dimen.desktop_mode_handle_menu_corner_radius)
        private val iconButtonDrawableInsetsLeft =
            DrawableInsets(
                t = iconButtondrawableBaseInset,
                b = iconButtondrawableBaseInset,
                l = iconButtondrawableShiftInset,
                r = 0,
            )
        private val iconButtonDrawableInsetsRight =
            DrawableInsets(
                t = iconButtondrawableBaseInset,
                b = iconButtondrawableBaseInset,
                l = 0,
                r = iconButtondrawableShiftInset,
            )
        private val iconButtonDrawableInsetStart
            get() =
                if (context.isRtl) iconButtonDrawableInsetsRight else iconButtonDrawableInsetsLeft

        private val iconButtonDrawableInsetEnd
            get() =
                if (context.isRtl) iconButtonDrawableInsetsLeft else iconButtonDrawableInsetsRight

        // App Info Pill.
        private val shouldHideAppPill = Flags.enableHandleMenuBelowHeader() && !shouldShowAppPill
        @VisibleForTesting val appPill = rootView.requireViewById<View>(R.id.app_pill)
        private val collapseMenuImage = appPill.requireViewById<ImageView>(R.id.collapse_menu_image)

        @VisibleForTesting
        val appIconView = appPill.requireViewById<ImageView>(R.id.application_icon)

        @VisibleForTesting
        val appNameView = appPill.requireViewById<MarqueedTextView>(R.id.application_name)

        // Windowing Pill.
        @VisibleForTesting
        val windowingPillView: WindowingPillView =
            rootView.requireViewById<WindowingPillView>(R.id.windowing_pill)

        // More Actions Pill.
        private val moreActionsPill = rootView.requireViewById<View>(R.id.more_actions_pill)
        private val appInfoBtn =
            moreActionsPill.requireViewById<HandleMenuActionButton>(R.id.app_info_button)
        private val screenshotBtn =
            moreActionsPill.requireViewById<HandleMenuActionButton>(R.id.screenshot_button)
        private val newWindowBtn =
            moreActionsPill.requireViewById<HandleMenuActionButton>(R.id.new_window_button)
        private val manageWindowBtn =
            moreActionsPill.requireViewById<HandleMenuActionButton>(R.id.manage_windows_button)
        private val changeAspectRatioBtn =
            moreActionsPill.requireViewById<HandleMenuActionButton>(R.id.change_aspect_ratio_button)
        private val gameControlsBtn =
            moreActionsPill.requireViewById<HandleMenuActionButton>(R.id.game_controls_button)

        // Restart Pill.
        private val restartPill = rootView.requireViewById<View>(R.id.handle_menu_restart_pill)
        private val restartBtn =
            restartPill.requireViewById<HandleMenuActionButton>(R.id.handle_menu_restart_button)

        // Open in Browser/App Pill.
        private val openInAppOrBrowserPill =
            rootView.requireViewById<View>(R.id.open_in_app_or_browser_pill)
        private val openInAppOrBrowserBtn =
            openInAppOrBrowserPill.requireViewById<HandleMenuActionButton>(
                R.id.open_in_app_or_browser_button
            )
        private val openByDefaultBtn =
            openInAppOrBrowserPill.requireViewById<ImageButton>(R.id.open_by_default_button)

        private val menuButtons =
            listOf(
                appInfoBtn,
                newWindowBtn,
                changeAspectRatioBtn,
                gameControlsBtn,
                restartBtn,
                manageWindowBtn,
                openByDefaultBtn,
                openInAppOrBrowserBtn,
                appPill,
            )

        private val decorThemeUtil = decorThemeUtilFactory.create(context)
        private val animator =
            HandleMenuAnimator(context, rootView, menuWidth, captionHeight.toFloat())

        private lateinit var style: MenuStyle

        var onOpenInAppOrBrowserClickListener: (() -> Unit)? = null
        var onOpenByDefaultClickListener: (() -> Unit)? = null
        var onCloseMenuClickListener: (() -> Unit)? = null
        var onOutsideTouchListener: ((Float, Float) -> Unit)? = null
        var onHandleMenuClicked: (() -> Unit)? = null

        init {
            windowingPillView.initialize(
                windowDecorationActions,
                desktopModeUiEventLogger,
                shouldShowDesktopModeButton,
                decorThemeUtilFactory,
                bubbleFeatureConfig,
                onPillItemClicked = { onHandleMenuClicked?.invoke() },
            )
            menuButtons.forEach { it.setOnClickListener(this) }
            rootView.setOnTouchListener { _, event ->
                if (event.actionMasked == ACTION_OUTSIDE) {
                    onOutsideTouchListener?.invoke(event.rawX, event.rawY)
                }
                return@setOnTouchListener true
            }
            ViewCompat.addOnUnhandledKeyEventListener(rootView) { _, event ->
                if (
                    event.keyCode == KeyEvent.KEYCODE_ESCAPE && event.action == KeyEvent.ACTION_UP
                ) {
                    onCloseMenuClickListener?.invoke()
                    true
                } else {
                    false
                }
            }
            rootView.viewTreeObserver.addOnWindowFocusChangeListener { hasFocus ->
                if (!hasFocus) {
                    onCloseMenuClickListener?.invoke()
                }
            }
        }

        override fun onClick(v: View) {
            when (v.id) {
                R.id.app_info_button -> {
                    windowDecorationActions.onOpenAppInfo(taskInfo)
                }
                R.id.new_window_button -> {
                    windowDecorationActions.onNewWindow(taskInfo.taskId)
                }
                R.id.change_aspect_ratio_button -> {
                    windowDecorationActions.onChangeAspectRatio(taskInfo)
                }
                R.id.game_controls_button -> {
                    windowDecorationActions.onLaunchGameControls(taskInfo)
                }
                R.id.handle_menu_restart_button -> {
                    windowDecorationActions.onRestart(taskInfo.taskId)
                }
                R.id.manage_windows_button -> {
                    windowDecorationActions.onManageWindows(taskInfo.taskId)
                }
                R.id.open_by_default_button -> {
                    onOpenByDefaultClickListener?.invoke()
                }
                R.id.open_in_app_or_browser_button -> {
                    onOpenInAppOrBrowserClickListener?.invoke()
                }
                R.id.app_pill -> {
                    onCloseMenuClickListener?.invoke()
                }
            }
            onHandleMenuClicked?.invoke()
        }

        /** Binds the menu views to the new data. */
        fun bind(taskInfo: RunningTaskInfo, shouldShowMoreActionsPill: Boolean) {
            this.taskInfo = taskInfo
            this.style = calculateMenuStyle(taskInfo)

            appPill.isGone = shouldHideAppPill
            if (!shouldHideAppPill) {
                bindAppInfoPill(style)
            }
            windowingPillView.isGone = !shouldShowWindowingPill
            if (shouldShowWindowingPill) {
                val isInSplitScreen = splitScreenController.isTaskInSplitScreen(taskInfo.taskId)
                windowingPillView.bind(taskInfo, isInSplitScreen)
            }
            moreActionsPill.isGone = !shouldShowMoreActionsPill
            if (shouldShowMoreActionsPill) {
                bindMoreActionsPill(style)
            }
            bindOpenInAppOrBrowserPill(style)
        }

        /** Sets the app's name. */
        fun setAppName(name: CharSequence) {
            appNameView.text = name
        }

        /** Sets the app's icon. */
        fun setAppIcon(icon: Bitmap) {
            appIconView.setImageBitmap(icon)
        }

        /** Animates the menu opening. */
        fun animateOpenMenu(shouldOpenBelowCaption: Boolean, onEnd: (() -> Unit)? = null) {
            if (Flags.enableHandleMenuBelowHeader() && shouldOpenBelowCaption) {
                animator.animateOpenMenuBelowCaption(onEnd)
            } else if (taskInfo.isFullscreen || taskInfo.isMultiWindow) {
                animator.animateCaptionHandleExpandToOpen(captionView, onEnd)
            } else {
                animator.animateCaptionHeaderExpandToOpen(captionView, onEnd)
            }
        }

        /** Animates the menu closing. */
        fun animateCloseMenu(shouldOpenBelowCaption: Boolean, onAnimFinish: () -> Unit) {
            if (Flags.enableHandleMenuBelowHeader() && shouldOpenBelowCaption) {
                animator.animateCloseMenuBelowHeader(onAnimFinish)
            } else if (taskInfo.isFullscreen || taskInfo.isMultiWindow) {
                animator.animateCollapseIntoHandleClose(captionView, onAnimFinish)
            } else {
                animator.animateCollapseIntoHeaderClose(captionView, onAnimFinish)
            }
        }

        /**
         * Checks whether a motion event falls inside this menu, and invokes a click of the collapse
         * button if needed. Note: should only be called when regular click detection doesn't work
         * because input is detected through the status bar layer with a global input monitor.
         */
        @Deprecated(
            "Handle menu can no longer overlap with status bar so input should be handled directly"
        )
        fun checkMotionEvent(ev: MotionEvent, inputPointLocal: PointF) {
            val inputInCollapseButton =
                pointInView(collapseMenuImage, inputPointLocal.x, inputPointLocal.y)
            val action = ev.actionMasked
            collapseMenuImage.isHovered = inputInCollapseButton && action != MotionEvent.ACTION_UP
            collapseMenuImage.isPressed = inputInCollapseButton && action == MotionEvent.ACTION_DOWN
            if (action == MotionEvent.ACTION_UP && inputInCollapseButton) {
                collapseMenuImage.performClick()
            }
        }

        private fun pointInView(v: View?, x: Float, y: Float): Boolean {
            return v != null && v.left <= x && v.right >= x && v.top <= y && v.bottom >= y
        }

        private fun calculateMenuStyle(taskInfo: RunningTaskInfo): MenuStyle {
            val colorScheme = decorThemeUtil.getColorScheme(taskInfo)
            return MenuStyle(
                backgroundColor = colorScheme.surfaceBright.toArgb(),
                textColor = colorScheme.onSurface.toArgb(),
            )
        }

        private fun bindAppInfoPill(style: MenuStyle) {
            appPill.background =
                LayerDrawable(
                    arrayOf(
                        appPill.background.apply { setTint(style.backgroundColor) },
                        createBackgroundDrawable(
                            color = style.textColor,
                            cornerRadius = iconButtonRippleRadius,
                            drawableInsets = DrawableInsets(),
                        ),
                    )
                )

            collapseMenuImage.imageTintList = ColorStateList.valueOf(style.textColor)
            appNameView.setTextColor(style.textColor)
            appNameView.startMarquee()
        }

        /** Update the split screen button (horizontal vs. vertical split) orientation. */
        fun updateSplitScreenButtonOrientation(configuration: Configuration) {
            if (shouldShowWindowingPill) {
                windowingPillView.updateSplitScreenButtonOrientation(configuration)
            }
        }

        private fun bindMoreActionsPill(style: MenuStyle) {
            moreActionsPill.background.setTint(style.backgroundColor)
            val buttons =
                arrayOf(
                    appInfoBtn to SHOULD_SHOW_APP_INFO_BUTTON,
                    screenshotBtn to SHOULD_SHOW_SCREENSHOT_BUTTON,
                    newWindowBtn to shouldShowNewWindowButton,
                    manageWindowBtn to shouldShowManageWindowsButton,
                    changeAspectRatioBtn to shouldShowChangeAspectRatioButton,
                    gameControlsBtn to shouldShowGameControlsButton,
                    restartBtn to shouldShowRestartButton,
                )
            val firstVisible = buttons.find { it.second }?.first
            val lastVisible = buttons.findLast { it.second }?.first

            buttons.forEach { (button, shouldShow) ->
                val topRadius = if (button == firstVisible) handleMenuCornerRadius.toFloat() else 0f
                val bottomRadius =
                    if (button == lastVisible) handleMenuCornerRadius.toFloat() else 0f
                button.apply {
                    isGone = !shouldShow
                    textView.apply {
                        setTextColor(style.textColor)
                        startMarquee()
                    }
                    iconView.imageTintList = ColorStateList.valueOf(style.textColor)
                    background =
                        createBackgroundDrawable(
                            color = style.textColor,
                            cornerRadius =
                                floatArrayOf(
                                    topRadius,
                                    topRadius,
                                    topRadius,
                                    topRadius,
                                    bottomRadius,
                                    bottomRadius,
                                    bottomRadius,
                                    bottomRadius,
                                ),
                            drawableInsets = DrawableInsets(),
                        )
                }
            }
            // The restart button is nested to show an error icon on the right. Update the
            // visibility of the parent view properly.
            restartPill.apply { isGone = !shouldShowRestartButton }
        }

        private fun bindOpenInAppOrBrowserPill(style: MenuStyle) {
            openInAppOrBrowserPill.apply {
                isGone = !shouldShowBrowserPill
                background.setTint(style.backgroundColor)
            }

            val btnText =
                if (appToWebData?.isBrowserApp == true) {
                    getString(R.string.open_in_app_text)
                } else {
                    getString(R.string.open_in_browser_text)
                }

            openInAppOrBrowserBtn.apply {
                contentDescription = btnText
                background =
                    createBackgroundDrawable(
                        color = style.textColor,
                        cornerRadius = handleMenuCornerRadius,
                        drawableInsets = DrawableInsets(),
                    )
                textView.apply {
                    text = btnText
                    setTextColor(style.textColor)
                    startMarquee()
                }
                iconView.imageTintList = ColorStateList.valueOf(style.textColor)
            }

            openByDefaultBtn.apply {
                isGone = appToWebData?.isBrowserApp == true || taskInfo.baseActivity == null
                imageTintList = ColorStateList.valueOf(style.textColor)
                background =
                    createBackgroundDrawable(
                        color = style.textColor,
                        cornerRadius = iconButtonRippleRadius,
                        drawableInsets = iconButtonDrawableInsetEnd,
                    )
            }
        }

        private fun getString(@StringRes resId: Int): String = context.resources.getString(resId)

        /** Request focus on the first focusable element in the menu. */
        fun requestMenuFocus(): Boolean {
            return when {
                !shouldHideAppPill && appPill.visibility == View.VISIBLE -> {
                    appPill.postIfNeeded { appPill.requestFocus() }
                    true
                }
                shouldShowWindowingPill && windowingPillView.visibility == View.VISIBLE -> {
                    windowingPillView.postIfNeeded { windowingPillView.requestButtonFocus() }
                    true
                }
                else -> false
            }
        }

        private fun View.postIfNeeded(action: () -> Unit) {
            if (!isAttachedToWindow) {
                addOnAttachStateChangeListener(
                    object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            post(action)
                            removeOnAttachStateChangeListener(this)
                        }

                        override fun onViewDetachedFromWindow(v: View) {}
                    }
                )
            } else {
                post(action)
            }
        }

        private data class MenuStyle(
            @ColorInt val backgroundColor: Int,
            @ColorInt val textColor: Int,
        )
    }

    /** Data for App-to-Web feature. */
    data class AppToWebData(val isBrowserApp: Boolean, val openInAppOrBrowserIntent: Intent?)

    companion object {
        private const val TAG = "HandleMenu"
        private const val SHOULD_SHOW_SCREENSHOT_BUTTON = false
        private const val SHOULD_SHOW_APP_INFO_BUTTON = true

        /**
         * Returns whether the aspect ratio button should be shown for the task. It usually means
         * that the task is on a large screen with ignore-orientation-request.
         */
        fun shouldShowChangeAspectRatioButton(taskInfo: RunningTaskInfo): Boolean =
            taskInfo.appCompatTaskInfo.eligibleForUserAspectRatioButton() &&
                taskInfo.windowingMode == WindowConfiguration.WINDOWING_MODE_FULLSCREEN

        /** Returns whether the game controls button should be shown for the task. */
        fun shouldShowGameControlsButton(context: Context, taskInfo: RunningTaskInfo): Boolean =
            GameControlsHelper.shouldShowGameControlsButton(context, taskInfo)

        /**
         * Returns whether the restart button should be shown for the task. It usually means that
         * the task has moved to a different display.
         */
        fun shouldShowRestartButton(taskInfo: RunningTaskInfo): Boolean =
            taskInfo.appCompatTaskInfo.isRestartMenuEnabledForDisplayMove
    }

    /** Factory to create a new [HandleMenu]. */
    object HandleMenuFactory {
        @JvmOverloads
        fun create(
            @ShellMainThread mainDispatcher: CoroutineDispatcher,
            @ShellMainThread mainScope: CoroutineScope,
            context: Context,
            taskInfo: RunningTaskInfo,
            parentSurface: SurfaceControl,
            display: Display,
            windowManagerWrapper: WindowManagerWrapper,
            windowDecorationActions: WindowDecorationActions,
            taskResourceLoader: WindowDecorTaskResourceLoader,
            layoutResId: Int,
            splitScreenController: SplitScreenController,
            shouldShowAppPill: Boolean,
            shouldShowWindowingPill: Boolean,
            shouldShowNewWindowButton: Boolean,
            shouldShowManageWindowsButton: Boolean,
            shouldShowChangeAspectRatioButton: Boolean,
            shouldShowGameControlsButton: Boolean,
            shouldShowDesktopModeButton: Boolean,
            shouldShowRestartButton: Boolean,
            shouldOffsetMenuBelowCaption: Boolean,
            appToWebData: AppToWebData?,
            desktopModeUiEventLogger: DesktopModeUiEventLogger,
            captionView: View,
            captionWidth: Int,
            captionHeight: Int,
            captionX: Int,
            captionY: Int,
            decorThemeUtilFactory: DecorThemeUtil.Factory,
            bubbleFeatureConfig: BubbleFeatureConfig,
            surfaceControlBuilderSupplier: () -> SurfaceControl.Builder = {
                SurfaceControl.Builder()
            },
            surfaceControlTransactionSupplier: () -> SurfaceControl.Transaction = {
                SurfaceControl.Transaction()
            },
            surfaceControlViewHostFactory: SurfaceControlViewHostFactory =
                object : SurfaceControlViewHostFactory {},
        ): HandleMenu =
            HandleMenu(
                mainDispatcher,
                mainScope,
                context,
                taskInfo,
                parentSurface,
                display,
                parentDecor = null,
                windowManagerWrapper,
                windowDecorationActions,
                taskResourceLoader,
                layoutResId,
                splitScreenController,
                shouldShowAppPill,
                shouldShowWindowingPill,
                shouldShowNewWindowButton,
                shouldShowManageWindowsButton,
                shouldShowChangeAspectRatioButton,
                shouldShowGameControlsButton,
                shouldShowDesktopModeButton,
                shouldShowRestartButton,
                shouldOffsetMenuBelowCaption,
                appToWebData,
                desktopModeUiEventLogger,
                captionView,
                captionWidth,
                captionHeight,
                captionX,
                captionY,
                surfaceControlBuilderSupplier,
                surfaceControlTransactionSupplier,
                surfaceControlViewHostFactory,
                decorThemeUtilFactory,
                bubbleFeatureConfig,
            )

        @Deprecated("Handle menu should no longer have reference to window decoration")
        @JvmOverloads
        fun create(
            @ShellMainThread mainDispatcher: CoroutineDispatcher,
            @ShellMainThread mainScope: CoroutineScope,
            parentDecor: DesktopModeWindowDecoration,
            windowManagerWrapper: WindowManagerWrapper,
            windowDecorationActions: WindowDecorationActions,
            taskResourceLoader: WindowDecorTaskResourceLoader,
            layoutResId: Int,
            splitScreenController: SplitScreenController,
            shouldShowWindowingPill: Boolean,
            shouldShowNewWindowButton: Boolean,
            shouldShowManageWindowsButton: Boolean,
            shouldShowChangeAspectRatioButton: Boolean,
            shouldShowGameControlsButton: Boolean,
            shouldShowDesktopModeButton: Boolean,
            shouldShowRestartButton: Boolean,
            appToWebData: AppToWebData?,
            desktopModeUiEventLogger: DesktopModeUiEventLogger,
            captionView: View,
            captionWidth: Int,
            captionHeight: Int,
            captionX: Int,
            captionY: Int,
            decorThemeUtilFactory: DecorThemeUtil.Factory,
            bubbleFeatureConfig: BubbleFeatureConfig,
            surfaceControlBuilderSupplier: () -> SurfaceControl.Builder = {
                SurfaceControl.Builder()
            },
            surfaceControlTransactionSupplier: () -> SurfaceControl.Transaction = {
                SurfaceControl.Transaction()
            },
            surfaceControlViewHostFactory: SurfaceControlViewHostFactory =
                object : SurfaceControlViewHostFactory {},
        ): HandleMenu =
            HandleMenu(
                mainDispatcher,
                mainScope,
                parentDecor.mDecorWindowContext,
                parentDecor.mTaskInfo,
                parentDecor.mDecorationContainerSurface,
                parentDecor.mDisplay,
                parentDecor,
                windowManagerWrapper,
                windowDecorationActions,
                taskResourceLoader,
                layoutResId,
                splitScreenController,
                shouldShowAppPill = true,
                shouldShowWindowingPill,
                shouldShowNewWindowButton,
                shouldShowManageWindowsButton,
                shouldShowChangeAspectRatioButton,
                shouldShowGameControlsButton,
                shouldShowDesktopModeButton,
                shouldShowRestartButton,
                /* shouldOffsetMenuBelowCaption= */ false,
                appToWebData,
                desktopModeUiEventLogger,
                captionView,
                captionWidth,
                captionHeight,
                captionX,
                captionY,
                surfaceControlBuilderSupplier,
                surfaceControlTransactionSupplier,
                surfaceControlViewHostFactory,
                decorThemeUtilFactory,
                bubbleFeatureConfig,
            )
    }
}
