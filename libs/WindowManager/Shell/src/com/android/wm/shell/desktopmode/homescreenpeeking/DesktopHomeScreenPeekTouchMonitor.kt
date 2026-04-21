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
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekState.OnPeekStateChangeListener
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.annotations.ShellMainThread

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
    @ShellMainThread private val shellExecutor: ShellExecutor,
    private val peekController: DesktopHomeScreenPeekController,
    private val peekState: DesktopHomeScreenPeekState,
    private val rootSurface: SurfaceControl,
    private val displayId: Int,
    private val transactionSupplier: TransactionSupplier,
) {
    /** Factory to create an instance of [DesktopHomeScreenPeekTouchMonitor]. */
    fun interface PeekTouchMonitorFactory {
        fun create(rootSurface: SurfaceControl, displayId: Int): DesktopHomeScreenPeekTouchMonitor
    }

    private var viewHost: SurfaceControlViewHost? = null
    private var inputSurface: SurfaceControl? = null
    private var peekWindowManager: PeekWindowManager? = null
    private var touchView: View? = null

    private val peekStateListener =
        object : OnPeekStateChangeListener {
            override fun onPeekFinished(displayId: Int) {
                if (displayId != this@DesktopHomeScreenPeekTouchMonitor.displayId) return
                shellExecutor.execute { updateRegion(enable = true) }
            }

            override fun onUnpeekStarted(displayId: Int) {
                if (displayId != this@DesktopHomeScreenPeekTouchMonitor.displayId) return
                shellExecutor.execute { updateRegion(enable = false) }
            }
        }

    /** Initializes the touch monitor and starts listening to peek state changes. */
    fun onInitialized() =
        shellExecutor.execute {
            if (createInputLayer()) {
                peekState.addListener(peekStateListener)
            }
        }

    /** Releases all windowless window resources and removes state listeners. */
    fun release() =
        shellExecutor.execute {
            peekState.removeListener(peekStateListener)
            viewHost?.release()
            inputSurface?.let {
                transactionSupplier.get().remove(it).apply()
                it.release()
            }
            inputSurface = null
        }

    /**
     * Updates the touchable region of the windowless window. If enabled, the region is set to the
     * union of all peeked task bounds. If false, the touchable region is cleared.
     */
    private fun updateRegion(enable: Boolean) {
        val view = touchView ?: return
        val region = Region()
        if (enable) {
            val layout = displayController.getDisplayLayout(displayId)
            if (layout != null) {
                val screen = Rect(0, 0, layout.width(), layout.height())
                peekState.getAllPeekedTaskBounds().forEach {
                    val r = Rect(it)
                    if (r.intersect(screen)) region.op(r, Region.Op.UNION)
                }
            }
        }
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "%s: updating touchable region: %s", TAG, region)
        peekWindowManager?.setTouchableRegion(view, region)
        inputSurface?.let { surface ->
            val t = transactionSupplier.get()
            if (enable) t.show(surface) else t.hide(surface)
            t.apply()
        }
    }

    /**
     * Orchestrates the initialization of the touch interception layer.
     *
     * This method coordinates the creation of the underlying SurfaceControl, the
     * SurfaceControlViewHost, and the View hierarchy, and initializes the touchable region in a
     * disabled state.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun createInputLayer(): Boolean {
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
        createSurface().also { surface ->
            inputSurface = surface
            showOnTop(surface)
            // Set up a custom WindowManager to handle the surface's input channel,
            // and bind a ViewHost to render our view hierarchy into the surface.
            PeekWindowManager(
                    displayContext.resources.configuration,
                    surface,
                    inputTransferToken = null,
                )
                .also { wm ->
                    peekWindowManager = wm
                    viewHost = SurfaceControlViewHost(displayContext, display, wm, TAG)
                }
        }
        createTouchView(displayContext).also { view ->
            touchView = view
            setView(view, layout)
        }
        updateRegion(enable = false) // Disable touch region by default.
        return true
    }

    /** Returns a new SurfaceControl container layer attached to the rootSurface. */
    private fun createSurface() =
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

    /**
     * Creates a transparent View responsible for intercepting touch events.
     *
     * When clicked, this view evaluates the current peek state and triggers PeekController.unpeek
     * if a peek is active.
     */
    private fun createTouchView(displayContext: Context) =
        View(displayContext).apply {
            setOnClickListener {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "%s: onClick. Is peeking: %b",
                    TAG,
                    peekController.isPeeking(),
                )
                if (peekController.isPeeking()) peekController.unpeek()
            }
        }

    /**
     * Attaches the touch interception view to the SurfaceControlViewHost.
     *
     * Configures the layout parameters to ensure the view acts as a transparent, trusted
     * application overlay that spans the entire display layout without stealing focus.
     */
    private fun setView(touchView: View, layout: DisplayLayout) =
        viewHost?.setView(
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

    companion object {
        private const val TAG = "DesktopHomeScreenPeekTouchMonitor"
    }
}
