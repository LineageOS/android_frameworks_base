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

import android.content.Context
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_MODES
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import com.android.wm.shell.R
import com.android.wm.shell.common.split.DividerHandleView

/**
 * A custom Divider View hosting a standard translucent background and a centered [DividerHandleView].
 */
class MultiDividerView(context: Context) : FrameLayout(context), View.OnTouchListener {


    var isVerticalDivider: Boolean = true
        set(value) {
            field = value
            handle.setIsLeftRightSplit(value)
            updateLayout()
        }

    interface Callbacks {
        fun onDrag(isVerticalDivider: Boolean, delta: Int, finished: Boolean)
        fun onLayoutChanged()
        fun getDividerWidth(): Int
    }

    private val callbacks = mutableListOf<Callbacks>()
    private val dividerBar: View
    private val handle: DividerHandleView

    init {
        ProtoLog.d(WM_SHELL_MODES, "MultiDividerView initialized")
        dividerBar =
            View(context).apply {
                setBackgroundResource(R.color.split_divider_background)
                addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
                    ProtoLog.d(
                        WM_SHELL_MODES,
                        "dividerBar laid out: %dx%d at (%d, %d)",
                        right - left,
                        bottom - top,
                        left,
                        top
                    )
                }
            }

        val barLp = LayoutParams(MATCH_PARENT, MATCH_PARENT)
        addView(dividerBar, barLp)

        handle =
            DividerHandleView(context, null).apply {
                id = R.id.docked_divider_handle
                layoutParams = LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER)
            }
        addView(handle)

        setOnTouchListener(this)
    }

    fun addCallback(callback: Callbacks) {
        callbacks.add(callback)
        updateLayout()
    }

    private fun updateLayout() {
        val barSize = callbacks.firstOrNull()?.getDividerWidth() ?: resources.getDimensionPixelSize(
            com.android.wm.shell.R.dimen.split_divider_handle_region_width
        )

        val lp = dividerBar.layoutParams as? LayoutParams
        if (lp != null) {
            lp.width = if (isVerticalDivider) barSize else MATCH_PARENT
            lp.height = if (isVerticalDivider) MATCH_PARENT else barSize
            lp.gravity = Gravity.CENTER
            dividerBar.layoutParams = lp
            ProtoLog.d(
                WM_SHELL_MODES,
                "MultiDividerView updateLayout: width=%d, height=%d",
                lp.width,
                lp.height
            )
        }
    }

    fun updateHandleLayout(activeLength: Int) {
        val lp = handle.layoutParams as? LayoutParams
        if (lp != null) {
            if (isVerticalDivider) {
                lp.width = MATCH_PARENT
                lp.height = activeLength
                lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            } else {
                lp.width = activeLength
                lp.height = MATCH_PARENT
                lp.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
            }
            handle.layoutParams = lp
        }
    }

    private var lastWidth = 0
    private var lastHeight = 0

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val w = right - left
        val h = bottom - top
        if (w != lastWidth || h != lastHeight) {
            ProtoLog.d(
                WM_SHELL_MODES,
                "onLayout: size changed from %dx%d to %dx%d",
                lastWidth,
                lastHeight,
                w,
                h
            )
            lastWidth = w
            lastHeight = h
            post { callbacks.forEach { it.onLayoutChanged() } }
        }
    }

    private var lastTouchPos: Int = 0
    override fun onTouch(v: View?, event: MotionEvent?): Boolean {
        if (event == null) return false
        val touchPos = if (isVerticalDivider) event.rawX.toInt() else event.rawY.toInt()

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchPos = touchPos
                ProtoLog.d(
                    WM_SHELL_MODES,
                    "onTouch: ACTION_DOWN at %d",
                    touchPos
                )
                handle.setTouching(true /* touching */, true /* animate */)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val delta = touchPos - lastTouchPos
                lastTouchPos = touchPos
                ProtoLog.d(
                    WM_SHELL_MODES,
                    "onTouch: ACTION_MOVE delta=%d",
                    delta
                )
                if (delta != 0) {
                    callbacks.forEach { it.onDrag(isVerticalDivider, delta, false /* finished */) }
                }
                return true
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                ProtoLog.d(
                    WM_SHELL_MODES,
                    "onTouch: ACTION_UP/CANCEL"
                )
                handle.setTouching(false /* touching */, true /* animate */)
                callbacks.forEach { it.onDrag(isVerticalDivider, 0 /* delta */, true /* finished */) }
                return true
            }
        }
        return false
    }
}
