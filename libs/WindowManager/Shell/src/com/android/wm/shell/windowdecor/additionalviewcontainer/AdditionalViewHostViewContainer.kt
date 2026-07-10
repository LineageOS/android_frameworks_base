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

package com.android.wm.shell.windowdecor.additionalviewcontainer

import android.content.Context
import android.graphics.PixelFormat
import android.view.Display
import android.view.SurfaceControl
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.WindowManager
import android.view.WindowlessWindowManager
import java.util.function.Supplier

/**
 * An [AdditionalViewContainer] that uses a [SurfaceControlViewHost] to show the window. Intended
 * for view containers in freeform tasks that do not extend beyond task bounds.
 */
class AdditionalViewHostViewContainer(
    private val windowSurface: SurfaceControl,
    private val windowViewHost: SurfaceControlViewHost,
    private val transactionSupplier: Supplier<SurfaceControl.Transaction>,
) : AdditionalViewContainer() {

    override val view
        get() = windowViewHost.view

    override fun releaseView() {
        windowViewHost.requestInputFocus(false)
        windowViewHost.release()
        val t = transactionSupplier.get()
        t.remove(windowSurface)
        t.apply()
    }

    override fun setPosition(t: SurfaceControl.Transaction, x: Float, y: Float) {
        val surfaceInsets = (view?.layoutParams as? WindowManager.LayoutParams)?.surfaceInsets
        val surfaceX = x - (surfaceInsets?.left ?: 0)
        val surfaceY = y - (surfaceInsets?.top ?: 0)
        t.setPosition(windowSurface, surfaceX, surfaceY)
    }

    override fun setPositionAndSize(
        t: SurfaceControl.Transaction,
        x: Float,
        y: Float,
        width: Int,
        height: Int,
    ) {
        val lp = view?.layoutParams as? WindowManager.LayoutParams ?: return
        val surfaceInsets = lp.surfaceInsets
        val surfaceX = x - (surfaceInsets?.left ?: 0)
        val surfaceY = y - (surfaceInsets?.top ?: 0)
        lp.width = width
        lp.height = height
        windowViewHost.relayout(lp)
        val surfaceWidth = width + lp.surfaceInsets.left + lp.surfaceInsets.right
        val surfaceHeight = height + lp.surfaceInsets.top + lp.surfaceInsets.bottom
        t.setWindowCrop(windowSurface, surfaceWidth, surfaceHeight)
        t.setPosition(windowSurface, surfaceX, surfaceY)
    }

    override fun requestWindowFocus(): Boolean {
        windowViewHost.requestInputFocus(true)
        return true
    }

    companion object {
        /**
         * Creates a new [AdditionalViewHostViewContainer] using surface insets to draw shadows with
         * elevation set on the [rootView].
         */
        fun create(
            context: Context,
            windowSurface: SurfaceControl,
            surfaceLayer: Int,
            x: Int,
            y: Int,
            width: Int,
            height: Int,
            flags: Int,
            display: Display,
            rootView: View,
            transactionSupplier: Supplier<SurfaceControl.Transaction>,
            callSite: String,
        ): AdditionalViewHostViewContainer {
            val lp =
                WindowManager.LayoutParams(
                        width,
                        height,
                        WindowManager.LayoutParams.TYPE_APPLICATION,
                        flags,
                        PixelFormat.TRANSPARENT,
                    )
                    .apply {
                        setTrustedOverlay()
                        setSurfaceInsets(rootView, true /* manual */, false /* preservePrevious */)
                    }
            val windowManager =
                WindowlessWindowManager(
                    context.resources.configuration,
                    windowSurface,
                    null, // HostInputToken
                )
            val viewHost = SurfaceControlViewHost(context, display, windowManager, callSite)
            viewHost.setView(rootView, lp)

            val surfaceX = (x - lp.surfaceInsets.left).toFloat()
            val surfaceY = (y - lp.surfaceInsets.top).toFloat()
            val surfaceWidth = (width + lp.surfaceInsets.left + lp.surfaceInsets.right).toFloat()
            val surfaceHeight = (height + lp.surfaceInsets.top + lp.surfaceInsets.bottom).toFloat()
            val t = transactionSupplier.get()
            t.setLayer(windowSurface, surfaceLayer)
                .setPosition(windowSurface, surfaceX, surfaceY)
                .setCrop(windowSurface, 0f, 0f, surfaceWidth, surfaceHeight)
                .show(windowSurface)
            t.apply()
            return AdditionalViewHostViewContainer(windowSurface, viewHost, transactionSupplier)
        }
    }
}
