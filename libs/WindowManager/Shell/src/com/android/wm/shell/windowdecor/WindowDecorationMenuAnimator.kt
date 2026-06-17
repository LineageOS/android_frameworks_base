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

package com.android.wm.shell.windowdecor

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.view.View
import android.view.View.SCALE_Y
import android.view.View.TRANSLATION_Y
import android.view.View.TRANSLATION_Z
import androidx.core.animation.addListener
import com.android.wm.shell.shared.animation.Interpolators.EMPHASIZED_DECELERATE
import com.android.wm.shell.shared.animation.Interpolators.FAST_OUT_LINEAR_IN

/** Default animator for caption menus. */
abstract class WindowDecorationMenuAnimator {

    /** The containers that should be animated. */
    abstract val animatingContainers: MutableList<View>
    /** The controls within the given containers that should be animated. */
    abstract val animatingControls: MutableList<View>

    private var menuAnimatorSet: AnimatorSet? = null

    /**
     * Animates the opening of the menu, expanding menu and menu contents down from the top while
     * fading the menu in.
     */
    open fun animateOpenMenu(onEnd: (() -> Unit)? = null) {
        animatingControls.forEach { view ->
            view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
            // Alpha animation is delayed by [CONTROLS_ALPHA_OPEN_MENU_ANIMATION_DELAY_MS]. So
            // we here reset the alpha value to 0, so that the animation can start from 0 and
            // fade in.
            view.alpha = 0.0f
        }
        menuAnimatorSet = AnimatorSet()
        val animators =
            mutableListOf<Animator>(
                ValueAnimator.ofFloat(1 / STARTING_MENU_HEIGHT_SCALE, 1f).apply {
                    duration = OPEN_MENU_HEIGHT_ANIMATION_DURATION_MS
                    interpolator = EMPHASIZED_DECELERATE
                    addUpdateListener {
                        // Scale up the children of the layout menu so that the menu
                        // scale is cancelled out and only the background is scaled.
                        val value = animatedValue as Float
                        animatingControls.forEach { view -> view.scaleY = value }
                    }
                },
                ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = ALPHA_ANIMATION_DURATION_MS
                    startDelay = CONTROLS_ALPHA_OPEN_MENU_ANIMATION_DELAY_MS
                    addUpdateListener {
                        val value = animatedValue as Float
                        animatingControls.forEach { view -> view.alpha = value }
                    }
                },
            )

        animatingContainers.forEach { view ->
            val measuredHeight = view.measureHeight()
            // Save the view top padding value before it is altered by the animator
            val finalTopPadding = view.paddingTop
            animators.add(
                ValueAnimator.ofFloat(STARTING_MENU_HEIGHT_SCALE, 1f).apply {
                    duration = OPEN_MENU_HEIGHT_ANIMATION_DURATION_MS
                    interpolator = EMPHASIZED_DECELERATE
                    addUpdateListener {
                        // Animate padding so that controls stay pinned to the bottom of
                        // the menu.
                        val value = animatedValue as Float
                        val topPadding = finalTopPadding - ((1 - value) * measuredHeight).toInt()
                        view.updateTopPadding(topPadding)
                    }
                }
            )
            animators.add(
                ObjectAnimator.ofFloat(view, SCALE_Y, STARTING_MENU_HEIGHT_SCALE, 1f).apply {
                    duration = OPEN_MENU_HEIGHT_ANIMATION_DURATION_MS
                    interpolator = EMPHASIZED_DECELERATE
                }
            )
            animators.add(
                ObjectAnimator.ofFloat(
                        view,
                        TRANSLATION_Y,
                        (STARTING_MENU_HEIGHT_SCALE - 1) * measuredHeight,
                        0f,
                    )
                    .apply {
                        duration = OPEN_MENU_HEIGHT_ANIMATION_DURATION_MS
                        interpolator = EMPHASIZED_DECELERATE
                    }
            )
            animators.add(
                ObjectAnimator.ofInt(view.background, "alpha", 0, MAX_DRAWABLE_ALPHA_VALUE).apply {
                    duration = ALPHA_ANIMATION_DURATION_MS
                }
            )
            animators.add(
                ObjectAnimator.ofFloat(view, TRANSLATION_Z, 0f, MENU_Z_TRANSLATION).apply {
                    duration = ELEVATION_ANIMATION_DURATION_MS
                    startDelay = CONTROLS_ALPHA_OPEN_MENU_ANIMATION_DELAY_MS
                }
            )
        }

