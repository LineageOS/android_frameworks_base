/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.wm.shell.shared.multiinstance

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.annotation.ColorInt
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.drawable.shapes.RoundRectShape
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.View.ALPHA
import android.view.View.SCALE_X
import android.view.View.SCALE_Y
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewGroup.MarginLayoutParams
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.window.TaskSnapshot
import androidx.core.graphics.drawable.toDrawable
import com.android.window.flags.Flags
import com.android.wm.shell.shared.R

/**
 * View for the All Windows menu option, used by both Desktop Windowing and Taskbar. The menu
 * displays icons of all open instances of an app. Clicking the icon should launch the instance,
 * which will be performed by the child class.
 */
abstract class ManageWindowsViewContainer(
    val context: Context,
    @ColorInt private val menuBackgroundColor: Int,
) {
    data class ManageWindowsInstanceData(
        val taskId: Int,
        val snapshot: Bitmap? = null,
        val icon: android.graphics.drawable.Drawable? = null,
        @ColorInt val backgroundColor: Int = Color.TRANSPARENT,
    )

    lateinit var menuView: ManageWindowsView

    /** Creates the base menu view and fills it with icon views. */
    fun createMenu(
        snapshotList: List<Pair<Int, TaskSnapshot?>>,
        onIconClickListener: ((Int) -> Unit),
        onCloseContainerRequested: (() -> Unit),
        onCloseInstanceClickListener: ((Int) -> Unit),
        updateMenuOnInstanceClose: Boolean = false,
    ): ManageWindowsView {
        val dataList =
            snapshotList
                .filter { it.second != null }
                .map { (index, snapshot) ->
                    snapshot.let {
                        val b: Bitmap? = it!!.wrapToBitmap()
                        it.closeBuffer()
                        ManageWindowsInstanceData(index, b)
                    }
                }
        return createAndShowMenuView(
            dataList,
            onIconClickListener,
            onCloseContainerRequested,
            onCloseInstanceClickListener,
            updateMenuOnInstanceClose,
        )
    }

    /** Creates the menu view with the given bitmaps, and displays it. */
    fun createAndShowMenuView(
        snapshotList: List<ManageWindowsInstanceData>,
        onIconClickListener: ((Int) -> Unit),
        onCloseContainerRequested: (() -> Unit),
        onCloseInstanceClickListener: ((Int) -> Unit),
        updateMenuOnInstanceClose: Boolean = false,
    ): ManageWindowsView {
        menuView =
            ManageWindowsView(context, menuBackgroundColor).apply {
                this.onCloseContainerRequested = onCloseContainerRequested
                this.onIconClickListener = onIconClickListener
                this.onCloseInstanceClickListener = onCloseInstanceClickListener
                this.updateMenuOnInstanceClose = updateMenuOnInstanceClose
                if (updateMenuOnInstanceClose) {
                    this.onUpdateContainerSizeCallback =
                        this@ManageWindowsViewContainer::updateContainerSize
                }
                this.generateIconViews(snapshotList)
            }
        addToContainer(menuView)
        return menuView
    }

    /** Play the animation for opening the menu. */
    fun animateOpen(onEnd: (() -> Unit)? = null) {
        menuView.animateOpen(onEnd)
    }

    /**
     * Play the animation for closing the menu. On finish, will run the provided callback, which
     * will be responsible for removing the view from the container used in [addToContainer].
     */
    fun animateClose() {
        menuView.animateClose { removeFromContainer() }
    }

    /** Adds the menu view to the container responsible for displaying it. */
    abstract fun addToContainer(menuView: ManageWindowsView)

    /** Removes the menu view from the container used in the method above */
    abstract fun removeFromContainer()

    /** Updates the size of the container used in the method above */
    open fun updateContainerSize() {
        // TODO: b/505496552 - Change this to be abstract once all users are updated.
        throw UnsupportedOperationException("updateContainerSize is not implemented")
    }

    companion object {
        const val MANAGE_WINDOWS_MINIMUM_ADDITIONAL_INSTANCES = 1
    }

    class ManageWindowsView(private val context: Context, menuBackgroundColor: Int) {
        private val animators = mutableListOf<Animator>()
        private val iconViews = mutableListOf<View>()
        val scrollableMenuView: ScrollView =
            ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        private val menuBaseView: LinearLayout =
            LinearLayout(context).apply { id = R.id.manage_windows_menu_container }

        /**
         * Returns a ColorStateList for the border around the icon buttons. The border will be set
         * when the button is focused or hovered, and transparent otherwise.
         */
        private val borderColorStateList: ColorStateList by lazy {
            ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_focused),
                    intArrayOf(android.R.attr.state_hovered),
                    intArrayOf(),
                ),
                intArrayOf(
                    context.getColor(com.android.internal.R.color.materialColorSecondary),
                    context.getColor(com.android.internal.R.color.materialColorPrimary),
                    Color.TRANSPARENT,
                ),
            )
        }

        var scrollableMenuHeight = 0
        var menuWidth = 0
        var updateMenuOnInstanceClose: Boolean = false
        var onIconClickListener: ((Int) -> Unit)? = null
        var onCloseContainerRequested: (() -> Unit)? = null
        var onCloseInstanceClickListener: ((Int) -> Unit)? = null
        var onUpdateContainerSizeCallback: (() -> Unit)? = null

        init {
            val menuLayoutParams = WindowManager.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
            menuLayoutParams.flags =
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            scrollableMenuView.addView(menuBaseView, menuLayoutParams)
            menuBaseView.orientation = LinearLayout.VERTICAL
            val menuBackground = ShapeDrawable()
            val menuRadius = getDimensionPixelSize(MENU_RADIUS_DP)
            menuBackground.shape = RoundRectShape(FloatArray(8) { menuRadius }, null, null)
            menuBackground.paint.color = menuBackgroundColor
            scrollableMenuView.alpha = 0f
            scrollableMenuView.background = menuBackground
            scrollableMenuView.outlineProvider =
                object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, menuRadius)
                    }
                }
            scrollableMenuView.clipToOutline = true
            scrollableMenuView.elevation = getDimensionPixelSize(MENU_ELEVATION_DP)
            scrollableMenuView.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    onCloseContainerRequested?.invoke()
                }
                // Do not consume a touch event that may be used for menu scrolling.
                return@setOnTouchListener false
            }
        }

        private fun getDimensionPixelSize(sizeDp: Float): Float {
            return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                sizeDp,
                context.resources.displayMetrics,
            )
        }

        private var currentSnapshots: List<ManageWindowsInstanceData> = emptyList()

        fun generateIconViews(
            snapshotList: List<ManageWindowsInstanceData>,
            iconAlpha: Float = 0f,
        ) {
            if (Flags.enableMultiInstancePickerRefresh()) {
                generateIconViewsRefresh(snapshotList, iconAlpha)
            } else {
                generateIconViewsOriginal(snapshotList)
            }
        }

        private fun generateIconViewsOriginal(snapshotList: List<ManageWindowsInstanceData>) {
            menuBaseView.removeAllViews()

            val instanceIconHeight = getDimensionPixelSize(ICON_HEIGHT_DP)
            val instanceIconWidth = getDimensionPixelSize(ICON_WIDTH_DP)
            val iconRadius = getDimensionPixelSize(ICON_RADIUS_DP)
            val iconMargin = getDimensionPixelSize(ICON_MARGIN_DP)
            var rowLayout: LinearLayout? = null

            scrollableMenuHeight =
                calculateScrollableMenuHeight(snapshotList.size, instanceIconHeight, iconMargin)

            menuWidth = calculateMenuWidth(snapshotList.size, instanceIconWidth, iconMargin)

            // Add each icon to the menu, adding a new row when needed.
            for ((iconIndex, data) in snapshotList.withIndex()) {
                val taskId = data.taskId
                val snapshotBitmap = data.snapshot
                val icon = data.icon
                val backgroundColor = data.backgroundColor
                // Once a row is filled, make a new row.
                if (iconIndex % MENU_MAX_ICONS_PER_ROW == 0) {
                    rowLayout = LinearLayout(context)
                    rowLayout.orientation = LinearLayout.HORIZONTAL
                    menuBaseView.addView(rowLayout)
                }

                val appSnapshotButton =
                    createAppSnapshotButton(
                        iconIndex,
                        iconRadius,
                        instanceIconWidth,
                        instanceIconHeight,
                        snapshotBitmap,
                        icon,
                        backgroundColor,
                    )
                appSnapshotButton.setOnClickListener { onIconClickListener?.invoke(taskId) }
                val lp = MarginLayoutParams(instanceIconWidth.toInt(), instanceIconHeight.toInt())
                lp.apply {
                    marginStart = iconMargin.toInt()
                    topMargin = iconMargin.toInt()
                }
                appSnapshotButton.layoutParams = lp
                rowLayout?.addView(appSnapshotButton)
                appSnapshotButton.alpha = 0f
                iconViews += appSnapshotButton
            }
        }

        private fun generateIconViewsRefresh(
            snapshotList: List<ManageWindowsInstanceData>,
            iconAlpha: Float,
        ) {
            menuBaseView.removeAllViews()
            currentSnapshots = snapshotList.toList()
            iconViews.clear()

            // Icon properties
            val instanceIconHeight = getDimensionPixelSize(ICON_HEIGHT_DP)
            val instanceIconWidth = getDimensionPixelSize(ICON_WIDTH_DP)
            val iconRadius = getDimensionPixelSize(ICON_RADIUS_DP)
            val iconMargin = getDimensionPixelSize(ICON_MARGIN_DP)
            val borderWidth = getDimensionPixelSize(ICON_HOVER_BORDER_WIDTH_DP).toInt()
            val borderRadius = getDimensionPixelSize(ICON_RADIUS_DP + ICON_HOVER_BORDER_GAP_DP)
            val borderGap = getDimensionPixelSize(ICON_HOVER_BORDER_GAP_DP).toInt()
            // Close button properties
            val closeIconSize = getDimensionPixelSize(CLOSE_ICON_SIZE_DP).toInt()
            val closeIconPadding = getDimensionPixelSize(CLOSE_ICON_PADDING_DP).toInt()
            val closeIconMargin =
                getDimensionPixelSize(
                        CLOSE_ICON_MARGIN_DP + ICON_HOVER_BORDER_GAP_DP + ICON_HOVER_BORDER_WIDTH_DP
                    )
                    .toInt()
            val closeIconBackgroundColor =
                context.getColor(com.android.internal.R.color.materialColorPrimary)
            val iconColor = context.getColor(com.android.internal.R.color.materialColorOnPrimary)
            var rowLayout: LinearLayout? = null

            scrollableMenuHeight =
                calculateScrollableMenuHeight(currentSnapshots.size, instanceIconHeight, iconMargin)

            menuWidth = calculateMenuWidth(currentSnapshots.size, instanceIconWidth, iconMargin)

            // Add each icon to the menu, adding a new row when needed.
            for ((iconIndex, data) in currentSnapshots.withIndex()) {
                val taskId = data.taskId
                val snapshotBitmap = data.snapshot
                val icon = data.icon
                val backgroundColor = data.backgroundColor
                // Once a row is filled, make a new row.
                if (iconIndex % MENU_MAX_ICONS_PER_ROW == 0) {
                    rowLayout = LinearLayout(context)
                    rowLayout.orientation = LinearLayout.HORIZONTAL
                    menuBaseView.addView(rowLayout)
                }

                val appSnapshotButton =
                    createAppSnapshotButton(
                        iconIndex,
                        iconRadius,
                        instanceIconWidth,
                        instanceIconHeight,
                        snapshotBitmap,
                        icon,
                        backgroundColor,
                    )
                val closeButton =
                    createCloseButton(
                        taskId,
                        closeIconSize,
                        closeIconPadding,
                        closeIconMargin,
                        closeIconBackgroundColor,
                        iconColor,
                        borderColorStateList,
                        borderWidth,
                    )
                val container =
                    createItemViewContainer(
                        taskId,
                        iconIndex,
                        instanceIconWidth,
                        instanceIconHeight,
                        iconMargin,
                        borderColorStateList,
                        borderWidth,
                        borderRadius,
                        borderGap,
                        appSnapshotButton,
                        closeButton,
                    )

                rowLayout?.addView(container)
                container.alpha = iconAlpha
                iconViews += container
            }
        }

        private fun createCloseButton(
            taskId: Int,
            closeIconBackgroundSize: Int,
            closeIconPadding: Int,
            closeIconMargin: Int,
            iconBackgroundColor: Int,
            iconColor: Int,
            borderColorStateList: ColorStateList,
            borderWidth: Int,
        ): ImageView? {
            if (onCloseInstanceClickListener == null) {
                return null
            }
            val closeButton = ImageView(context)
            closeButton.isFocusable = true
            closeButton.defaultFocusHighlightEnabled = false
            closeButton.setImageResource(com.android.internal.R.drawable.ic_close)
            closeButton.imageTintList = ColorStateList.valueOf(iconColor)

            val background = GradientDrawable()
            background.shape = GradientDrawable.OVAL
            background.setColor(iconBackgroundColor)
            closeButton.background = InsetDrawable(background, 2 * borderWidth)

            // Define the Outer Stroke with the same color state as the thumbnail's focus ring.
            val outerBorder =
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setStroke(borderWidth, borderColorStateList)
                }

            // Define the Inner Stroke with the same color as the icon
            val innerBorder =
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setStroke(borderWidth, iconColor)
                }

            // Combine them into a LayerDrawable to create the "Double stroke" effect
            val doubleBorderLayer =
                LayerDrawable(arrayOf(outerBorder, innerBorder)).apply {
                    // Inset the second border to make sure it doesn't overlap the first one
                    setLayerInset(1, borderWidth, borderWidth, borderWidth, borderWidth)
                }

            // Wrap the double border in a StateList so it only shows when relevant
            val stateListForeground =
                StateListDrawable().apply {
                    // Show the double border on focus or hover
                    addState(intArrayOf(android.R.attr.state_focused), doubleBorderLayer)
                    addState(intArrayOf(android.R.attr.state_hovered), doubleBorderLayer)
                    // Empty state (no border) when not focused/hovered
                    addState(intArrayOf(), Color.TRANSPARENT.toDrawable())
                }
            closeButton.foreground = stateListForeground

            val closeButtonPadding = closeIconPadding + 2 * borderWidth
            closeButton.setPadding(
                closeButtonPadding,
                closeButtonPadding,
                closeButtonPadding,
                closeButtonPadding,
            )

            val totalSize = closeIconBackgroundSize + 4 * borderWidth
            val lp = FrameLayout.LayoutParams(totalSize, totalSize)
            lp.gravity = Gravity.TOP or Gravity.END
            val closeButtonMargin = closeIconMargin - 2 * borderWidth
            lp.setMargins(
                closeButtonMargin,
                closeButtonMargin,
                closeButtonMargin,
                closeButtonMargin,
            )
            closeButton.layoutParams = lp
            closeButton.setOnClickListener {
                onCloseInstanceClickListener?.invoke(taskId)
                if (this.updateMenuOnInstanceClose) {
                    removeTaskInstance(closeButton)
                }
            }
            return closeButton
        }

        private fun removeTaskInstance(closeButton: View) {
            val container = closeButton.parent as? View ?: return
            val removedIndex = iconViews.indexOf(container)
            if (removedIndex == -1) return

            val updatedSnapshots = currentSnapshots.toMutableList()
            updatedSnapshots.removeAt(removedIndex)
            if (updatedSnapshots.size < MIN_INSTANCES_TO_SHOW_MENU) {
                onCloseContainerRequested?.invoke()
                return
            }

            generateIconViews(updatedSnapshots, iconAlpha = 1f)

            // Update the menu's parent container size and reposition the menu.
            onUpdateContainerSizeCallback?.invoke()
        }

        private fun createAppSnapshotButton(
            iconCount: Int,
            iconRadius: Float,
            instanceIconWidth: Float,
            instanceIconHeight: Float,
            snapshotBitmap: Bitmap?,
            icon: android.graphics.drawable.Drawable? = null,
            @ColorInt backgroundColor: Int = Color.TRANSPARENT,
        ): View {
            if (snapshotBitmap == null) {
                // If the preview fails to load, create a fallback view consisting of the
                // task's background color with its app icon centered in the middle.
                val fallbackView = FrameLayout(context)
                fallbackView.setBackgroundColor(backgroundColor)
                fallbackView.outlineProvider =
                    object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            outline.setRoundRect(0, 0, view.width, view.height, iconRadius)
                        }
                    }
                fallbackView.clipToOutline = true
                fallbackView.contentDescription =
                    context.resources.getString(R.string.manage_windows_icon_text, iconCount + 1)

                if (icon != null) {
                    val iconView = ImageView(context)
                    iconView.setImageDrawable(icon)
                    iconView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    val fallbackIconSize = getDimensionPixelSize(FALLBACK_ICON_SIZE_DP).toInt()
                    val lp = FrameLayout.LayoutParams(fallbackIconSize, fallbackIconSize)
                    lp.gravity = Gravity.CENTER
                    fallbackView.addView(iconView, lp)
                }
                return fallbackView
            }

            val croppedBitmap = cropBitmap(snapshotBitmap)
            val scaledSnapshotBitmap =
                Bitmap.createScaledBitmap(
                    croppedBitmap,
                    instanceIconWidth.toInt(),
                    instanceIconHeight.toInt(),
                    true, /* filter */
                )

            val appSnapshotButton = ImageView(context)
            appSnapshotButton.outlineProvider =
                object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, iconRadius)
                    }
                }
            appSnapshotButton.clipToOutline = true
            appSnapshotButton.scaleType = ImageView.ScaleType.FIT_CENTER
            appSnapshotButton.imageTintList = ColorStateList.valueOf(SNAPSHOT_TINT_COLOR)
            appSnapshotButton.imageTintMode = PorterDuff.Mode.SRC_ATOP
            appSnapshotButton.contentDescription =
                context.resources.getString(R.string.manage_windows_icon_text, iconCount + 1)
            appSnapshotButton.setImageBitmap(scaledSnapshotBitmap)
            return appSnapshotButton
        }

        private fun createItemViewContainer(
            taskId: Int,
            iconIndex: Int,
            instanceIconWidth: Float,
            instanceIconHeight: Float,
            iconMargin: Float,
            borderColorStateList: ColorStateList,
            borderWidth: Int,
            borderRadius: Float,
            borderGap: Int,
            appSnapshotButton: View,
            closeButton: ImageView? = null,
        ): FrameLayout {
            val container =
                FrameLayout(context).apply {
                    isFocusable = true
                    defaultFocusHighlightEnabled = false

                    val border = GradientDrawable()
                    border.setStroke(borderWidth, borderColorStateList)
                    border.cornerRadius = borderRadius
                    foreground = border
                }
            container.layoutParams =
                createContainerLayoutParams(
                    iconIndex,
                    instanceIconWidth,
                    instanceIconHeight,
                    iconMargin,
                    /*borderPadding = */ borderWidth + borderGap,
                )

            val imageLp =
                FrameLayout.LayoutParams(instanceIconWidth.toInt(), instanceIconHeight.toInt())
            imageLp.gravity = Gravity.CENTER
            container.addView(appSnapshotButton, imageLp)
            if (closeButton != null) {
                container.addView(closeButton)
            }
            container.setOnClickListener { onIconClickListener?.invoke(taskId) }
            return container
        }

        private fun createContainerLayoutParams(
            iconIndex: Int,
            instanceIconWidth: Float,
            instanceIconHeight: Float,
            iconMargin: Float,
            borderPadding: Int,
        ): MarginLayoutParams {
            val containerLayout =
                MarginLayoutParams(
                    instanceIconWidth.toInt() + 2 * borderPadding,
                    instanceIconHeight.toInt() + 2 * borderPadding,
                )

            val marginStartVal =
                if (iconIndex % MENU_MAX_ICONS_PER_ROW == 0) {
                    iconMargin.toInt() - borderPadding
                } else {
                    iconMargin.toInt() - 2 * borderPadding
                }
            val topMarginVal =
                if (iconIndex < MENU_MAX_ICONS_PER_ROW) {
                    iconMargin.toInt() - borderPadding
                } else {
                    iconMargin.toInt() - 2 * borderPadding
                }
            return containerLayout.apply {
                marginStart = marginStartVal
                topMargin = topMarginVal
            }
        }

        private fun calculateScrollableMenuHeight(
            itemCount: Int,
            instanceIconHeight: Float,
            iconMargin: Float,
        ): Int {
            val numRows = (itemCount + MENU_MAX_ICONS_PER_ROW - 1) / MENU_MAX_ICONS_PER_ROW
            val visibleRows =
                if (numRows < MENU_MAX_ROWS_BEFORE_SCROLL) numRows else MENU_MAX_ROWS_BEFORE_SCROLL
            return visibleRows * (instanceIconHeight + iconMargin).toInt() + iconMargin.toInt()
        }

        private fun calculateMenuWidth(
            itemCount: Int,
            instanceIconWidth: Float,
            iconMargin: Float,
        ): Int {
            val visibleCols =
                if (itemCount < MENU_MAX_ICONS_PER_ROW) itemCount else MENU_MAX_ICONS_PER_ROW
            return visibleCols * (instanceIconWidth + iconMargin).toInt() + iconMargin.toInt()
        }

        private fun cropBitmap(bitmapToCrop: Bitmap): Bitmap {
            val ratioToMatch = ICON_WIDTH_DP / ICON_HEIGHT_DP
            val bitmapWidth = bitmapToCrop.width
            val bitmapHeight = bitmapToCrop.height
            if (bitmapWidth > bitmapHeight * ratioToMatch) {
                // Crop based on height
                val newWidth = bitmapHeight * ratioToMatch
                return Bitmap.createBitmap(
                    bitmapToCrop,
                    ((bitmapWidth - newWidth) / 2).toInt(),
                    0,
                    newWidth.toInt(),
                    bitmapHeight,
                )
            } else {
                // Crop based on width
                val newHeight = bitmapWidth / ratioToMatch
                return Bitmap.createBitmap(
                    bitmapToCrop,
                    0,
                    ((bitmapHeight - newHeight) / 2).toInt(),
                    bitmapWidth,
                    newHeight.toInt(),
                )
            }
        }

        /** Play the animation for opening the menu. */
        fun animateOpen(onEnd: (() -> Unit)? = null) {
            animateView(
                scrollableMenuView,
                MENU_BOUNDS_SHRUNK_SCALE,
                MENU_BOUNDS_FULL_SCALE,
                MENU_START_ALPHA,
                MENU_FULL_ALPHA,
            )
            for (view in iconViews) {
                animateView(
                    view,
                    MENU_BOUNDS_SHRUNK_SCALE,
                    MENU_BOUNDS_FULL_SCALE,
                    MENU_START_ALPHA,
                    MENU_FULL_ALPHA,
                    delay = MENU_ALPHA_ANIM_DELAY,
                )
            }
            createAnimatorSet().apply {
                onEnd?.let {
                    addListener(
                        object : AnimatorListenerAdapter() {
                            override fun onAnimationEnd(animation: Animator) {
                                it.invoke()
                            }
                        }
                    )
                }
                start()
            }
        }

        /** Play the animation for closing the menu. */
        fun animateClose(callback: () -> Unit) {
            animateView(
                scrollableMenuView,
                MENU_BOUNDS_FULL_SCALE,
                MENU_BOUNDS_SHRUNK_SCALE,
                MENU_FULL_ALPHA,
                MENU_START_ALPHA,
            )
            for (view in iconViews) {
                animateView(
                    view,
                    MENU_BOUNDS_FULL_SCALE,
                    MENU_BOUNDS_SHRUNK_SCALE,
                    MENU_FULL_ALPHA,
                    MENU_START_ALPHA,
                    delay = MENU_ALPHA_ANIM_DELAY,
                )
            }
            createAnimatorSet().apply {
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            callback.invoke()
                        }
                    }
                )
                start()
            }
        }

        private fun animateView(
            view: View,
            startBoundsScale: Float,
            endBoundsScale: Float,
            startAlpha: Float,
            endAlpha: Float,
            delay: Long = 0,
        ) {
            animators +=
                ObjectAnimator.ofFloat(view, SCALE_X, startBoundsScale, endBoundsScale).apply {
                    duration = MENU_BOUNDS_ANIM_DURATION
                }
            animators +=
                ObjectAnimator.ofFloat(view, SCALE_Y, startBoundsScale, endBoundsScale).apply {
                    duration = MENU_BOUNDS_ANIM_DURATION
                }
            animators +=
                ObjectAnimator.ofFloat(view, ALPHA, startAlpha, endAlpha).apply {
                    duration = MENU_ALPHA_ANIM_DURATION
                    startDelay = delay
                }
        }

        private fun createAnimatorSet(): AnimatorSet {
            val animatorSet = AnimatorSet().apply { playTogether(animators) }
            animators.clear()
            return animatorSet
        }

        companion object {
            private const val MENU_RADIUS_DP = 26f
            private const val ICON_WIDTH_DP = 204f
            private const val ICON_HEIGHT_DP = 136f
            private const val ICON_RADIUS_DP = 16f
            private const val ICON_MARGIN_DP = 16f
            private const val ICON_HOVER_BORDER_WIDTH_DP = 2f
            private const val ICON_HOVER_BORDER_GAP_DP = 2f
            private const val CLOSE_ICON_SIZE_DP = 20f
            private const val CLOSE_ICON_PADDING_DP = 2f
            private const val CLOSE_ICON_MARGIN_DP = 8f
            private const val MENU_ELEVATION_DP = 1f
            private const val FALLBACK_ICON_SIZE_DP = 48f
            // LINT.IfChange(MENU_MAX_ICONS_PER_ROW)
            private const val MENU_MAX_ICONS_PER_ROW = 3
            // LINT.ThenChange(../../../../../../../../tests/e2e/desktopmode/scenarios/src/com/android/wm/shell/scenarios/ManageOpenInstances.kt)
            private const val MENU_MAX_ROWS_BEFORE_SCROLL = 2
            private const val MENU_BOUNDS_ANIM_DURATION = 200L
            private const val MENU_BOUNDS_SHRUNK_SCALE = 0.8f
            private const val MENU_BOUNDS_FULL_SCALE = 1f
            private const val MENU_ALPHA_ANIM_DURATION = 100L
            private const val MENU_ALPHA_ANIM_DELAY = 50L
            private const val MENU_START_ALPHA = 0f
            private const val MENU_FULL_ALPHA = 1f
            private const val MIN_INSTANCES_TO_SHOW_MENU = 2
            private const val SNAPSHOT_TINT_COLOR = 0x29000000
        }
    }
}
