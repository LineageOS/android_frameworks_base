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
import android.util.Log
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.HorizontalScrollView
import kotlin.math.abs

/**
 * Custom [HorizontalScrollView] used by [VisualizerViewHostService] to hold the inflated
 * [RemoteViews] provided by the visualizer.
 *
 * This is needed because [RemoteViews] does not support horizontal scrolling natively.
 *
 * Output scroll events to the given client based on the configured nested scroll axes.
 */
class EmbeddedHorizontalScrollView(
    context: Context,
    private val clientInfo: InsightSurfaceClientInfo,
) : HorizontalScrollView(context) {

    init {
        isFillViewport = true
        isHorizontalScrollBarEnabled = false
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var isNestedScrollingToClient = false
    private var activeNestedScrollAxes = SCROLL_AXIS_NONE
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = ev.rawX
                lastTouchY = ev.rawY
                isNestedScrollingToClient = false
                activeNestedScrollAxes = SCROLL_AXIS_NONE
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - lastTouchX
                val dy = ev.rawY - lastTouchY
                lastTouchX = ev.rawX
                lastTouchY = ev.rawY

                val isHorizontalDrag = abs(dx) >= abs(dy)
                if (isHorizontalDrag) {
                    val canScroll =
                        if (dx > 0) canScrollHorizontally(-1)
                        else if (dx < 0) canScrollHorizontally(1) else false
                    if (!canScroll && abs(dx) > touchSlop) {
                        val supportsHorizontal =
                            (clientInfo.nestedScrollAxes and SCROLL_AXIS_HORIZONTAL) != 0
                        if (supportsHorizontal) {
                            if (!isNestedScrollingToClient) {
                                isNestedScrollingToClient = true
                                activeNestedScrollAxes = SCROLL_AXIS_HORIZONTAL
                                Log.d(
                                    TAG,
                                    "Horizontal scroll edge reached: dispatching onScrollStart(SCROLL_AXIS_HORIZONTAL)",
                                )
                                try {
                                    clientInfo.onScrollStart(SCROLL_AXIS_HORIZONTAL)
                                } catch (e: Exception) {
                                    Log.e(
                                        TAG,
                                        "Failed to send onScrollStart event to client, id=${clientInfo.id}",
                                        e,
                                    )
                                }
                            }
                            Log.v(
                                TAG,
                                "Dispatching horizontal onScrollDelta(dx=$dx, dy=$dy) to clientInfo",
                            )
                            try {
                                clientInfo.onScrollDelta(dx, dy)
                            } catch (e: Exception) {
                                Log.e(
                                    TAG,
                                    "Failed to send onScrollDelta event to client, id=${clientInfo.id}",
                                    e,
                                )
                            }
                        }
                    }
                } else {
                    val supportsVertical =
                        (clientInfo.nestedScrollAxes and SCROLL_AXIS_VERTICAL) != 0
                    if (supportsVertical && abs(dy) > touchSlop) {

                        if (!isNestedScrollingToClient) {
                            isNestedScrollingToClient = true
                            activeNestedScrollAxes = SCROLL_AXIS_VERTICAL
                            Log.d(
                                TAG,
                                "Vertical scroll edge reached: dispatching onScrollStart(SCROLL_AXIS_VERTICAL)",
                            )
                            try {
                                clientInfo.onScrollStart(SCROLL_AXIS_VERTICAL)
                            } catch (e: Exception) {
                                Log.e(
                                    TAG,
                                    "Failed to send onScrollStart event to client, id=${clientInfo.id}",
                                    e,
                                )
                            }
                        }
                        Log.v(
                            TAG,
                            "Dispatching vertical onScrollDelta(dx=$dx, dy=$dy) to clientInfo",
                        )
                        try {
                            clientInfo.onScrollDelta(dx, dy)
                        } catch (e: Exception) {
                            Log.e(
                                TAG,
                                "Failed to send onScrollDelta event to client, id=${clientInfo.id}",
                                e,
                            )
                        }
                    }
                }
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                if (isNestedScrollingToClient) {
                    isNestedScrollingToClient = false
                    Log.d(TAG, "Touch ended at scroll edge: dispatching onScrollStop to clientInfo")
                    try {
                        clientInfo.onScrollStop(activeNestedScrollAxes, 0f, 0f)
                    } catch (e: Exception) {
                        Log.e(
                            TAG,
                            "Failed to send onScrollStop event to client, id=${clientInfo.id}",
                            e,
                        )
                    }
                    activeNestedScrollAxes = SCROLL_AXIS_NONE
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    companion object {
        private const val TAG = "EmbeddedHorizScrollView"
    }
}
