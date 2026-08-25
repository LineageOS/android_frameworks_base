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

package com.android.wm.shell.splitscreen

import android.annotation.UiContext
import android.content.Context

import com.android.internal.annotations.VisibleForTesting

import android.graphics.Rect
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_MODES
import com.android.wm.shell.R
import android.view.SurfaceControl
import android.view.View
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction

import androidx.core.graphics.toRect
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.hierarchy.containers.ViewOverlayContainer
import com.android.wm.shell.hierarchy.properties.DisplayContainerProperties

/**
 * Manages leashes, viewhosts, and gestures/positioning for split-screen divider lines.
 */
class SplitDividerController(
    @UiContext val context: Context,
    val delegate: LayoutDelegate
) {

    interface LayoutDelegate {
        val minPositionOffset: Float
        fun getDividerWindowWidth(displayId: Int): Int
        fun calculateLayout(rootBounds: Rect, count: Int, displayId: Int = 0): LayoutResult
        fun layoutChildren(root: Container, childRoots: List<Container>, wct: WindowContainerTransaction)
    }

    val dividerWindowWidth: Int = context.resources.getDimensionPixelSize(
            R.dimen.split_divider_bar_width
        )

    /**
     * The [Container] representing the target display hosting this divider controller.
     *
     * Used to create the display-scoped [Context] for inflating and measuring [MultiDividerView],
     * and serves as the parent surface for the divider's [ViewOverlayContainer] to ensure the
     * divider bar is rendered directly on the top-level display root above task layers.
     */
    private var displayContainer: Container? = null

    private val verticalDividers = ArrayList<DividerViewInfo>()
    private val horizontalDividers = ArrayList<DividerViewInfo>()

    val verticalDividerPositions = FloatArray(SplitLayoutManager.MAX_ALLOWED_TASKS - 1)
    val horizontalDividerPositions = FloatArray(SplitLayoutManager.MAX_ALLOWED_TASKS - 1)

    private val dragController by lazy { SplitDragController(delegate) }

    private var splitRoot: Container? = null
    private var childRoots: List<Container>? = null
    private var applyTransactionCallback: ((WindowContainerTransaction, String) -> Unit)? = null
    private var displayId: Int = 0

    private val dividerCallbacks = object : MultiDividerView.Callbacks {
        override fun onDrag(isVerticalDivider: Boolean, delta: Int, finished: Boolean) {
            this@SplitDividerController.onDrag(isVerticalDivider, delta, finished)
        }

        override fun onLayoutChanged() {
            this@SplitDividerController.updateDividers()
        }

        override fun getDividerWidth(): Int {
            return dividerWindowWidth
        }
    }

    fun initializeForDisplay(
        display: Container,
        splitRoot: Container,
        applyTransactionCallback: (WindowContainerTransaction, String) -> Unit,
    ) {
        val displayProps = display.props<DisplayContainerProperties>()
        val displayId = displayProps.displayId
        this.displayId = displayId
        cleanupForDisplay(displayId)
        this.displayContainer = display

        this.applyTransactionCallback = applyTransactionCallback
        this.splitRoot = splitRoot

        val displayBounds = displayProps.bounds.toRect()
        verticalDividerPositions[0] = displayBounds.width() / 2f
        horizontalDividerPositions[0] = displayBounds.height() / 2f

        ProtoLog.d(
            WM_SHELL_MODES,
            "initializeForDisplay: displayBounds=%s",
            displayBounds.toString()
        )
    }

    @VisibleForTesting
    fun setRootsForTest(
        splitRoot: Container,
        childRoots: List<Container>,
        applyTransactionCallback: (WindowContainerTransaction, String) -> Unit = { _, _ -> }
    ) {
        this.splitRoot = splitRoot
        this.childRoots = childRoots
        this.applyTransactionCallback = applyTransactionCallback
    }

    /**
     * Gets an existing vertical divider at the specified index or creates a new one if it doesn't
     * exist.
     *
     * @param index The position in the vertical dividers list (0 for primary, 1+ for secondary
     *  dividers).
     * @param dividerWindowWidth The thickness of the divider window in pixels.
     * @param bounds The bounds used to calculate the initial dimensions and positioning.
     * @param splitRoot The root split container whose leash will be the parent of the divider's
     *  surface.
     */
    private fun getOrCreateVerticalDivider(
        index: Int,
        dividerWindowWidth: Int,
        bounds: Rect,
        splitRoot: Container
    ): DividerViewInfo {
        require(index < SplitLayoutManager.MAX_ALLOWED_TASKS - 1) {
            "Divider index $index is out of bounds (max" +
                    " ${SplitLayoutManager.MAX_ALLOWED_TASKS - 2})"
        }

        while (verticalDividers.size <= index) {
            verticalDividers.add(DividerViewInfo())
        }
        val divider = verticalDividers[index]
        if (divider.overlay != null) return divider

        val vertBounds =
            Rect(bounds).apply {
                val midX = centerX()
                left = midX - dividerWindowWidth / 2
                right = midX + dividerWindowWidth / 2
            }
        ProtoLog.d(
            WM_SHELL_MODES,
            "setupVerticalDivider %d: vertBounds=%s",
            index,
            vertBounds.toString()
        )
        val displayContext = displayContainer?.props<DisplayContainerProperties>()?.
                createWindowContext(context) ?: context

        val dividerView = MultiDividerView(displayContext).apply {
            isVerticalDivider = true
            addCallback(dividerCallbacks)
        }

        val overlay = ViewOverlayContainer(
            WindowContainerToken.createProxy(":split_vertical_divider_$index"),
            { _, _ -> dividerView },
            overrideWidth = vertBounds.width(),
            overrideHeight = vertBounds.height()
        )
        overlay.parent = splitRoot
        overlay.initialize(displayContext)

        divider.overlay = overlay
        divider.dividerView = dividerView
        return divider
    }

    /**
     * Gets an existing horizontal divider at the specified index or creates a new one if it doesn't exist.
     *
     * @param index The position in the horizontal dividers list (0 for primary, 1+ for secondary dividers).
     * @param dividerWindowWidth The thickness of the divider window in pixels.
     * @param bounds The bounds used to calculate the initial dimensions and positioning.
     * @param splitRoot The root split container whose leash will be the parent of the divider's surface.
     */
    private fun getOrCreateHorizontalDivider(
        index: Int,
        dividerWindowWidth: Int,
        bounds: Rect,
        splitRoot: Container
    ): DividerViewInfo {
        require(index < SplitLayoutManager.MAX_ALLOWED_TASKS - 1) {
            "Divider index $index is out of bounds (max ${SplitLayoutManager.MAX_ALLOWED_TASKS - 2})"
        }

        while (horizontalDividers.size <= index) {
            horizontalDividers.add(DividerViewInfo())
        }
        val divider = horizontalDividers[index]
        if (divider.overlay != null) return divider

        val horizBounds =
            Rect(bounds).apply {
                val midY = centerY()
                top = midY - dividerWindowWidth / 2
                bottom = midY + dividerWindowWidth / 2
            }
        ProtoLog.d(
            WM_SHELL_MODES,
            "setupHorizontalDivider %d: horizBounds=%s",
            index,
            horizBounds.toString()
        )
        val displayContext = displayContainer?.props<DisplayContainerProperties>()?.
                createWindowContext(context) ?: context
        
        val dividerView = MultiDividerView(displayContext).apply {
            isVerticalDivider = false
            addCallback(dividerCallbacks)
        }
        
        val overlay = ViewOverlayContainer(
            WindowContainerToken.createProxy(":split_horizontal_divider_$index"),
            { _, _ -> dividerView },
            overrideWidth = horizBounds.width(),
            overrideHeight = horizBounds.height()
        )
        overlay.parent = splitRoot
        overlay.initialize(displayContext)

        divider.overlay = overlay
        divider.dividerView = dividerView
        return divider
    }

    @Suppress("UnusedParameter")
    fun cleanupForDisplay(displayId: Int) {
        val tx = android.view.SurfaceControl.Transaction()
        verticalDividers.forEach { it.overlay?.release(tx) }
        verticalDividers.clear()
        horizontalDividers.forEach { it.overlay?.release(tx) }
        horizontalDividers.clear()
        tx.apply()
    }

    fun setChildRoots(childRoots: List<Container>) {
        this.childRoots = childRoots
    }

    fun updateDividersLayout(
        layout: LayoutResult,
        rootBounds: Rect
    ) {
        val root = splitRoot ?: return
        val dividerWindowWidth = delegate.getDividerWindowWidth(displayId)

        // Hide all dividers by default
        verticalDividers.forEach { it.dividerView?.visibility = View.GONE }
        horizontalDividers.forEach { it.dividerView?.visibility = View.GONE }

        if (layout.shouldShowVerticalDivider) {
            val divider = getOrCreateVerticalDivider(0, dividerWindowWidth, rootBounds, root)
            divider.dividerView?.visibility = View.VISIBLE
            updateDividerOverlaySurface(
                divider,
                layout.verticalDividerBounds,
                layout.verticalDividerCrop,
                root.leash
            )
            val activeLength = layout.verticalDividerCrop?.height() ?: rootBounds.height()
            divider.dividerView?.updateHandleLayout(activeLength)
        }

        if (layout.shouldShowHorizontalDivider) {
            val divider = getOrCreateHorizontalDivider(0, dividerWindowWidth, rootBounds, root)
            divider.dividerView?.visibility = View.VISIBLE
            updateDividerOverlaySurface(
                divider,
                layout.horizontalDividerBounds,
                layout.horizontalDividerCrop,
                root.leash
            )
            val activeLength = layout.horizontalDividerCrop?.width() ?: rootBounds.width()
            divider.dividerView?.updateHandleLayout(activeLength)
        }
    }

    /**
     * Updates divider overlay bounds and reparents to [rootLeash] at top z-order using a
     * standalone transaction so changes take effect immediately in SurfaceFlinger.
     *
     * @param divider The target divider's view and overlay container info.
     * @param bounds The absolute bounds on screen where the divider surface should be positioned.
     * @param crop Optional crop rectangle to apply to the divider surface during animations.
     * @param rootLeash The top-level display split root surface leash to parent the overlay to.
     */
    private fun updateDividerOverlaySurface(
        divider: DividerViewInfo,
        bounds: Rect,
        crop: Rect?,
        rootLeash: SurfaceControl
    ) {
        val overlay = divider.overlay ?: return
        val surface = overlay.surface

        // Keep overlay container configuration bounds in sync with divider bounds
        overlay.props.config.windowConfiguration.setBounds(bounds)

        val tx = SurfaceControl.Transaction()
        if (rootLeash.isValid) {
            overlay.leash?.let { overlayLeash ->
                tx.reparent(overlayLeash, rootLeash)
            }
            tx.show(rootLeash)
        }

        surface.setBounds(tx, android.graphics.RectF(bounds))
        surface.setLayer(tx, Integer.MAX_VALUE)
        surface.setCrop(tx, crop)
        surface.show(tx)
        tx.apply()
    }

    fun onDrag(isVerticalDivider: Boolean, delta: Int, finished: Boolean) {
        val root = splitRoot ?: return
        val children = childRoots ?: return
        val callback = checkNotNull(applyTransactionCallback) {
            "initializeForDisplay must be called before onDrag"
        }

        dragController.onDrag(
            isVerticalDivider,
            delta,
            finished,
            root,
            children,
            verticalDividers,
            horizontalDividers,
            displayId,
            verticalDividerPositions,
            horizontalDividerPositions,
            callback
        )
    }

    fun updateDividers() {
        val root = splitRoot ?: return
        val count = childRoots?.size ?: 0
        val rootBounds = root.props.bounds.toRect()
        val layoutResult = delegate.calculateLayout(rootBounds, count, displayId)
        updateDividersLayout(layoutResult, rootBounds)
    }


}
