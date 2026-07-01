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

package com.android.systemui.statusbar.notification.row

import android.annotation.AttrRes
import android.annotation.StyleRes
import android.content.Context
import android.util.AttributeSet
import android.util.SizeF
import android.view.View
import android.view.animation.Interpolator

/** Provider for [AnimatedNotificationBackground] */
interface AnimatedNotificationBackgroundProvider {
    fun get(sysUiContext: Context): AnimatedNotificationBackground?
}

/** Abstract parent class for the animated notification background view. */
abstract class AnimatedNotificationBackground
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    @AttrRes defStyleAttr: Int = 0,
    @StyleRes defStyleRes: Int = 0,
) : View(context, attrs, defStyleAttr, defStyleRes) {

    /* The animation parameters that should define the appear animation */
    abstract val appearAnimationParams: AppearAnimationParams

    /**
     * Signal that the notification appear animation has started and this background's entry
     * animations should begin.
     *
     * @param[targetWidth] The final width the background should fill
     * @param[targetHeight] The final height that the background should fill
     * @param[clipSide] The [ExpandableView.ClipSide] that clips the notification as it translates
     *   into place.
     */
    abstract fun onAppearAnimationStarted(
        targetWidth: Int,
        targetHeight: Int,
        clipSide: ExpandableView.ClipSide,
    )

    /**
     * Update the current state of the background with information from the appear animation state.
     *
     * @param[fraction] The current appear animation fraction (linear from 0 to 1) at the current
     *   state.
     * @param[alpha] The alpha value that this background should use (from 0 to 1) at the current
     *   state.
     * @param[left] The left bound of the notification outline rectangle
     * @param[top] The top bound of the notification outline rectangle
     * @param[right] The right bound of the notification outline rectangle
     * @param[bottom] The bottom bound of the notification outline rectangle
     */
    abstract fun onAppearAnimationUpdated(
        fraction: Float,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    )

    /** Signal that the notification appear animation was skipped. */
    open fun onAppearAnimationSkipped() {}

    /**
     * Signal that the appear animation has finished.
     *
     * @param[wasAppearing] Whether the normal, full appear animation was running.
     * @param[isCycling] True if the animated notification is being replaced by another animated
     *   background (is 'cycling' to a background of the same type). This parameter can help with
     *   updating animation states/progress correctly.
     * @param[cancelled]. Whether the appear animation was cancelled.
     */
    open fun onAppearAnimationFinished(
        wasAppearing: Boolean,
        isCycling: Boolean,
        cancelled: Boolean,
    ) {}

    /** Signal that the disappear animation has started. */
    open fun onDisappearAnimationStarted(clipSide: ExpandableView.ClipSide) {}

    /** Signal that the disappear animation has finisheded. */
    open fun onDisappearAnimationFinished(cancelled: Boolean) {}

    /** Set the actual height of the notification on the background. */
    open fun setActualHeight(height: Int) {}

    /** Get the current height of the background drawable/bounds. */
    abstract fun getBackgroundHeight(): Int

    /** Sets radii for the background panel's corners. */
    open fun setRadii(top: Float, bottom: Float) {}

    /** Reset the background's colors based on the current color state/theme. */
    open fun resetColors() {}

    /** Reset the background to its initial state. */
    open fun reset() {}

    data class AppearAnimationParams(
        /* total animation duration in milliseconds */
        val totalDurationMs: Long,
        /* gets the width fraction from an animation fraction */
        val widthInterpolator: Interpolator,
        /* gets the height fraction from an animation fraction */
        val heightInterpolator: Interpolator,
        /* gets the content alpha from an animation fraction */
        val contentAlphaInterpolator: Interpolator,
        /* minimum size that the animated background could have  */
        val minSize: SizeF,
    )
}
