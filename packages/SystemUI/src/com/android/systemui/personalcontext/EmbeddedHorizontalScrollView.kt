/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.systemui.personalcontext

import android.content.Context
import android.service.personalcontext.embedded.InsightSurfaceClientInfo
import android.view.MotionEvent
import android.widget.HorizontalScrollView

/**
 * Custom [HorizontalScrollView] used by [VisualizerViewHostService] to hold inflated [RemoteViews]
 * provided by the visualizer when horizontal overflow scrolling is needed.
 *
 * This is needed because [RemoteViews] does not support horizontal scrolling natively.
 *
 * Enables native horizontal panning and uses [NestedScrollTouchHelper] to forward
 * vertical/horizontal nested scroll events and fling velocities to clients. Only supports one
 * nested scroll axis at a time.
 */
class EmbeddedHorizontalScrollView(context: Context, clientInfo: InsightSurfaceClientInfo) :
    HorizontalScrollView(context), VisualizerContainer {

    override val scrollsHorizontally: Boolean
        get() = true

    init {
        isFillViewport = true
        isHorizontalScrollBarEnabled = false
    }

    private val touchHelper =
        NestedScrollTouchHelper(
            hostView = this,
            clientInfo = clientInfo,
            canHostScrollHorizontally = { direction -> super.canScrollHorizontally(direction) },
        )

    override fun onClientInfoUpdated(clientInfo: InsightSurfaceClientInfo) {
        touchHelper.onClientInfoUpdated(clientInfo)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (touchHelper.isLockedToVertical()) {
            // Block HorizontalScrollView from intercepting touches when gesture is locked to
            // vertical
            return false
        }
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (touchHelper.isLockedToVertical()) {
            // Block HorizontalScrollView from panning horizontally when gesture is locked to
            // vertical
            return false
        }
        return super.onTouchEvent(ev)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean =
        touchHelper.dispatchTouchEvent(ev) { event -> super.dispatchTouchEvent(event) }
}
