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

import android.annotation.ColorInt
import android.annotation.DrawableRes
import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.View.OnLongClickListener
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.window.DesktopExperienceFlags
import android.window.DesktopModeFlags
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.withStyledAttributes
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.isVisible
import androidx.core.view.marginStart
import androidx.core.view.postDelayed
import androidx.core.view.setPadding
import com.android.internal.R.color.materialColorOnSecondaryContainer
import com.android.internal.R.color.materialColorOnSurface
import com.android.internal.R.color.materialColorSecondaryContainer
import com.android.internal.R.color.materialColorSurfaceContainerHigh
import com.android.internal.R.color.materialColorSurfaceContainerLow
import com.android.internal.R.color.materialColorSurfaceDim
import com.android.internal.util.FrameworkStatsLog
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.InputMethod
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum.A11Y_ACTION_MAXIMIZE_RESTORE
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum.A11Y_ACTION_RESIZE_LEFT
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum.A11Y_ACTION_RESIZE_RIGHT
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum.A11Y_APP_WINDOW_CLOSE_BUTTON
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum.A11Y_APP_WINDOW_MAXIMIZE_RESTORE_BUTTON
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum.A11Y_APP_WINDOW_MINIMIZE_BUTTON
import com.android.wm.shell.desktopmode.common.ToggleTaskSizeInteraction.AmbiguousSource
import com.android.wm.shell.shared.FocusTransitionListener
import com.android.wm.shell.transition.FocusTransitionObserver
import com.android.wm.shell.windowdecor.MaximizeButtonView
import com.android.wm.shell.windowdecor.WindowDecorLinearLayout
import com.android.wm.shell.windowdecor.WindowDecorationActions
import com.android.wm.shell.windowdecor.caption.OccludingElement
import com.android.wm.shell.windowdecor.caption.WindowDecorationViewHolder
import com.android.wm.shell.windowdecor.caption.util.HeaderDimensions
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.OPACITY_100
import com.android.wm.shell.windowdecor.common.OPACITY_55
import com.android.wm.shell.windowdecor.common.OPACITY_65
import com.android.wm.shell.windowdecor.common.Theme
import com.android.wm.shell.windowdecor.common.createBackgroundDrawable
import com.android.wm.shell.windowdecor.extension.identityHashCode
import com.android.wm.shell.windowdecor.extension.isLightCaptionBarAppearance
import com.android.wm.shell.windowdecor.extension.isTransparentCaptionBarAppearance
import com.android.wm.shell.windowdecor.extension.setDimensions
import com.android.wm.shell.windowdecor.extension.throttleFirstClicks

/**
 * A desktop mode window decoration used when the window is floating (i.e. freeform). It hosts finer
 * controls such as a close window button and an "app info" section to pull up additional controls.
 */
