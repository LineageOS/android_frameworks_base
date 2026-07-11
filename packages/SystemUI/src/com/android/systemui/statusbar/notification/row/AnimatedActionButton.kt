/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.row

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.view.ViewTreeObserver
import android.widget.Button
import com.android.internal.jank.Cuj
import com.android.internal.jank.InteractionJankMonitor
import com.android.systemui.button.AnimatableActionBackground

/**
 * Custom Button for Animated Action Button, which includes the custom background and foreground.
 */
@SuppressLint("AppCompatCustomView")
class AnimatedActionButton
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0) :
    Button(context, attrs, defStyleAttr) {
    private val traceCookie = System.identityHashCode(this)
    private var animationStarted = false
    private val globalVisibleRect = Rect()
    private val layoutListener =
        ViewTreeObserver.OnGlobalLayoutListener {
            // Layout changes might affect actual visibility
            checkVisibilityAndAnimate()
        }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
        checkVisibilityAndAnimate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
        stopAnimation()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (changedView == this) {
            checkVisibilityAndAnimate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Size changes definitely affect layout and actual visibility
        checkVisibilityAndAnimate()
    }

    private fun isActuallyVisibleOnScreen(): Boolean {
        if (!isAttachedToWindow) return false
        if (!isShown()) return false
        if (width <= 0 || height <= 0) return false
        if (alpha <= 0.01f) return false
        return getGlobalVisibleRect(globalVisibleRect) && !globalVisibleRect.isEmpty
    }

    private fun checkVisibilityAndAnimate() {
        val isVisibleNow = isActuallyVisibleOnScreen()
        if (isVisibleNow && !animationStarted) {
            attemptStartAnimation()
        } else if (!isVisibleNow && animationStarted) {
            stopAnimation()
        }
    }

    private fun attemptStartAnimation() {
        if (animationStarted) return
        animationStarted = true
        (background as? AnimatableActionBackground)?.let { animatable ->
            val interactionJankMonitor = InteractionJankMonitor.getInstance()
            animatable.animate(
                onAnimationStarted = {
                    interactionJankMonitor.begin(this, Cuj.CUJ_NOTIFICATIONS_ANIMATED_ACTION)
                },
                onAnimationEnded = {
                    interactionJankMonitor.end(Cuj.CUJ_NOTIFICATIONS_ANIMATED_ACTION)
                    animationStarted = false
                },
                onAnimationCancelled = {
                    interactionJankMonitor.cancel(Cuj.CUJ_NOTIFICATIONS_ANIMATED_ACTION)
                    animationStarted = false
                },
            )
        }
            ?: run {
                animationStarted = false // No animatable background
            }
    }

    private fun stopAnimation() {
        if (animationStarted) {
            (background as? AnimatableActionBackground)?.stop()
            val interactionJankMonitor = InteractionJankMonitor.getInstance()
            interactionJankMonitor.cancel(Cuj.CUJ_NOTIFICATIONS_ANIMATED_ACTION)
            animationStarted = false
        }
    }
}