        menuAnimatorSet?.playTogether(animators)
        menuAnimatorSet?.addListener(
            onEnd = {
                animatingControls.forEach { view ->
                    view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                }
                onEnd?.invoke()
            }
        )
        menuAnimatorSet?.start()
    }

    /**
     * Animates the closing of the menu, collapsing the menu and menu contents upwards while fading
     * the menu out.
     */
    open fun animateCloseMenu(onEnd: (() -> Unit)? = null) {
        animatingControls.forEach { view -> view.setLayerType(View.LAYER_TYPE_HARDWARE, null) }
        cancelAnimation()
        menuAnimatorSet = AnimatorSet()
        val animators =
            mutableListOf<Animator>(
                ValueAnimator.ofFloat(1f, 1 / STARTING_MENU_HEIGHT_SCALE).apply {
                    duration = CLOSE_MENU_HEIGHT_ANIMATION_DURATION_MS
                    interpolator = FAST_OUT_LINEAR_IN
                    addUpdateListener {
                        // Scale up the children of the layout menu so that the menu
                        // scale is cancelled out and only the background is scaled.
                        val value = animatedValue as Float
                        animatingControls.forEach { view -> view.scaleY = value }
                    }
                },
                ValueAnimator.ofFloat(1f, 0f).apply {
                    duration = ALPHA_ANIMATION_DURATION_MS
                    addUpdateListener {
                        val value = animatedValue as Float
                        animatingControls.forEach { view -> view.alpha = value }
                    }
                },
            )

        animatingContainers.forEach { view ->
            val measuredHeight = view.measureHeight()
            // Save the view top padding value before it is altered by the animator
            val finalTopPadding = view.paddingTop
            animators.add(
                ValueAnimator.ofFloat(1f, STARTING_MENU_HEIGHT_SCALE).apply {
                    duration = CLOSE_MENU_HEIGHT_ANIMATION_DURATION_MS
                    interpolator = FAST_OUT_LINEAR_IN
                    addUpdateListener {
                        // Animate padding so that controls stay pinned to the bottom of
                        // the menu.
                        val value = animatedValue as Float
                        val topPadding = finalTopPadding - ((1 - value) * measuredHeight).toInt()
                        view.updateTopPadding(topPadding)
                    }
                }
            )
            animators.add(
                ObjectAnimator.ofFloat(view, SCALE_Y, 1f, STARTING_MENU_HEIGHT_SCALE).apply {
                    duration = CLOSE_MENU_HEIGHT_ANIMATION_DURATION_MS
                    interpolator = FAST_OUT_LINEAR_IN
                }
            )
            animators.add(
                ObjectAnimator.ofFloat(
                        view,
                        TRANSLATION_Y,
                        0f,
                        (STARTING_MENU_HEIGHT_SCALE - 1) * measuredHeight,
                    )
                    .apply {
                        duration = CLOSE_MENU_HEIGHT_ANIMATION_DURATION_MS
                        interpolator = FAST_OUT_LINEAR_IN
                    }
            )
            animators.add(
                ObjectAnimator.ofInt(view.background, "alpha", MAX_DRAWABLE_ALPHA_VALUE, 0).apply {
                    startDelay = CONTAINER_ALPHA_CLOSE_MENU_ANIMATION_DELAY_MS
                    duration = ALPHA_ANIMATION_DURATION_MS
                }
            )
            animators.add(
                ObjectAnimator.ofFloat(view, TRANSLATION_Z, MENU_Z_TRANSLATION, 0f).apply {
                    duration = ELEVATION_ANIMATION_DURATION_MS
                }
            )
        }

        menuAnimatorSet?.playTogether(animators)
        menuAnimatorSet?.addListener(
            onEnd = {
                animatingControls.forEach { view ->
                    view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                }
                onEnd?.invoke()
            }
        )
        menuAnimatorSet?.start()
    }

    private fun View.updateTopPadding(topPadding: Int) {
        setPadding(paddingLeft, topPadding, paddingRight, paddingBottom)
    }

    /** Cancel the menu animation. */
    private fun cancelAnimation() {
        menuAnimatorSet?.cancel()
    }

    private fun View.measureHeight(): Int {
        measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        return measuredHeight
    }

    companion object {
        private const val ALPHA_ANIMATION_DURATION_MS = 50L
        private const val MAX_DRAWABLE_ALPHA_VALUE = 255
        private const val STARTING_MENU_HEIGHT_SCALE = 0.8f
        private const val OPEN_MENU_HEIGHT_ANIMATION_DURATION_MS = 300L
        private const val CLOSE_MENU_HEIGHT_ANIMATION_DURATION_MS = 200L
        private const val ELEVATION_ANIMATION_DURATION_MS = 50L
        private const val CONTROLS_ALPHA_OPEN_MENU_ANIMATION_DELAY_MS = 33L
        private const val CONTAINER_ALPHA_CLOSE_MENU_ANIMATION_DELAY_MS = 33L
        private const val MENU_Z_TRANSLATION = 1f
    }
}
