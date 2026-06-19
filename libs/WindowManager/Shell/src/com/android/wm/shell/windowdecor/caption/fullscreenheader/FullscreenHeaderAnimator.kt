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

package com.android.wm.shell.windowdecor.caption.fullscreenheader

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.os.SystemProperties
import android.view.View
import android.view.View.Visibility
import androidx.core.animation.doOnEnd
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION
import com.android.wm.shell.shared.animation.Interpolators

/** Animates the Desktop View's fullscreen header. */
class FullscreenHeaderAnimator(private val targetView: View) {

    private enum class Target(@Visibility val viewVisibility: Int, val duration: Long) {
        VISIBLE(View.VISIBLE, FULLSCREEN_HEADER_IN_DURATION_MS),
        INVISIBLE(View.GONE, FULLSCREEN_HEADER_OUT_DURATION_MS),
    }

    private var currentAnimator: ObjectAnimator? = null
    private var currentTarget: Target? = null
    private var pendingLayoutListener: View.OnLayoutChangeListener? = null
    private val doOnEnd = DoOnEnd(targetView)

    /** Returns the current visibility animator. */
    @VisibleForTesting fun getAnimator(): ValueAnimator? = currentAnimator

    /** Animates the fullscreen header to the given visibility after a visibility change. */
    fun animateVisibilityChange(visible: Boolean) {
        animate(if (visible) Target.VISIBLE else Target.INVISIBLE)
    }

    /** Cancels any active animations and pending layout listeners. */
    fun cancel() {
        pendingLayoutListener?.let {
            targetView.removeOnLayoutChangeListener(it)
            pendingLayoutListener = null
        }
        currentAnimator?.removeAllListeners()
        currentAnimator?.cancel()
        reset()
    }

    private fun animate(target: Target) {
        val inProgress = currentTarget
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "%s: animate from=%s to=%s",
            TAG,
            inProgress?.name,
            target.name,
        )
        if (target == inProgress) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "%s: skipping animation, already animating to target",
                TAG,
            )
            return
        }

        // If we are already in the target visibility and not animating, skip.
        if (inProgress == null && targetView.visibility == target.viewVisibility) {
            ProtoLog.d(WM_SHELL_WINDOW_DECORATION, "%s: skipping animation, already at target", TAG)
            return
        }

        // If we are already visually hidden and not animating, skip and set to GONE.
        if (
            inProgress == null &&
                target == Target.INVISIBLE &&
                targetView.visibility == View.INVISIBLE
        ) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "%s: already visually hidden, skipping animation and setting to GONE",
                TAG,
            )
            cancel()
            targetView.visibility = View.GONE
            targetView.translationY = -targetView.height.toFloat()
            return
        }

        if (!ValueAnimator.areAnimatorsEnabled()) {
            ProtoLog.d(WM_SHELL_WINDOW_DECORATION, "%s: animations disabled, skip animation", TAG)
            cancel()
            targetView.visibility = target.viewVisibility
            if (target == Target.INVISIBLE) {
                targetView.translationY = -targetView.height.toFloat()
            } else {
                targetView.translationY = 0f
            }
            return
        }

        if (targetView.height == 0) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "%s: height not yet known, waiting for layout",
                TAG,
            )

            // Cancel any previous pending layout listener since we are queuing a new one
            pendingLayoutListener?.let { targetView.removeOnLayoutChangeListener(it) }

            targetView.visibility = View.INVISIBLE
            val listener =
                object : View.OnLayoutChangeListener {
                    override fun onLayoutChange(
                        view: View,
                        left: Int,
                        top: Int,
                        right: Int,
                        bottom: Int,
                        oldLeft: Int,
                        oldTop: Int,
                        oldRight: Int,
                        oldBottom: Int,
                    ) {
                        if (view.height <= 0) {
                            // View has not been laid out. Continue listening to layout changes.
                            return
                        }
                        view.removeOnLayoutChangeListener(this)
                        if (pendingLayoutListener == this) {
                            pendingLayoutListener = null
                        }
                        animate(target)
                    }
                }
            pendingLayoutListener = listener
            targetView.addOnLayoutChangeListener(listener)
            return
        }

        val height = targetView.height.toFloat()

        if (inProgress != null) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "%s: was animating to opposite target, reversing",
                TAG,
            )
            // Reverse the current animation if it's going to the opposite target.
            doOnEnd.target = target
            currentTarget = target

            val animator = currentAnimator
            if (animator == null) {
                // protolog:skip-transform
                ProtoLog.w(
                    WM_SHELL_WINDOW_DECORATION,
                    "%s: WARNING: currentAnimator is null after setting target!",
                    TAG,
                )
                return
            }

            animator.reverse()
        } else {
            ProtoLog.d(WM_SHELL_WINDOW_DECORATION, "%s: animating from start", TAG)
            targetView.visibility = View.VISIBLE
            val startTranslationY = if (target == Target.VISIBLE) -height else 0f
            val endTranslationY = if (target == Target.VISIBLE) 0f else -height
            targetView.translationY = startTranslationY
            doOnEnd.target = target
            currentTarget = target
            currentAnimator = newAnimator(endTranslationY, target.duration).apply { start() }
        }
    }

    @OptIn(ExperimentalStdlibApi::class)
    private fun newAnimator(endTranslationY: Float, durationMs: Long): ObjectAnimator =
        ObjectAnimator.ofFloat(targetView, View.TRANSLATION_Y, endTranslationY).apply {
            duration = durationMs
            interpolator = FULLSCREEN_HEADER_INTERPOLATOR
            if (DEBUG_ANIMATOR_STEPS) {
                addUpdateListener { animator ->
                    ProtoLog.d(
                        WM_SHELL_WINDOW_DECORATION,
                        "%s: update: animator=ObjectAnimator@%s f=%f translationY=%s",
                        TAG,
                        animator.hashCode().toHexString(),
                        animator.animatedFraction,
                        animator.animatedValue,
                    )
                }
            }
            doOnEnd(doOnEnd)
        }

    private fun reset() {
        currentAnimator = null
        currentTarget = null
    }

    private inner class DoOnEnd(private val targetView: View) : (Animator) -> Unit {
        var target: Target? = null

        override fun invoke(animator: Animator) {
            if (DEBUG_ANIMATOR_STEPS) {
                ProtoLog.d(WM_SHELL_WINDOW_DECORATION, "%s: end: target=%s", TAG, target)
            }
            target?.let {
                targetView.visibility = it.viewVisibility
                // Reset translationY when hidden so it doesn't affect layout if shown again
                // without animation.
                if (it == Target.INVISIBLE) {
                    targetView.translationY = -targetView.height.toFloat()
                }
            }
            target = null
            reset()
        }
    }

    companion object {
        private const val TAG = "FullscreenHeaderVisibilityAnimator"
        private val DEBUG_ANIMATOR_STEPS =
            SystemProperties.getBoolean(
                "persist.wm.debug.window_decoration_fullscreen_header_visibility_anim_debug_steps",
                false,
            )
        private const val FULLSCREEN_HEADER_IN_DURATION_MS = 250L
        private const val FULLSCREEN_HEADER_OUT_DURATION_MS = 250L
        private val FULLSCREEN_HEADER_INTERPOLATOR = Interpolators.FAST_OUT_SLOW_IN
    }
}
