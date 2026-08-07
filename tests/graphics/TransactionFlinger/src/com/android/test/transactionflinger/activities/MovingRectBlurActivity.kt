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

package com.android.test.transactionflinger.activities

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RenderNode
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import com.android.test.transactionflinger.Scene
import com.android.test.transactionflinger.scene

/**
 * A scene that translates an animating layer across a blurred region.
 */
class MovingRectBlurActivity : SceneActivity() {

    private var enableBlurThrottling = false
    private var toggleButton: Button? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        toggleButton = Button(this).apply {
            text = "Blur Throttling: OFF"
            setOnClickListener {
                enableBlurThrottling = !enableBlurThrottling
                text = if (enableBlurThrottling) "Blur Throttling: ON" else "Blur Throttling: OFF"
            }
        }
        val layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = 100
        }
        addContentView(toggleButton, layoutParams)
    }

    override fun obtainScene(): Scene {
        return scene {
            scene {
                content { data, width, height ->
                    drawColor(Color.WHITE, data, width, height)
                }
            }
            scene {
                var translation = 0.0
                var direction = 1
                content { data, width, height ->
                    drawColor(Color.BLACK, data, width, height)
                }
                properties { _ ->
                    translation += direction * 0.005
                    if (translation >= 0.75) {
                        translation = 0.75
                        direction = -1
                    } else if (translation <= 0.0) {
                        translation = 0.0
                        direction = 1
                    }

                    x = translation
                    y = 0.25
                }
                width = 0.25
                height = 0.5
            }
            scene {
                var lastDrawnWidth = -1
                var lastDrawnHeight = -1
                content { data, width, height ->
                    if (width == lastDrawnWidth && height == lastDrawnHeight) {
                        return@content null
                    }
                    lastDrawnWidth = width
                    lastDrawnHeight = height

                    val renderNode = RenderNode("cogsapp")
                    renderNode.setPosition(Rect(0, 0, width, height))
                    val paint = Paint()
                    paint.color = 0x99444444.toInt()
                    val canvas = renderNode.beginRecording(width, height)
                    canvas.drawRect(width * 0.25f, height * 0.25f, width * 0.75f, height * 0.75f, paint)
                    renderNode.endRecording()
                    renderNode
                }
                properties { _ ->
                    blurRegion = Scene.BlurRegion(
                        100.0f, 1.0f,
                        0.25f, 0.25f, 0.75f, 0.75f, 0.0f,
                        0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f,
                    )
                    blurThrottlingTargetFps = if (this@MovingRectBlurActivity.enableBlurThrottling) 60 else 0
                }
            }
        }
    }
}