class AppHeaderViewHolder(
    appHeaderView: View?,
    private val context: Context,
    windowDecorationActions: WindowDecorationActions,
    gestureInterceptor: WindowDecorLinearLayout.GestureInterceptor,
    private val onLongClickListener: OnLongClickListener,
    onCaptionGenericMotionListener: View.OnGenericMotionListener,
    onMaximizeHoverAnimationFinishedListener: () -> Unit,
    onOpenMenuClickedListener: () -> Unit,
    private val desktopModeUiEventLogger: DesktopModeUiEventLogger,
    private val dimensions: HeaderDimensions,
    private val focusTransitionObserver: FocusTransitionObserver,
    decorThemeUtilFactory: DecorThemeUtil.Factory,
) : WindowDecorationViewHolder<AppHeaderViewHolder.HeaderData>() {

    data class HeaderData(
        val taskInfo: RunningTaskInfo,
        val isTaskMaximized: Boolean,
        val inFullImmersiveState: Boolean,
        val hasGlobalFocus: Boolean,
        val enableMaximizeLongClick: Boolean,
        val isCaptionVisible: Boolean,
    ) : Data()

    private val decorThemeUtil = decorThemeUtilFactory.create(context)
    private val lightColors = dynamicLightColorScheme(context)
    private val darkColors = dynamicDarkColorScheme(context)

    override val rootView =
        appHeaderView
            ?: if (DesktopExperienceFlags.ENABLE_WINDOW_DECORATION_REFACTOR.isTrue) {
                LayoutInflater.from(context).inflate(R.layout.desktop_mode_app_header, null)
                    as WindowDecorLinearLayout
            } else {
                error("App Header root view should not be null")
            }
    private val captionView: WindowDecorLinearLayout =
        rootView.requireViewById(R.id.desktop_mode_caption)
    private val captionHandle: View = rootView.requireViewById(R.id.caption_handle)
    private val openMenuButton: View = rootView.requireViewById(R.id.open_menu_button)
    private val closeWindowButton: ImageButton = rootView.requireViewById(R.id.close_window)
    private val expandMenuButton: ImageButton = rootView.requireViewById(R.id.expand_menu_button)
    private val maximizeButtonView: MaximizeButtonView =
        rootView.requireViewById(R.id.maximize_button_view)
    private val maximizeWindowButton: ImageButton = rootView.requireViewById(R.id.maximize_window)
    private val minimizeWindowButton: ImageButton = rootView.requireViewById(R.id.minimize_window)
    private val appNameTextView: TextView = rootView.requireViewById(R.id.application_name)
    private val appIconImageView: ImageView = rootView.requireViewById(R.id.application_icon)
    private val expandMenuErrorImageView: ImageView =
        rootView.requireViewById(R.id.expand_menu_error)

    /** The width of the application name. */
    val appNameTextWidth: Int
        get() = appNameTextView.width

    /** The width of the maximize button view. */
    val maximizeButtonWidth: Int
        get() = maximizeButtonView.width

    private val a11yAnnounceTextMaximize: String =
        context.getString(R.string.app_header_talkback_action_maximize_button_text)
    private val a11yAnnounceTextRestore: String =
        context.getString(R.string.app_header_talkback_action_restore_button_text)

    private val a11yAnnounceTextMinimizing: String =
        context.getString(R.string.desktop_mode_talkback_state_minimizing)
    private val a11yAnnounceTextClosing: String =
        context.getString(R.string.desktop_mode_talkback_state_closing)
    private var a11yAnnounceTextFocused: String? = null
    private var a11yAnnounceTextNotFocused: String? = null

    private lateinit var sizeToggleDirection: SizeToggleDirection
    private lateinit var a11yTextMaximize: String
    private lateinit var a11yTextRestore: String
    private lateinit var currentTaskInfo: RunningTaskInfo
    private var isTaskInFullImmersiveState: Boolean = false

    private var layoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null

    init {
        captionView.setGestureInterceptor(gestureInterceptor)
        val onTouch =
            View.OnTouchListener { _, event ->
                // Only move to front on down to prevent 2+ tasks from fighting
                // (and thus flickering) for front status when drag-moving them simultaneously
                // with two pointers.
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    windowDecorationActions.onCaptionViewReceivedInteraction(currentTaskInfo)
                }
                return@OnTouchListener false
            }
        closeWindowButton.setOnTouchListener(onTouch)
        maximizeWindowButton.setOnTouchListener(onTouch)
        minimizeWindowButton.setOnTouchListener(onTouch)
        openMenuButton.setOnTouchListener(onTouch)

        closeWindowButton.throttleFirstClicks(CLICK_DELAY) { v ->
            windowDecorationActions.onClose(currentTaskInfo)
        }
        maximizeWindowButton.throttleFirstClicks(CLICK_DELAY) { v ->
            if (isTaskInFullImmersiveState) {
                // Task is in immersive and should exit.
                windowDecorationActions.onImmersiveOrRestore(currentTaskInfo)
            } else {
                // Just toggle between maximize/restore states.
                windowDecorationActions.onMaximizeOrRestore(
                    currentTaskInfo.taskId,
                    AmbiguousSource.HEADER_BUTTON,
                    InputMethod.MOUSE,
                )
            }
        }
        minimizeWindowButton.throttleFirstClicks(CLICK_DELAY) { _ ->
            windowDecorationActions.onMinimize(currentTaskInfo)
        }
        openMenuButton.throttleFirstClicks(CLICK_DELAY) { _ -> onOpenMenuClickedListener() }

        maximizeWindowButton.setOnGenericMotionListener(onCaptionGenericMotionListener)
        maximizeWindowButton.onLongClickListener = onLongClickListener
        maximizeButtonView.onHoverAnimationFinishedListener =
            onMaximizeHoverAnimationFinishedListener

        // Bind the header dimensions to the views
        captionView.setDimensions(ViewGroup.LayoutParams.MATCH_PARENT, dimensions.height)
        listOf(minimizeWindowButton, closeWindowButton).forEach { button ->
            button.setDimensions(
                width = dimensions.windowControlButtonSize,
                height = dimensions.windowControlButtonSize,
            )
            button.setPadding(dimensions.windowControlButtonPadding)
        }
        maximizeButtonView.setDimensions(
            width = dimensions.windowControlButtonSize,
            height = dimensions.windowControlButtonSize,
            padding = dimensions.windowControlButtonPadding,
        )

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
        val a11yActionMaximizeRestore =
            AccessibilityAction(
                R.id.action_maximize_restore,
                context.getString(R.string.desktop_mode_a11y_action_maximize_restore),
            )
        val a11yActionFullscreen =
            AccessibilityAction(
                R.id.action_fullscreen,
                context.getString(R.string.desktop_mode_a11y_action_fullscreen),
            )
        val a11yActionSplitScreen =
            AccessibilityAction(
                R.id.action_split_screen,
                context.getString(R.string.desktop_mode_a11y_action_split_screen),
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
                    info.addAction(a11yActionMaximizeRestore)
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
                        R.id.action_maximize_restore -> {
                            desktopModeUiEventLogger.log(
                                currentTaskInfo,
                                A11Y_ACTION_MAXIMIZE_RESTORE,
                            )
                            windowDecorationActions.onMaximizeOrRestore(
                                currentTaskInfo.taskId,
                                AmbiguousSource.HEADER_BUTTON,
                                InputMethod.ACCESSIBILITY,
                            )
                        }
                    }

                    return super.performAccessibilityAction(host, action, args)
                }
            }
        maximizeWindowButton.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfo,
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(AccessibilityAction.ACTION_CLICK)
                    info.addAction(a11yActionSnapLeft)
                    info.addAction(a11yActionSnapRight)
                    info.addAction(a11yActionMaximizeRestore)
                    if (Flags.enableConsolidatedWindowOptions()) {
                        info.addAction(a11yActionFullscreen)
                        info.addAction(a11yActionSplitScreen)
                    }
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
                                A11Y_APP_WINDOW_MAXIMIZE_RESTORE_BUTTON,
                            )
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
                        R.id.action_maximize_restore -> {
                            desktopModeUiEventLogger.log(
                                currentTaskInfo,
                                A11Y_ACTION_MAXIMIZE_RESTORE,
                            )
                            windowDecorationActions.onMaximizeOrRestore(
                                currentTaskInfo.taskId,
                                AmbiguousSource.HEADER_BUTTON,
                                InputMethod.ACCESSIBILITY,
                            )
                        }
                        R.id.action_fullscreen -> {
                            windowDecorationActions.onToFullscreen(currentTaskInfo.taskId)
                            return true
                        }
                        R.id.action_split_screen -> {
                            windowDecorationActions.onToSplitScreen(currentTaskInfo.taskId)
                            return true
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
            data.isTaskMaximized,
            data.inFullImmersiveState,
            data.hasGlobalFocus,
            data.enableMaximizeLongClick,
            data.isCaptionVisible,
        )
    }

    /** Returns the elements of the header that could occlude app content. */
    fun getOccludingElements(): List<OccludingElement> =
        listOf(
            // First, the "app chip" section of the caption bar (+ some extra margins).
            OccludingElement(
                width = dimensions.customizableRegionMarginStart,
                alignment = OccludingElement.Alignment.START,
            ),
            // Then, the right-aligned section (drag space, maximize and close buttons).
            OccludingElement(
                width = dimensions.customizableRegionMarginEnd,
                alignment = OccludingElement.Alignment.END,
            ),
        )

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
    fun setAppName(name: CharSequence) {
        appNameTextView.text = name
        populateA11yStrings(name)

        updateMaximizeButtonContentDescription()
    }

    /** Populates string variables from string templates which rely on app name */
    private fun populateA11yStrings(name: CharSequence) {
        openMenuButton.contentDescription =
            context.getString(R.string.desktop_mode_header_chip_text, name)

        closeWindowButton.contentDescription = context.getString(R.string.close_button_text, name)
        minimizeWindowButton.contentDescription =
            context.getString(R.string.minimize_button_text, name)

        a11yTextMaximize = context.getString(R.string.maximize_button_text, name)
        a11yTextRestore = context.getString(R.string.restore_button_text, name)
        a11yAnnounceTextFocused =
            context.getString(R.string.desktop_mode_talkback_state_focused, name)
        a11yAnnounceTextNotFocused =
            context.getString(R.string.desktop_mode_talkback_state_not_focused, name)
    }

    private fun updateMaximizeButtonContentDescription() {
        if (
            this::a11yTextRestore.isInitialized &&
                this::a11yTextMaximize.isInitialized &&
                this::sizeToggleDirection.isInitialized
        ) {
            maximizeWindowButton.contentDescription =
                when (sizeToggleDirection) {
                    SizeToggleDirection.MAXIMIZE -> a11yTextMaximize
                    SizeToggleDirection.RESTORE -> a11yTextRestore
                }
        }
    }

    /** Sets the app's icon in the header. */
    fun setAppIcon(icon: Bitmap) {
        appIconImageView.setImageBitmap(icon)
    }

    private fun bindData(
        taskInfo: RunningTaskInfo,
        isTaskMaximized: Boolean,
        inFullImmersiveState: Boolean,
        hasGlobalFocus: Boolean,
        enableMaximizeLongClick: Boolean,
        isCaptionVisible: Boolean,
    ) {
        logDisplayCompatRestartButtonEventReported(taskInfo)
        currentTaskInfo = taskInfo
        isTaskInFullImmersiveState = inFullImmersiveState
        bindDataWithThemedHeaders(
            taskInfo,
            isTaskMaximized,
            inFullImmersiveState,
            hasGlobalFocus,
            enableMaximizeLongClick,
            isCaptionVisible,
        )
    }

    fun logDisplayCompatRestartButtonEventReported(newTaskInfo: RunningTaskInfo) {
        val type =
            FrameworkStatsLog
                .DISPLAY_COMPAT_RESTART_MENU_EVENT_REPORTED__EVENT__RESTART_MENU_EVENT_APPEARED
        val prevIsRestartMenuEnabledForDisplayMove =
            if (::currentTaskInfo.isInitialized) {
                currentTaskInfo.appCompatTaskInfo.isRestartMenuEnabledForDisplayMove
            } else {
                false
            }
        if (
            !prevIsRestartMenuEnabledForDisplayMove &&
                newTaskInfo.appCompatTaskInfo.isRestartMenuEnabledForDisplayMove &&
                newTaskInfo.isFreeform
        ) {
            FrameworkStatsLog.write(
                FrameworkStatsLog.DISPLAY_COMPAT_RESTART_MENU_EVENT_REPORTED,
                newTaskInfo.effectiveUid,
                type,
            )
        }
    }

    private fun bindDataWithThemedHeaders(
        taskInfo: RunningTaskInfo,
        isTaskMaximized: Boolean,
        inFullImmersiveState: Boolean,
        hasGlobalFocus: Boolean,
        enableMaximizeLongClick: Boolean,
        isCaptionVisible: Boolean,
    ) {
        val header = fillHeaderInfo(taskInfo, hasGlobalFocus)
        val headerStyle = getHeaderStyle(header)

        if (DesktopModeFlags.ENABLE_DESKTOP_APP_HANDLE_ANIMATION.isTrue()) {
            setCaptionVisibility(isCaptionVisible)
        }

        updateA11yFocus(hasGlobalFocus)

        // Caption Background
        when (headerStyle.background) {
            is HeaderStyle.Background.Opaque -> {
                captionView.setBackgroundColor(headerStyle.background.color)
            }
            HeaderStyle.Background.Transparent -> {
                captionView.setBackgroundColor(Color.TRANSPARENT)
            }
        }

        // Caption Foreground
        val foregroundColor = headerStyle.foreground.color
        val foregroundAlpha = headerStyle.foreground.opacity
        val colorStateList = ColorStateList.valueOf(foregroundColor).withAlpha(foregroundAlpha)
        // App chip.
        openMenuButton.apply {
            val isRestartMenuEnabledForDisplayMove =
                currentTaskInfo.appCompatTaskInfo.isRestartMenuEnabledForDisplayMove
            background =
                createBackgroundDrawable(
                    color = foregroundColor,
                    cornerRadius = dimensions.windowControlButtonCornerRadius,
                    drawableInsets = dimensions.appChipBackgroundInsets,
                )
            expandMenuButton.imageTintList = colorStateList
            expandMenuErrorImageView.visibility =
                if (isRestartMenuEnabledForDisplayMove) View.VISIBLE else View.GONE
            appNameTextView.apply {
                setTextColor(colorStateList)
                maxWidth =
                    if (isRestartMenuEnabledForDisplayMove) {
                        dimensions.appNameMaxWidth -
                            dimensions.expandMenuErrorImageWidth -
                            dimensions.expandMenuErrorImageMargin
                    } else {
                        dimensions.appNameMaxWidth
                    }
                isVisible = shouldAddAppName(header.type)
            }
            appIconImageView.imageAlpha = foregroundAlpha
            defaultFocusHighlightEnabled = false
        }
        // Minimize button.
        minimizeWindowButton.apply {
            imageTintList = colorStateList
            background =
                createBackgroundDrawable(
                    color = foregroundColor,
                    cornerRadius = dimensions.windowControlButtonCornerRadius,
                    drawableInsets = dimensions.windowControlButtonBackgroundInsets,
                )
        }
        // Maximize button.
        maximizeButtonView.apply {
            setAnimationTints(
                darkMode = header.appTheme == Theme.DARK,
                iconForegroundColor = colorStateList,
                baseForegroundColor = foregroundColor,
                backgroundDrawable =
                    createBackgroundDrawable(
                        color = foregroundColor,
                        cornerRadius = dimensions.windowControlButtonCornerRadius,
                        drawableInsets = dimensions.windowControlButtonBackgroundInsets,
                    ),
            )
            val icon = getMaximizeButtonIcon(isTaskMaximized, inFullImmersiveState)
            setIcon(icon)

            when (icon) {
                R.drawable.decor_desktop_mode_immersive_or_maximize_exit_button_dark -> {
                    sizeToggleDirection = SizeToggleDirection.RESTORE

                    // Update a11y announcement to say "double tap to maximize app window size"
                    ViewCompat.replaceAccessibilityAction(
                        maximizeWindowButton,
                        AccessibilityActionCompat.ACTION_CLICK,
                        a11yAnnounceTextRestore,
                        null,
                    )
                }
                R.drawable.decor_desktop_mode_maximize_button_dark -> {
                    sizeToggleDirection = SizeToggleDirection.MAXIMIZE

                    // Update a11y announcement to say "double tap to restore app window size"
                    ViewCompat.replaceAccessibilityAction(
                        maximizeWindowButton,
                        AccessibilityActionCompat.ACTION_CLICK,
                        a11yAnnounceTextMaximize,
                        null,
                    )
                }
            }
            updateMaximizeButtonContentDescription()
        }
        // Close button.
        closeWindowButton.apply {
            imageTintList = colorStateList
            background =
                createBackgroundDrawable(
                    color = foregroundColor,
                    cornerRadius = dimensions.windowControlButtonCornerRadius,
                    drawableInsets = dimensions.windowControlButtonBackgroundInsets,
                )
        }
        if (!enableMaximizeLongClick) {
            maximizeButtonView.cancelHoverAnimation()
        }
        maximizeButtonView.hoverDisabled = !enableMaximizeLongClick
        maximizeWindowButton.onLongClickListener =
            if (enableMaximizeLongClick) {
                onLongClickListener
            } else {
                // Disable long-click to open layout menu when in immersive.
                null
            }
    }

    private fun shouldAddAppName(headerType: Header.Type): Boolean {
        if (headerType != Header.Type.DEFAULT) {
            return false
        }

        if (captionView.width == 0) {
            // Before the first layout pass, we can't reliably determine the visibility of the app
            // name. For now let's assume it is visible until the first layout pass.
            if (layoutListener == null) {
                layoutListener =
                    ViewTreeObserver.OnGlobalLayoutListener {
                        captionView.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
                        layoutListener = null

                        appNameTextView.isVisible = shouldAddAppName(headerType)
                    }
                captionView.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
            }
            return true
        }

        val openMenuWidthWithText =
            if (appNameTextView.isVisible) {
                openMenuButton.width
            } else {
                // If app name is not visible, add its max possible width to the expected width
                // of the open menu button to assure there is room for it.
                openMenuButton.width + appNameTextView.maxWidth + appNameTextView.marginStart
            }

        val controlButtonsWidth: Int =
            (dimensions.windowControlButtonSize + dimensions.windowControlButtonMarginEnd) *
                WINDOW_CONTROLS_BUTTONS_COUNT

        return (openMenuWidthWithText + controlButtonsWidth) <= captionView.width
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
    }

    fun onMaximizeWindowHoverExit() {
        maximizeButtonView.cancelHoverAnimation()
    }

    fun onMaximizeWindowHoverEnter() {
        if (FocusTransitionListener.isDisplayLocalIsFocusedMigrationEnabled()) {
            if (!focusTransitionObserver.isFocusedOnDisplay(currentTaskInfo)) return
        } else {
            if (!currentTaskInfo.isFocused) return
        }
        maximizeButtonView.startHoverAnimation()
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
        maximizeWindowButton.postDelayed(250) {
            maximizeWindowButton.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED)
        }
    }

    /** Returns the current position of the maximize button relative to the caption. */
    fun getMaximizeButtonPosition(): IntArray {
        val maximizeButtonLocation = IntArray(2)
        maximizeWindowButton.getLocationInWindow(maximizeButtonLocation)
        return maximizeButtonLocation
    }

    @DrawableRes
    private fun getMaximizeButtonIcon(
        isTaskMaximized: Boolean,
        inFullImmersiveState: Boolean,
    ): Int =
        when {
            shouldShowExitFullImmersiveOrMaximizeIcon(isTaskMaximized, inFullImmersiveState) -> {
                R.drawable.decor_desktop_mode_immersive_or_maximize_exit_button_dark
            }
            else -> R.drawable.decor_desktop_mode_maximize_button_dark
        }

    private fun shouldShowExitFullImmersiveOrMaximizeIcon(
        isTaskMaximized: Boolean,
        inFullImmersiveState: Boolean,
    ): Boolean = inFullImmersiveState || isTaskMaximized

    private fun getHeaderStyle(header: Header): HeaderStyle {
        return HeaderStyle(
            background = getHeaderBackground(header),
            foreground = getHeaderForeground(header),
        )
    }

    private fun getHeaderBackground(header: Header): HeaderStyle.Background {
        return when (header.type) {
            Header.Type.DEFAULT -> {
                when (header.appTheme) {
                    Theme.LIGHT -> {
                        if (header.isFocused) {
                            HeaderStyle.Background.Opaque(lightColors.secondaryContainer.toArgb())
                        } else {
                            HeaderStyle.Background.Opaque(lightColors.surfaceContainerLow.toArgb())
                        }
                    }
                    Theme.DARK -> {
                        if (header.isFocused) {
                            HeaderStyle.Background.Opaque(darkColors.surfaceContainerHigh.toArgb())
                        } else {
                            HeaderStyle.Background.Opaque(darkColors.surfaceDim.toArgb())
                        }
                    }
                }
            }
            Header.Type.CUSTOM -> HeaderStyle.Background.Transparent
        }
    }

    private fun getHeaderForeground(header: Header): HeaderStyle.Foreground {
        return when (header.type) {
            Header.Type.DEFAULT -> {
                when (header.appTheme) {
                    Theme.LIGHT -> {
                        if (header.isFocused) {
                            HeaderStyle.Foreground(
                                color = lightColors.onSecondaryContainer.toArgb(),
                                opacity = OPACITY_100,
                            )
                        } else {
                            HeaderStyle.Foreground(
                                color = lightColors.onSecondaryContainer.toArgb(),
                                opacity = OPACITY_65,
                            )
                        }
                    }
                    Theme.DARK -> {
                        if (header.isFocused) {
                            HeaderStyle.Foreground(
                                color = darkColors.onSurface.toArgb(),
                                opacity = OPACITY_100,
                            )
                        } else {
                            HeaderStyle.Foreground(
                                color = darkColors.onSurface.toArgb(),
                                opacity = OPACITY_55,
                            )
                        }
                    }
                }
            }
            Header.Type.CUSTOM ->
                when {
                    header.isCoveredByTransparentActivity && header.isFocused -> {
                        HeaderStyle.Foreground(
                            color = lightColors.secondaryFixed.toArgb(),
                            opacity = OPACITY_100,
                        )
                    }
                    header.isCoveredByTransparentActivity && header.isAppearanceCaptionLight -> {
                        HeaderStyle.Foreground(
                            color = lightColors.secondaryFixed.toArgb(),
                            opacity = OPACITY_65,
                        )
                    }
                    header.isCoveredByTransparentActivity && !header.isAppearanceCaptionLight -> {
                        HeaderStyle.Foreground(
                            color = lightColors.secondaryFixed.toArgb(),
                            opacity = OPACITY_55,
                        )
                    }
                    header.isAppearanceCaptionLight && header.isFocused -> {
                        HeaderStyle.Foreground(
                            color = lightColors.onSecondaryContainer.toArgb(),
                            opacity = OPACITY_100,
                        )
                    }
                    header.isAppearanceCaptionLight && !header.isFocused -> {
                        HeaderStyle.Foreground(
                            color = lightColors.onSecondaryContainer.toArgb(),
                            opacity = OPACITY_65,
                        )
                    }
                    !header.isAppearanceCaptionLight && header.isFocused -> {
                        HeaderStyle.Foreground(
                            color = darkColors.onSurface.toArgb(),
                            opacity = OPACITY_100,
                        )
                    }
                    !header.isAppearanceCaptionLight && !header.isFocused -> {
                        HeaderStyle.Foreground(
                            color = darkColors.onSurface.toArgb(),
                            opacity = OPACITY_55,
                        )
                    }
                    else -> error("No other combination expected header=$header")
                }
        }
    }

    private fun fillHeaderInfo(taskInfo: RunningTaskInfo, hasGlobalFocus: Boolean): Header {
        return Header(
            type =
                if (taskInfo.isTransparentCaptionBarAppearance) {
                    Header.Type.CUSTOM
                } else {
                    Header.Type.DEFAULT
                },
            appTheme = decorThemeUtil.getAppTheme(taskInfo),
            isFocused = hasGlobalFocus,
            isAppearanceCaptionLight = taskInfo.isLightCaptionBarAppearance,
            isCoveredByTransparentActivity = taskInfo.isTopActivityTransparent,
        )
    }

    private enum class SizeToggleDirection {
        MAXIMIZE,
        RESTORE,
    }

    private data class Header(
        val type: Type,
        val appTheme: Theme,
        val isFocused: Boolean,
        val isAppearanceCaptionLight: Boolean,
        val isCoveredByTransparentActivity: Boolean,
    ) {
        enum class Type {
            DEFAULT,
            CUSTOM,
        }
    }

    private data class HeaderStyle(val background: Background, val foreground: Foreground) {
        data class Foreground(@ColorInt val color: Int, val opacity: Int)

        sealed class Background {
            data object Transparent : Background()

            data class Opaque(@ColorInt val color: Int) : Background()
        }
    }

    @ColorInt
    private fun getCaptionBackgroundColor(taskInfo: RunningTaskInfo, hasGlobalFocus: Boolean): Int {
        if (taskInfo.isTransparentCaptionBarAppearance) {
            return Color.TRANSPARENT
        }
        val materialColorAttr: Int =
            if (isDarkMode()) {
                if (!hasGlobalFocus) {
                    materialColorSurfaceContainerHigh
                } else {
                    materialColorSurfaceDim
                }
            } else {
                if (!hasGlobalFocus) {
                    materialColorSurfaceContainerLow
                } else {
                    materialColorSecondaryContainer
                }
            }
        context.withStyledAttributes(null, intArrayOf(materialColorAttr), 0, 0) {
            return getColor(0, 0)
        }
        return 0
    }

    @ColorInt
    private fun getAppNameAndButtonColor(taskInfo: RunningTaskInfo, hasGlobalFocus: Boolean): Int {
        val materialColor =
            context.getColor(
                when {
                    taskInfo.isTransparentCaptionBarAppearance &&
                        taskInfo.isLightCaptionBarAppearance -> materialColorOnSecondaryContainer
                    taskInfo.isTransparentCaptionBarAppearance &&
                        !taskInfo.isLightCaptionBarAppearance -> materialColorOnSurface
                    isDarkMode() -> materialColorOnSurface
                    else -> materialColorOnSecondaryContainer
                }
            )
        val appDetailsOpacity =
            when {
                isDarkMode() && !hasGlobalFocus -> DARK_THEME_UNFOCUSED_OPACITY
                !isDarkMode() && !hasGlobalFocus -> LIGHT_THEME_UNFOCUSED_OPACITY
                else -> FOCUSED_OPACITY
            }

        return if (appDetailsOpacity == FOCUSED_OPACITY) {
            materialColor
        } else {
            Color.argb(
                appDetailsOpacity,
                Color.red(materialColor),
                Color.green(materialColor),
                Color.blue(materialColor),
            )
        }
    }

    private fun isDarkMode(): Boolean {
        return context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
    }

    override fun setTaskFocusState(taskFocusState: Boolean) {
        (rootView as WindowDecorLinearLayout).setTaskFocusState(taskFocusState)
    }

    override fun close() {
        // Should not fire long press events after closing the window decoration.
        maximizeWindowButton.cancelLongPress()
    }

    @OptIn(ExperimentalStdlibApi::class)
    override fun toString(): String {
        return "AppHeaderViewHolder(rootView=${rootView.identityHashCode.toHexString()})"
    }

    companion object {
        private const val DARK_THEME_UNFOCUSED_OPACITY = 140 // 55%
        private const val LIGHT_THEME_UNFOCUSED_OPACITY = 166 // 65%
        private const val FOCUSED_OPACITY = 255
        private const val CLICK_DELAY: Long = 500
        private const val WINDOW_CONTROLS_BUTTONS_COUNT = 3
        private const val OPEN_MENU_ICON_ORIENTATION = 0F
        private const val CLOSE_MENU_ICON_ORIENTATION = 180F
    }

    /** Factory for creating [AppHeaderViewHolder] instances. */
    interface Factory {
        fun create(
            rootView: View?,
            context: Context,
            windowDecorationActions: WindowDecorationActions,
            gestureInterceptor: WindowDecorLinearLayout.GestureInterceptor,
            onLongClickListener: OnLongClickListener,
            onCaptionGenericMotionListener: View.OnGenericMotionListener,
            onMaximizeHoverAnimationFinishedListener: () -> Unit,
            onOpenMenuClickedListener: () -> Unit,
            desktopModeUiEventLogger: DesktopModeUiEventLogger,
            dimensions: HeaderDimensions,
            focusTransitionObserver: FocusTransitionObserver,
            decorThemeUtilFactory: DecorThemeUtil.Factory,
        ): AppHeaderViewHolder
    }

    /** The default factory for creating [AppHeaderViewHolder] instances. */
    class DefaultFactory : Factory {
        override fun create(
            rootView: View?,
            context: Context,
            windowDecorationActions: WindowDecorationActions,
            gestureInterceptor: WindowDecorLinearLayout.GestureInterceptor,
            onLongClickListener: OnLongClickListener,
            onCaptionGenericMotionListener: View.OnGenericMotionListener,
            onMaximizeHoverAnimationFinishedListener: () -> Unit,
            onOpenMenuClickedListener: () -> Unit,
            desktopModeUiEventLogger: DesktopModeUiEventLogger,
            dimensions: HeaderDimensions,
            focusTransitionObserver: FocusTransitionObserver,
            decorThemeUtilFactory: DecorThemeUtil.Factory,
        ): AppHeaderViewHolder =
            AppHeaderViewHolder(
                rootView,
                context,
                windowDecorationActions,
                gestureInterceptor,
                onLongClickListener,
                onCaptionGenericMotionListener,
                onMaximizeHoverAnimationFinishedListener,
                onOpenMenuClickedListener,
                desktopModeUiEventLogger,
                dimensions,
                focusTransitionObserver,
                decorThemeUtilFactory,
            )
    }
}
