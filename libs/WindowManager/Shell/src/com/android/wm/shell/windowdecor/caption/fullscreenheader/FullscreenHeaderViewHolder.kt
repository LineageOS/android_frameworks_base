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
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.View.OnLongClickListener
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.window.DesktopModeFlags
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.postDelayed
import androidx.core.view.setPadding
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.InputMethod
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum.A11Y_ACTION_EXIT_FULLSCREEN
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum.A11Y_ACTION_RESIZE_LEFT
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum.A11Y_ACTION_RESIZE_RIGHT
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum.A11Y_APP_WINDOW_CLOSE_BUTTON
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum.A11Y_APP_WINDOW_MINIMIZE_BUTTON
import com.android.wm.shell.shared.FocusTransitionListener
import com.android.wm.shell.shared.desktopmode.DesktopModeTransitionSource
import com.android.wm.shell.transition.FocusTransitionObserver
import com.android.wm.shell.windowdecor.MaximizeButtonView
import com.android.wm.shell.windowdecor.WindowDecorLinearLayout
import com.android.wm.shell.windowdecor.WindowDecorationActions
import com.android.wm.shell.windowdecor.caption.OccludingElement
import com.android.wm.shell.windowdecor.caption.WindowDecorationViewHolder
import com.android.wm.shell.windowdecor.caption.customizable.HeaderState
import com.android.wm.shell.windowdecor.caption.customizable.HeaderStyle
import com.android.wm.shell.windowdecor.caption.customizable.HeaderThemeResolver
import com.android.wm.shell.windowdecor.caption.util.HeaderDimensions
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.Theme
import com.android.wm.shell.windowdecor.common.createFocusableBackgroundDrawable
import com.android.wm.shell.windowdecor.extension.identityHashCode
import com.android.wm.shell.windowdecor.extension.isRtl
import com.android.wm.shell.windowdecor.extension.setDimensions
import com.android.wm.shell.windowdecor.extension.throttleFirstClicks

/**
 * A desktop mode window decoration used when the window is fullscreen. It hosts finer controls such
 * as a close window button and an "app info" section to pull up additional controls.
 */
