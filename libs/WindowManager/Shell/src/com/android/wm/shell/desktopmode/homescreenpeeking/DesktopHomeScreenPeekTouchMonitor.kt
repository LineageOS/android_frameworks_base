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

package com.android.wm.shell.desktopmode.homescreenpeeking

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Region
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.WindowManager.LayoutParams
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
import android.view.WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY
import android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
import android.view.WindowlessWindowManager
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.R
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.desktopmode.data.DesktopRepository.Companion.INVALID_DESK_ID
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekState.OnPeekStateChangeListener
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry

/**
 * Monitors touch events for Desktop Home Screen Peeking.
 *
 * This monitor uses a "windowless window" to intercept touches. While in the "Peeked" state, it
 * intercepts taps over tasks to trigger an unpeek. It is also designed to persist throughout the
 * desk's lifecycle to detect taps on the wallpaper or DesktopWallpaperActivity to trigger the
 * initial peek.
 *
 * Tracking the monitor per-desk (or per-display) ensures it is tied to the desk lifecycle, properly
 * released when the desk is removed, and avoids re-initialization overhead during state
 * transitions.
 */
class DesktopHomeScreenPeekTouchMonitor(
    private val context: Context,
    private val displayController: DisplayController,
    private val shellExecutor: ShellExecutor,
    private val peekController: DesktopHomeScreenPeekController,
    private val peekState: DesktopHomeScreenPeekState,
    private val displayId: Int,
    private val transactionSupplier: TransactionSupplier,
    private val desksOrganizer: DesksOrganizer,
) {
    /** Factory to create an instance of [DesktopHomeScreenPeekTouchMonitor]. */
    fun interface PeekTouchMonitorFactory {
        fun create(displayId: Int): DesktopHomeScreenPeekTouchMonitor
    }

    private var inputLayer: TouchMonitorInputLayer? = null
    private var currentParentDeskId: Int? = INVALID_DESK_ID
    private val taskResizeTouchMarginPx =
        DragResizeWindowGeometry.getResizeEdgeHandleSize(context.resources)
    private val taskCornerResizeMarginPx =
        DragResizeWindowGeometry.getLargeResizeCornerSize(context.resources)

    private val peekStateListener =
        object : OnPeekStateChangeListener {
            override fun onPeekFinished(deskId: Int) {
                if (deskId != currentParentDeskId) return
                shellExecutor.execute { updateRegion(enable = true) }
            }

            override fun onUnpeekStarted(deskId: Int) {
                if (deskId != currentParentDeskId) return
                shellExecutor.execute { updateRegion(enable = false) }
            }
        }

    /** Initializes the touch monitor and starts listening to peek state changes. */
    fun onInitialized(parentSurface: SurfaceControl) =
        shellExecutor.execute {
            if (createInputLayer(parentSurface)) {
                peekState.addListener(peekStateListener)
            }
        }

    /** Releases all windowless window resources and removes state listeners. */
    fun release() =
        shellExecutor.execute {
            peekState.removeListener(peekStateListener)
            inputLayer?.viewHost?.release()
            inputLayer?.inputSurface?.let {
                transactionSupplier.get().remove(it).apply()
                it.release()
            }
            inputLayer = null
            currentParentDeskId = INVALID_DESK_ID
        }

    /** Reparents the touch interception surface to the desk with the given [deskId]. */
    fun setParentDesk(deskId: Int) {
        shellExecutor.execute {
            if (currentParentDeskId == deskId) return@execute
            inputLayer?.inputSurface?.let { surface ->
                val t = transactionSupplier.get()
                if (desksOrganizer.reparentToDesk(deskId, surface, t)) {
                    t.setLayer(surface, Int.MAX_VALUE).apply()
                    currentParentDeskId = deskId
                } else {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "%s: Reparent failed, touch monitor still parented to desk ID %d",
                        TAG,
                        currentParentDeskId,
                    )
                }
            }
        }
    }

    /**
     * Updates the touchable region of the windowless window. If enabled, the region is set to the
     * union of all peeked task bounds. If false, the touchable region is cleared.
     */
    private fun updateRegion(enable: Boolean) {
        val currentInputLayer = inputLayer ?: return
        val view = currentInputLayer.touchView
        val region = Region()
        if (enable) {
            calculateTouchableRegion(region)
        }
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "%s: updating touchable region: %s", TAG, region)
        currentInputLayer.peekWindowManager.setTouchableRegion(view, region)
        // Show/hide the surface.
        currentInputLayer.inputSurface.let { surface ->
            val t = transactionSupplier.get()
            if (enable) t.show(surface) else t.hide(surface)
            t.apply()
        }
    }

    private fun calculateTouchableRegion(region: Region) {
        val layout = displayController.getDisplayLayout(displayId)
        if (layout != null) {
            val screen = Rect(0, 0, layout.width(), layout.height())
            val deskId = currentParentDeskId?.takeIf { it != INVALID_DESK_ID } ?: return
            peekState.getAllPeekedTaskBounds(deskId).forEach { taskBounds ->
                addEdgeTouchRegion(taskBounds, screen, region)
                addCornerTouchRegions(taskBounds, region)
            }
        }
    }

    private fun addEdgeTouchRegion(bounds: Rect, screen: Rect, region: Region) {
        val boundsRect = Rect(bounds)
        boundsRect.inset(-taskResizeTouchMarginPx, -taskResizeTouchMarginPx)
        if (boundsRect.intersect(screen)) {
            region.op(boundsRect, Region.Op.UNION)
        }
    }

    private fun addCornerTouchRegions(bounds: Rect, region: Region) {
        val tempRect = Rect()
        val halfCornerMarginPx = taskCornerResizeMarginPx / 2
        fun unionCorner(x: Int, y: Int) {
            tempRect.set(
                x - halfCornerMarginPx,
                y - halfCornerMarginPx,
                x + halfCornerMarginPx,
                y + halfCornerMarginPx,
            )
            region.op(tempRect, Region.Op.UNION)
        }
        unionCorner(bounds.left, bounds.top)
        unionCorner(bounds.right, bounds.top)
        unionCorner(bounds.left, bounds.bottom)
        unionCorner(bounds.right, bounds.bottom)
    }

    /**
     * Orchestrates the initialization of the touch interception layer.
     *
     * This method coordinates the creation of the underlying SurfaceControl, the
     * SurfaceControlViewHost, and the View hierarchy, and initializes the touchable region in a
     * disabled state.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun createInputLayer(rootSurface: SurfaceControl): Boolean {
        val display = displayController.getDisplay(displayId)
        if (display == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: no display for display ID %d. Not creating peek touch monitor.",
                TAG,
                displayId,
            )
            return false
        }
        val displayContext = context.createDisplayContext(display)
        val layout = displayController.getDisplayLayout(displayId)
        if (layout == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: no display layout for display ID %d. Not creating peek touch monitor.",
                TAG,
                displayId,
            )
            return false
        }
        val inputSurface = createSurface(rootSurface)
        showOnTop(inputSurface)
        val peekWindowManager =
            PeekWindowManager(
                displayContext.resources.configuration,
                inputSurface,
                inputTransferToken = null,
            )
        val viewHost = SurfaceControlViewHost(displayContext, display, peekWindowManager, TAG)
        val touchView = createTouchView(displayContext)
        inputLayer = TouchMonitorInputLayer(viewHost, inputSurface, peekWindowManager, touchView)
        setView(touchView, layout)
        updateRegion(enable = false) // Disable touch region by default.
        return true
    }

    /** Returns a new SurfaceControl container layer attached to the rootSurface. */
    private fun createSurface(rootSurface: SurfaceControl) =
        SurfaceControl.Builder()
            .setName(TAG)
            .setContainerLayer()
            .setParent(rootSurface)
            .setCallsite(TAG)
            .build()

    /**
     * Positions the surface at the top-most layer and configures it for touch interception.
     *
     * This sets the Z-order to Int.MAX_VALUE and marks it as a trusted overlay so it can receive
     * touch events without security restrictions.
     */
    private fun showOnTop(surface: SurfaceControl) =
        transactionSupplier
            .get()
            .setLayer(surface, Int.MAX_VALUE)
            .setTrustedOverlay(surface, true)
            .apply()

    /** Creates a transparent View responsible for intercepting touch events. */
    private fun createTouchView(displayContext: Context) =
        View(displayContext).apply {
            setOnTouchListener { v, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        ProtoLog.v(
                            WM_SHELL_DESKTOP_MODE,
                            "%s: on touch ACTION_DOWN. Is peeking on display %d: %b",
                            TAG,
                            displayId,
                            peekController.isPeeking(displayId),
                        )
                        if (peekController.isPeeking(displayId)) {
                            peekController.unpeek(displayId)
                        }
                        // Perform click for accessibility when handling the touch event.
                        v.performClick()
                        true
                    }
                    else -> false
                }
            }
            contentDescription =
                displayContext.getString(R.string.desktop_mode_peek_touch_region_description)
        }

    /**
     * Attaches the touch interception view to the SurfaceControlViewHost.
     *
     * Configures the layout parameters to ensure the view acts as a transparent, trusted
     * application overlay that spans the entire display layout without stealing focus.
     */
    private fun setView(touchView: View, layout: DisplayLayout) =
        inputLayer
            ?.viewHost
            ?.setView(
                touchView,
                LayoutParams(
                        layout.width(),
                        layout.height(),
                        TYPE_APPLICATION_OVERLAY,
                        FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCH_MODAL,
                        PixelFormat.TRANSPARENT,
                    )
                    .apply {
                        privateFlags = PRIVATE_FLAG_TRUSTED_OVERLAY
                        title = "PeekInputMonitor"
                    },
            )

    /** WindowlessWindowManager implementation that exposes setTouchRegion. */
    private class PeekWindowManager(
        configuration: Configuration,
        surfaceControl: SurfaceControl,
        inputTransferToken: android.window.InputTransferToken?,
    ) : WindowlessWindowManager(configuration, surfaceControl, inputTransferToken) {
        fun setTouchableRegion(view: View, region: Region) =
            view.windowToken?.let { setTouchRegion(it, region) }
    }

    private data class TouchMonitorInputLayer(
        val viewHost: SurfaceControlViewHost,
        val inputSurface: SurfaceControl,
        val peekWindowManager: PeekWindowManager,
        val touchView: View,
    )

    companion object {
        private const val TAG = "DesktopHomeScreenPeekTouchMonitor"
    }
}
