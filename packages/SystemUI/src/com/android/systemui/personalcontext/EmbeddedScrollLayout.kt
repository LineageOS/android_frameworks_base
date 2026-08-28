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
import android.widget.FrameLayout

/**
 * Custom [FrameLayout] container used by [VisualizerViewHostService] to hold inflated [RemoteViews]
 * provided by the visualizer that do not require horizontal scrolling.
 *
 * Uses [NestedScrollTouchHelper] to forward vertical/horizontal nested scroll events and fling
 * velocities to clients. Only supports one nested scroll axis at a time.
 */
class EmbeddedScrollLayout(context: Context, clientInfo: InsightSurfaceClientInfo) :
    FrameLayout(context), VisualizerContainer {

    override val scrollsHorizontally: Boolean
        get() = false

    private val touchHelper =
        NestedScrollTouchHelper(
            hostView = this,
            clientInfo = clientInfo,
            canHostScrollHorizontally = { scrollsHorizontally },
        )

    override fun onClientInfoUpdated(clientInfo: InsightSurfaceClientInfo) {
        touchHelper.onClientInfoUpdated(clientInfo)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Return true to consume touches when no child consumes ACTION_DOWN,
        // ensuring the window delivers subsequent ACTION_MOVE events for nested scrolling.
        return true
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean =
        touchHelper.dispatchTouchEvent(ev) { event -> super.dispatchTouchEvent(event) }
}
