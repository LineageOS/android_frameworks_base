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

package test.virtualtouchpaddemo

import android.app.Activity
import android.hardware.input.InputManager
import android.hardware.input.VirtualTouchEvent
import android.hardware.input.VirtualTouchpad
import android.hardware.input.VirtualTouchpadConfig
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View

class MainActivity : Activity() {
    private var touchpad: VirtualTouchpad? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val touchpadArea = findViewById<View>(R.id.touchpad_area)
        touchpadArea.setOnTouchListener { v, event ->
            v.requestUnbufferedDispatch(event)
            val tp = touchpad ?: return@setOnTouchListener true
            val actionMasked = event.actionMasked
            val actionIndex = event.actionIndex
            val virtualEvents = Array<VirtualTouchEvent?>(event.pointerCount) { null }
            val eventTimeNanos = SystemClock.uptimeNanos()

            for (pointerIndex in 0 until event.pointerCount) {
                val pointerAction =
                    when (actionMasked) {
                        MotionEvent.ACTION_POINTER_DOWN,
                        MotionEvent.ACTION_POINTER_UP -> {
                            if (pointerIndex == actionIndex) actionMasked
                            else MotionEvent.ACTION_MOVE
                        }
                        else -> actionMasked
                    }

                val virtualAction = getVirtualTouchEventAction(pointerAction)

                virtualEvents[pointerIndex] =
                    VirtualTouchEvent.Builder()
                        .setEventTimeNanos(eventTimeNanos)
                        .setPointerId(event.getPointerId(pointerIndex))
                        .setAction(virtualAction)
                        .setPressure(event.getPressure(pointerIndex) * PRESSURE_SCALE_FACTOR)
                        .setMajorAxisSize(event.getTouchMajor(pointerIndex))
                        .setToolType(getVirtualTouchEventToolType(pointerAction))
                        .setX(event.getX(pointerIndex))
                        .setY(event.getY(pointerIndex))
                        .build()
            }

            tp.sendTouchEvents(virtualEvents.filterNotNull().toTypedArray())
            true
        }
    }

    private fun getVirtualTouchEventAction(action: Int): Int {
        return when (action) {
            MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_DOWN -> VirtualTouchEvent.ACTION_DOWN
            MotionEvent.ACTION_POINTER_UP,
            MotionEvent.ACTION_UP -> VirtualTouchEvent.ACTION_UP
            MotionEvent.ACTION_CANCEL -> VirtualTouchEvent.ACTION_CANCEL
            else -> VirtualTouchEvent.ACTION_MOVE
        }
    }

    private fun getVirtualTouchEventToolType(action: Int): Int {
        return when (action) {
            MotionEvent.ACTION_CANCEL -> VirtualTouchEvent.TOOL_TYPE_PALM
            else -> VirtualTouchEvent.TOOL_TYPE_FINGER
        }
    }

    override fun onStart() {
        super.onStart()
        val inputManager = getSystemService(InputManager::class.java)

        val display = display!!
        val config = VirtualTouchpadConfig()
        config.width = display.mode.physicalWidth
        config.height = display.mode.physicalHeight
        config.densityXDpi = resources.configuration.densityDpi
        config.densityYDpi = resources.configuration.densityDpi
        config.associatedDisplayId = display.displayId
        config.name = "Virtual Touchpad Demo Device"

        touchpad = inputManager.createVirtualTouchpad(config)
    }

    override fun onStop() {
        super.onStop()
        touchpad?.close()
        touchpad = null
    }

    companion object {
        /**
         * Scale 0-1 Android pressure to 0-255 Linux kernel range to ensure the gesture engine
         * recognizes the touch as a firm press.
         */
        private const val PRESSURE_SCALE_FACTOR = 255f
    }
}