class FullscreenHeaderViewHolder(
    private val context: Context,
    windowDecorationActions: WindowDecorationActions,
    gestureInterceptor: WindowDecorLinearLayout.GestureInterceptor,
    private val onLongClickListener: OnLongClickListener,
    onCaptionGenericMotionListener: View.OnGenericMotionListener,
    onExitFullscreenHoverAnimationFinishedListener: () -> Unit,
    private val desktopModeUiEventLogger: DesktopModeUiEventLogger,
    private val dimensions: HeaderDimensions,
    private val focusTransitionObserver: FocusTransitionObserver,
    decorThemeUtilFactory: DecorThemeUtil.Factory,
) : WindowDecorationViewHolder<FullscreenHeaderViewHolder.HeaderData>() {

    data class HeaderData(
        val taskInfo: RunningTaskInfo,
        val hasGlobalFocus: Boolean,
        val enableMaximizeLongClick: Boolean,
        val isCaptionVisible: Boolean,
        val inFullImmersiveState: Boolean = false,
    ) : Data()

    private var isTaskInFullImmersiveState: Boolean = false

    private val decorThemeUtil = decorThemeUtilFactory.create(context)
    private val lightColors = dynamicLightColorScheme(context)
    private val darkColors = dynamicDarkColorScheme(context)

    override val rootView =
        LayoutInflater.from(context).inflate(R.layout.desktop_mode_fullscreen_header, null)
            as WindowDecorLinearLayout
    private val captionView: WindowDecorLinearLayout =
        rootView.requireViewById(R.id.desktop_mode_caption)
    private val captionHandle: View = rootView.requireViewById(R.id.caption_handle)
    private val openMenuButton: View = rootView.requireViewById(R.id.open_menu_button)
    private val closeWindowButton: ImageButton = rootView.requireViewById(R.id.close_window)
    private val expandMenuButton: ImageButton = rootView.requireViewById(R.id.expand_menu_button)
    // Reuse MaximizeButtonView to open layout menu on hover
    private val exitFullscreenButtonView: MaximizeButtonView =
        rootView.requireViewById(R.id.exit_fullscreen_button_view)
    private val exitFullscreenWindowButton: ImageButton =
        exitFullscreenButtonView.requireViewById(R.id.maximize_window)
    private val minimizeWindowButton: ImageButton = rootView.requireViewById(R.id.minimize_window)
    private val appNameTextView: TextView = rootView.requireViewById(R.id.application_name)
    private val appIconImageView: ImageView = rootView.requireViewById(R.id.application_icon)
    private val expandMenuErrorImageView: ImageView =
        rootView.requireViewById(R.id.expand_menu_error)

    private val animator = FullscreenHeaderAnimator(captionView)

    /** The width of the exit fullscreen button view. */
    val exitFullscreenButtonWidth: Int
        get() = exitFullscreenButtonView.width

    private val a11yAnnounceTextExitFullscreen: String =
        context.getString(R.string.fullscreen_header_talkback_action_exit_fullscreen_button_text)
    private val a11yAnnounceTextExitImmersive: String =
        context.getString(R.string.fullscreen_header_talkback_action_exit_immersive_button_text)
    private val a11yAnnounceTextMinimizing: String =
        context.getString(R.string.desktop_mode_talkback_state_minimizing)
    private val a11yAnnounceTextClosing: String =
        context.getString(R.string.desktop_mode_talkback_state_closing)
    private var a11yAnnounceTextFocused: String? = null
    private var a11yAnnounceTextNotFocused: String? = null

    private lateinit var currentTaskInfo: RunningTaskInfo

    // Cache for binding data to optimize layout passes
    private var lastHeaderState: HeaderState? = null

    init {
        if (Flags.enableNoDropCursorOnFullscreenCaptionDrag()) {
            captionView.setGestureInterceptor(gestureInterceptor)
        }

        rootView.setHoverChangeListener {
            windowDecorationActions.onCaptionHoveredChanged(currentTaskInfo.taskId)
        }

        closeWindowButton.throttleFirstClicks(CLICK_DELAY) { v ->
            windowDecorationActions.onClose(currentTaskInfo)
        }
        exitFullscreenWindowButton.throttleFirstClicks(CLICK_DELAY) { v ->
            if (isTaskInFullImmersiveState) {
                windowDecorationActions.onImmersiveOrRestore(currentTaskInfo)
            } else {
                windowDecorationActions.onToDesktop(
                    currentTaskInfo.taskId,
                    DesktopModeTransitionSource.FULLSCREEN_HEADER,
                )
            }
        }
        if (!Flags.enableHideMinimizeButtonInFullscreen()) {
            minimizeWindowButton.throttleFirstClicks(CLICK_DELAY) { v ->
                windowDecorationActions.onMinimize(currentTaskInfo)
            }
        }
        openMenuButton.throttleFirstClicks(CLICK_DELAY) { v ->
            windowDecorationActions.onOpenHandleMenu(currentTaskInfo.taskId)
        }

        exitFullscreenWindowButton.setOnGenericMotionListener(onCaptionGenericMotionListener)
        exitFullscreenWindowButton.onLongClickListener = onLongClickListener
        exitFullscreenButtonView.onHoverAnimationFinishedListener =
            onExitFullscreenHoverAnimationFinishedListener

        // Bind the header dimensions to the views
        if (Flags.enableHideMinimizeButtonInFullscreen()) {
            closeWindowButton.setDimensions(
                width = dimensions.windowControlButtonSize,
                height = dimensions.windowControlButtonSize,
            )
            closeWindowButton.setPadding(dimensions.windowControlButtonPadding)
        } else {
            listOf(minimizeWindowButton, closeWindowButton).forEach { button ->
                button.setDimensions(
                    width = dimensions.windowControlButtonSize,
                    height = dimensions.windowControlButtonSize,
                )
                button.setPadding(dimensions.windowControlButtonPadding)
            }
        }
        exitFullscreenButtonView.setDimensions(
            width = dimensions.windowControlButtonSize,
            height = dimensions.windowControlButtonSize,
            padding = dimensions.windowControlButtonPadding,
        )

        if (Flags.enableHideMinimizeButtonInFullscreen()) {
            minimizeWindowButton.isGone = true
        }

        val a11yActionSnapLeft =
            AccessibilityAction(
                R.id.action_snap_left,
                context.getString(R.string.desktop_mode_a11y_action_snap_left),
            )
        val a11yActionSnapRight =
            AccessibilityAction(
                R.id.action_snap_right,
                context.getString(R.string.desktop_mode_a11y_action_snap_right),
            )
        val a11yActionExitFullscreen =
            AccessibilityAction(
                R.id.action_exit_fullscreen,
                context.getString(R.string.desktop_mode_a11y_action_exit_fullscreen),
            )

        captionHandle.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfo,
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(a11yActionSnapLeft)
                    info.addAction(a11yActionSnapRight)
                    info.addAction(a11yActionExitFullscreen)
                    info.liveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                    info.isScreenReaderFocusable = false
                }

                override fun performAccessibilityAction(
                    host: View,
                    action: Int,
                    args: Bundle?,
                ): Boolean {
                    when (action) {
                        R.id.action_snap_left -> {
                            desktopModeUiEventLogger.log(currentTaskInfo, A11Y_ACTION_RESIZE_LEFT)
                            windowDecorationActions.onLeftSnap(
                                currentTaskInfo.taskId,
                                InputMethod.ACCESSIBILITY,
                            )
                        }
                        R.id.action_snap_right -> {
                            desktopModeUiEventLogger.log(currentTaskInfo, A11Y_ACTION_RESIZE_RIGHT)
                            windowDecorationActions.onRightSnap(
                                currentTaskInfo.taskId,
                                InputMethod.ACCESSIBILITY,
                            )
                        }
                        R.id.action_exit_fullscreen -> {
                            desktopModeUiEventLogger.log(
                                currentTaskInfo,
                                A11Y_ACTION_EXIT_FULLSCREEN,
                            )
                            if (
                                Flags.enableFullscreenImmersiveSupport() &&
                                    isTaskInFullImmersiveState
                            ) {
                                windowDecorationActions.onImmersiveOrRestore(currentTaskInfo)
                            } else {
                                windowDecorationActions.onToDesktop(
                                    currentTaskInfo.taskId,
                                    DesktopModeTransitionSource.FULLSCREEN_HEADER,
                                )
                            }
                        }
                    }

                    return super.performAccessibilityAction(host, action, args)
                }
            }
        exitFullscreenWindowButton.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfo,
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(AccessibilityAction.ACTION_CLICK)
                    info.addAction(a11yActionSnapLeft)
                    info.addAction(a11yActionSnapRight)
                    info.addAction(a11yActionExitFullscreen)
                    host.isClickable = true
                }

                override fun performAccessibilityAction(
                    host: View,
                    action: Int,
                    args: Bundle?,
                ): Boolean {
                    when (action) {
                        AccessibilityAction.ACTION_CLICK.id -> {
                            // clear focus before clicking so that focus can be captured by resize
                            // veil, which is necessary due to a race condition bug where after
                            // clicking maximize, a11y focus wouldn't go back to maximize button
                            host.clearFocus()
                            host.clearAccessibilityFocus()
                            host.requestFocus()
                            desktopModeUiEventLogger.log(
                                currentTaskInfo,
                                DesktopModeUiEventLogger.DesktopUiEventEnum
                                    .A11Y_ACTION_EXIT_FULLSCREEN,
                            )
                            captionHandle.stateDescription =
                                if (
                                    Flags.enableFullscreenImmersiveSupport() &&
                                        isTaskInFullImmersiveState
                                ) {
                                    a11yAnnounceTextExitImmersive
                                } else {
                                    a11yAnnounceTextExitFullscreen
                                }
                        }
                        R.id.action_snap_left -> {
                            desktopModeUiEventLogger.log(currentTaskInfo, A11Y_ACTION_RESIZE_LEFT)
                            windowDecorationActions.onLeftSnap(
                                currentTaskInfo.taskId,
                                InputMethod.ACCESSIBILITY,
                            )
                        }
                        R.id.action_snap_right -> {
                            desktopModeUiEventLogger.log(currentTaskInfo, A11Y_ACTION_RESIZE_RIGHT)
                            windowDecorationActions.onRightSnap(
                                currentTaskInfo.taskId,
                                InputMethod.ACCESSIBILITY,
                            )
                        }
                        R.id.action_exit_fullscreen -> {
                            desktopModeUiEventLogger.log(
                                currentTaskInfo,
                                A11Y_ACTION_EXIT_FULLSCREEN,
                            )
                            if (
                                Flags.enableFullscreenImmersiveSupport() &&
                                    isTaskInFullImmersiveState
                            ) {
                                windowDecorationActions.onImmersiveOrRestore(currentTaskInfo)
                            } else {
                                windowDecorationActions.onToDesktop(
                                    currentTaskInfo.taskId,
                                    DesktopModeTransitionSource.FULLSCREEN_HEADER,
                                )
                            }
                        }
                    }

                    return super.performAccessibilityAction(host, action, args)
                }
            }

        closeWindowButton.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun performAccessibilityAction(
                    host: View,
                    action: Int,
                    args: Bundle?,
                ): Boolean {
                    when (action) {
                        AccessibilityAction.ACTION_CLICK.id -> {
                            captionHandle.stateDescription = a11yAnnounceTextClosing
                            desktopModeUiEventLogger.log(
                                currentTaskInfo,
                                A11Y_APP_WINDOW_CLOSE_BUTTON,
                            )
                        }
                    }

                    return super.performAccessibilityAction(host, action, args)
                }
            }

        minimizeWindowButton.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun performAccessibilityAction(
                    host: View,
                    action: Int,
                    args: Bundle?,
                ): Boolean {
                    when (action) {
                        AccessibilityAction.ACTION_CLICK.id -> {
                            captionHandle.stateDescription = a11yAnnounceTextMinimizing
                            desktopModeUiEventLogger.log(
                                currentTaskInfo,
                                A11Y_APP_WINDOW_MINIMIZE_BUTTON,
                            )
                        }
                    }

                    return super.performAccessibilityAction(host, action, args)
                }
            }

        // Update a11y announcement to say "double tap to open menu"
        ViewCompat.replaceAccessibilityAction(
            openMenuButton,
            AccessibilityActionCompat.ACTION_CLICK,
            context.getString(R.string.app_handle_chip_accessibility_announce),
            null,
        )

        // Update a11y announcement to say "double tap to minimize app window"
        ViewCompat.replaceAccessibilityAction(
            minimizeWindowButton,
            AccessibilityActionCompat.ACTION_CLICK,
            context.getString(R.string.app_header_talkback_action_minimize_button_text),
            null,
        )

        // Update a11y announcement to say "double tap to close app window"
        ViewCompat.replaceAccessibilityAction(
            closeWindowButton,
            AccessibilityActionCompat.ACTION_CLICK,
            context.getString(R.string.app_header_talkback_action_close_button_text),
            null,
        )
    }

    override fun bindData(data: HeaderData) {
        bindData(
            data.taskInfo,
            data.hasGlobalFocus,
            data.isCaptionVisible,
            data.enableMaximizeLongClick,
            data.inFullImmersiveState,
        )
    }

    /** Announces app window name as "focused" via Talkback */
    private fun updateA11yFocus(isFocused: Boolean) {
        captionHandle.stateDescription =
            if (isFocused) {
                a11yAnnounceTextFocused
            } else {
                a11yAnnounceTextNotFocused
            }
    }

    /** Sets the app's name in the header. */
    override fun setAppName(name: CharSequence) {
        appNameTextView.text = name
        populateA11yStrings(name)
    }

    /** Populates string variables from string templates which rely on app name */
    private fun populateA11yStrings(name: CharSequence) {
        openMenuButton.contentDescription =
            context.getString(R.string.desktop_mode_header_chip_text, name)

        closeWindowButton.contentDescription = context.getString(R.string.close_button_text, name)
        minimizeWindowButton.contentDescription =
            context.getString(R.string.minimize_button_text, name)
        exitFullscreenWindowButton.contentDescription =
            if (Flags.enableFullscreenImmersiveSupport() && isTaskInFullImmersiveState) {
                context.getString(R.string.exit_immersive_button_text, name)
            } else {
                context.getString(R.string.exit_fullscreen_button_text, name)
            }

        a11yAnnounceTextFocused =
            context.getString(R.string.desktop_mode_talkback_state_focused, name)
        a11yAnnounceTextNotFocused =
            context.getString(R.string.desktop_mode_talkback_state_not_focused, name)
    }

    /** Sets the app's icon in the header. */
    fun setAppIcon(icon: Bitmap) {
        appIconImageView.setImageBitmap(icon)
    }

    private fun bindData(
        taskInfo: RunningTaskInfo,
        hasGlobalFocus: Boolean,
        isCaptionVisible: Boolean,
        enableMaximizeLongClick: Boolean,
        inFullImmersiveState: Boolean,
    ) {
        currentTaskInfo = taskInfo
        isTaskInFullImmersiveState = inFullImmersiveState
        if (Flags.enableFullscreenImmersiveSupport()) {
            val name = appNameTextView.text ?: ""
            populateA11yStrings(name)
        }
        val strokeWidth =
            context.resources.getDimensionPixelSize(R.dimen.desktop_mode_button_focus_stroke_width)
        val headerState =
            HeaderThemeResolver.getHeaderState(
                taskInfo,
                hasGlobalFocus,
                decorThemeUtil.getAppTheme(taskInfo),
            )
        val headerStyle = HeaderThemeResolver.getHeaderStyle(headerState, lightColors, darkColors)

        if (Flags.enableFullscreenHeaderAnimation()) {
            animator.animateVisibilityChange(isCaptionVisible)
        } else if (DesktopModeFlags.ENABLE_DESKTOP_APP_HANDLE_ANIMATION.isTrue()) {
            setCaptionVisibility(isCaptionVisible)
        }

        val isRestartMenuEnabled = taskInfo.appCompatTaskInfo.isRestartMenuEnabledForDisplayMove

        updateA11yFocus(hasGlobalFocus)

        // Caption Background
        when (val background = headerStyle.background) {
            is HeaderStyle.Background.Opaque -> {
                captionView.setBackgroundColor(background.color)
            }
            HeaderStyle.Background.Transparent -> {
                captionView.setBackgroundColor(Color.TRANSPARENT)
            }
        }

        // Caption Foreground
        val foregroundColor = headerStyle.foreground.color
        val foregroundAlpha = headerStyle.foreground.opacity
        val colorStateList = ColorStateList.valueOf(foregroundColor).withAlpha(foregroundAlpha)

        // App chip
        openMenuButton.apply {
            expandMenuButton.imageTintList = colorStateList
            expandMenuErrorImageView.visibility =
                if (isRestartMenuEnabled) View.VISIBLE else View.GONE
            appNameTextView.apply {
                isVisible = true
                setTextColor(colorStateList)
                maxWidth =
                    if (isRestartMenuEnabled) {
                        dimensions.appNameMaxWidth -
                            dimensions.expandMenuErrorImageWidth -
                            dimensions.expandMenuErrorImageMargin
                    } else {
                        dimensions.appNameMaxWidth
                    }
            }
            appIconImageView.imageAlpha = foregroundAlpha
            defaultFocusHighlightEnabled = false
        }
        // Minimize button
        minimizeWindowButton.imageTintList = colorStateList
        // Close button
        closeWindowButton.imageTintList = colorStateList

        if (Flags.enableFullscreenImmersiveSupport()) {
            if (!enableMaximizeLongClick) {
                exitFullscreenButtonView.cancelHoverAnimation()
            }
            exitFullscreenButtonView.hoverDisabled = !enableMaximizeLongClick
            exitFullscreenWindowButton.onLongClickListener =
                if (enableMaximizeLongClick) {
                    onLongClickListener
                } else {
                    // Disable long-click to open layout menu when in immersive.
                    null
                }
        } else {
            exitFullscreenButtonView.hoverDisabled = false
            exitFullscreenWindowButton.onLongClickListener = onLongClickListener
        }

        // Heavy operations that should only be run when there is a relevant change in header state
        if (lastHeaderState != headerState) {
            openMenuButton.background =
                createFocusableBackgroundDrawable(
                    color = foregroundColor,
                    cornerRadius = dimensions.windowControlButtonCornerRadius,
                    drawableInsets = dimensions.appChipBackgroundInsets,
                    strokeWidth = strokeWidth,
                )
            minimizeWindowButton.background =
                createFocusableBackgroundDrawable(
                    color = foregroundColor,
                    cornerRadius = dimensions.windowControlButtonCornerRadius,
                    drawableInsets = dimensions.windowControlButtonBackgroundInsets,
                    strokeWidth = strokeWidth,
                )
            exitFullscreenButtonView.apply {
                setAnimationTints(
                    darkMode = headerState.appTheme == Theme.DARK,
                    iconForegroundColor = colorStateList,
                    baseForegroundColor = foregroundColor,
                    backgroundDrawable =
                        createFocusableBackgroundDrawable(
                            color = foregroundColor,
                            cornerRadius = dimensions.windowControlButtonCornerRadius,
                            drawableInsets = dimensions.windowControlButtonBackgroundInsets,
                            strokeWidth = strokeWidth,
                        ),
                )
                setIcon(R.drawable.decor_desktop_mode_immersive_or_maximize_exit_button_dark)
            }
            closeWindowButton.background =
                createFocusableBackgroundDrawable(
                    color = foregroundColor,
                    cornerRadius = dimensions.windowControlButtonCornerRadius,
                    drawableInsets = dimensions.windowControlButtonBackgroundInsets,
                    strokeWidth = strokeWidth,
                )

            lastHeaderState = headerState
        }
    }

    private fun setCaptionVisibility(visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.GONE
        captionView.visibility = v
    }

    private fun rotateIcon(orientation: Float) {
        expandMenuButton.rotation = orientation
    }

    override fun onHandleMenuOpened() {
        // TODO: b/479397730 - Add icon orientation switch animation
        if (Flags.enableHandleMenuBelowHeader()) {
            rotateIcon(CLOSE_MENU_ICON_ORIENTATION)
        }
    }

    override fun onHandleMenuClosed() {
        // TODO: b/479397730 - Add icon orientation switch animation
        if (Flags.enableHandleMenuBelowHeader()) {
            rotateIcon(OPEN_MENU_ICON_ORIENTATION)
        }
        openMenuButton.requestFocus()
    }

    fun onExitFullscreenWindowHoverExit() {
        exitFullscreenButtonView.cancelHoverAnimation()
    }

    fun onExitFullscreenWindowHoverEnter() {
        if (FocusTransitionListener.isDisplayLocalIsFocusedMigrationEnabled()) {
            if (!focusTransitionObserver.isFocusedOnDisplay(currentTaskInfo)) return
        } else {
            if (!currentTaskInfo.isFocused) return
        }
        exitFullscreenButtonView.startHoverAnimation()
    }

    fun runOnAppChipGlobalLayout(runnable: () -> Unit) {
        // Wait for app chip to be inflated before notifying repository.
        openMenuButton.post { runnable() }
    }

    fun getAppChipLocationInWindow(): Rect {
        val appChipBoundsInWindow = IntArray(2)
        openMenuButton.getLocationInWindow(appChipBoundsInWindow)

        return Rect(
            /* left = */ appChipBoundsInWindow[0],
            /* top = */ appChipBoundsInWindow[1],
            /* right = */ appChipBoundsInWindow[0] + openMenuButton.width,
            /* bottom = */ appChipBoundsInWindow[1] + openMenuButton.height,
        )
    }

    /** Returns the position of the handle menu on the screen relative to the caption bounds. */
    fun getOpenMenuButtonBounds(): Rect {
        return Rect().apply { openMenuButton.getBoundsInWindow(this, /* clipToParent= */ false) }
    }

    fun requestAccessibilityFocus() {
        // Slight delay so that after maximizing, everything has settled before resetting focus
        exitFullscreenWindowButton.postDelayed(250) {
            exitFullscreenWindowButton.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED)
        }
    }

    val isExitFullscreenButtonFocused: Boolean
        get() = exitFullscreenWindowButton.hasFocus()

    fun focusExitFullscreenButton() {
        exitFullscreenWindowButton.requestFocus()
    }

    /** Returns the current position of the exit fullscreen button relative to the caption. */
    fun getExitFullscreenButtonPosition(): IntArray {
        val exitFullscreenButtonLocation = IntArray(2)
        exitFullscreenWindowButton.getLocationInWindow(exitFullscreenButtonLocation)
        return exitFullscreenButtonLocation
    }

    fun getOccludingElements(): List<OccludingElement> {
        val startWidth =
            if (context.isRtl) {
                rootView.width - openMenuButton.left
            } else {
                openMenuButton.right
            }

        val rightEdge = rootView.width
        val leftMostRightButton =
            if (minimizeWindowButton.isVisible) minimizeWindowButton else exitFullscreenButtonView
        val endWidth =
            if (context.isRtl) {
                leftMostRightButton.right
            } else {
                rightEdge - leftMostRightButton.left
            }

        return listOf(
            OccludingElement(startWidth, OccludingElement.Alignment.START),
            OccludingElement(endWidth, OccludingElement.Alignment.END),
        )
    }

    override fun setTaskFocusState(taskFocusState: Boolean) {
        rootView.setTaskFocusState(taskFocusState)
    }

    override fun close() {
        animator.cancel()
        // Should not fire long press events after closing the window decoration.
        exitFullscreenWindowButton.cancelLongPress()
    }

    @OptIn(ExperimentalStdlibApi::class)
    override fun toString(): String {
        return "FullscreenHeaderViewHolder(rootView=${rootView.identityHashCode.toHexString()})"
    }

    companion object {
        private const val CLICK_DELAY: Long = 500
        private const val OPEN_MENU_ICON_ORIENTATION = 0F
        private const val CLOSE_MENU_ICON_ORIENTATION = 180F
    }

    /** Factory for creating [FullscreenHeaderViewHolder] instances. */
    interface Factory {
        fun create(
            context: Context,
            windowDecorationActions: WindowDecorationActions,
            gestureInterceptor: WindowDecorLinearLayout.GestureInterceptor,
            onLongClickListener: OnLongClickListener,
            onCaptionGenericMotionListener: View.OnGenericMotionListener,
            onExitFullscreenHoverAnimationFinishedListener: () -> Unit,
            desktopModeUiEventLogger: DesktopModeUiEventLogger,
            dimensions: HeaderDimensions,
            focusTransitionObserver: FocusTransitionObserver,
            decorThemeUtilFactory: DecorThemeUtil.Factory,
        ): FullscreenHeaderViewHolder
    }

    /** The default factory for creating [FullscreenHeaderViewHolder] instances. */
    class DefaultFactory : Factory {
        override fun create(
            context: Context,
            windowDecorationActions: WindowDecorationActions,
            gestureInterceptor: WindowDecorLinearLayout.GestureInterceptor,
            onLongClickListener: OnLongClickListener,
            onCaptionGenericMotionListener: View.OnGenericMotionListener,
            onExitFullscreenHoverAnimationFinishedListener: () -> Unit,
            desktopModeUiEventLogger: DesktopModeUiEventLogger,
            dimensions: HeaderDimensions,
            focusTransitionObserver: FocusTransitionObserver,
            decorThemeUtilFactory: DecorThemeUtil.Factory,
        ): FullscreenHeaderViewHolder =
            FullscreenHeaderViewHolder(
                context,
                windowDecorationActions,
                gestureInterceptor,
                onLongClickListener,
                onCaptionGenericMotionListener,
                onExitFullscreenHoverAnimationFinishedListener,
                desktopModeUiEventLogger,
                dimensions,
                focusTransitionObserver,
                decorThemeUtilFactory,
            )
    }
}
