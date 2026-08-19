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

import android.annotation.DrawableRes
import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.content.res.ColorStateList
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
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.isVisible
import androidx.core.view.marginStart
import androidx.core.view.postDelayed
import androidx.core.view.setPadding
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
import com.android.wm.shell.windowdecor.caption.customizable.HeaderState
import com.android.wm.shell.windowdecor.caption.customizable.HeaderStyle
import com.android.wm.shell.windowdecor.caption.customizable.HeaderThemeResolver
import com.android.wm.shell.windowdecor.caption.customizable.HeaderType
import com.android.wm.shell.windowdecor.caption.util.HeaderDimensions
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.Theme
import com.android.wm.shell.windowdecor.common.createFocusableBackgroundDrawable
import com.android.wm.shell.windowdecor.extension.identityHashCode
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
    private val openMenuButton: ViewGroup = rootView.requireViewById(R.id.open_menu_button)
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

    // Cache for binding data to optimize layout passes
    private var lastHeaderState: HeaderState? = null

    private var layoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null

    init {
        captionView.setGestureInterceptor(gestureInterceptor)
        val onTouch = View.OnTouchListener { _, event ->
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
        HeaderThemeResolver.getCustomOccludingElements(
            marginStart = dimensions.customizableRegionMarginStart,
            marginEnd = dimensions.customizableRegionMarginEnd,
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
    override fun setAppName(name: CharSequence) {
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
        val strokeWidth =
            context.resources.getDimensionPixelSize(R.dimen.desktop_mode_button_focus_stroke_width)
        val headerState =
            HeaderThemeResolver.getHeaderState(
                taskInfo,
                hasGlobalFocus,
                decorThemeUtil.getAppTheme(taskInfo),
            )
        val headerStyle = HeaderThemeResolver.getHeaderStyle(headerState, lightColors, darkColors)

        if (DesktopModeFlags.ENABLE_DESKTOP_APP_HANDLE_ANIMATION.isTrue()) {
            setCaptionVisibility(isCaptionVisible)
        }

        updateA11yFocus(hasGlobalFocus)

        val isRestartMenuEnabled = taskInfo.appCompatTaskInfo.isRestartMenuEnabledForDisplayMove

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
                setTextColor(colorStateList)
                maxWidth =
                    if (isRestartMenuEnabled) {
                        dimensions.appNameMaxWidth -
                            dimensions.expandMenuErrorImageWidth -
                            dimensions.expandMenuErrorImageMargin
                    } else {
                        dimensions.appNameMaxWidth
                    }
                isVisible = shouldAddAppName(headerState.type)
            }
            appIconImageView.imageAlpha = foregroundAlpha
            defaultFocusHighlightEnabled = true
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        // Minimize button
        minimizeWindowButton.imageTintList = colorStateList
        // Close button
        closeWindowButton.imageTintList = colorStateList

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
            maximizeButtonView.setAnimationTints(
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
            closeWindowButton.background =
                createFocusableBackgroundDrawable(
                    color = foregroundColor,
                    cornerRadius = dimensions.windowControlButtonCornerRadius,
                    drawableInsets = dimensions.windowControlButtonBackgroundInsets,
                    strokeWidth = strokeWidth,
                )

            lastHeaderState = headerState
        }

        // Maximize button (Icon and a11y)
        maximizeButtonView.apply {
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

        // Long click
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

    private fun shouldAddAppName(headerType: HeaderType): Boolean {
        if (!HeaderThemeResolver.shouldShowAppName(headerType)) {
            return false
        }

        if (captionView.width == 0) {
            // Before the first layout pass, we can't reliably determine the visibility of the app
            // name. For now let's assume it is visible until the first layout pass.
            if (layoutListener == null) {
                layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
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
        openMenuButton.requestFocus()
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

    val isMaximizeButtonFocused: Boolean
        get() = maximizeWindowButton.hasFocus()

    fun focusMaximizeButton() {
        maximizeWindowButton.requestFocus()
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

    private enum class SizeToggleDirection {
        MAXIMIZE,
        RESTORE,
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
