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

import android.content.Context
import android.util.SizeF
import com.android.app.animation.Interpolators

/**
 * Fake [AnimatedNotificationBackground] that can both verify methods can be called with a mock
 * while removing any need to stub view methods.
 */
open class FakeAnimatedNotificationBackground
@JvmOverloads
constructor(context: Context, public val wrappedMock: AnimatedNotificationBackground? = null) :
    AnimatedNotificationBackground(context) {

    open override val appearAnimationParams: AppearAnimationParams =
        AppearAnimationParams(
            totalDurationMs = 100L,
            widthInterpolator = Interpolators.LINEAR,
            heightInterpolator = Interpolators.LINEAR,
            contentAlphaInterpolator = Interpolators.LINEAR,
            minSize = SizeF(0f, 0f),
        )

    open override fun onAppearAnimationStarted(
        targetWidth: Int,
        targetHeight: Int,
        clipSide: ExpandableView.ClipSide,
    ) {
        wrappedMock?.onAppearAnimationStarted(targetWidth, targetHeight, clipSide)
    }

    open override fun onAppearAnimationUpdated(
        fraction: Float,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ) {
        wrappedMock?.onAppearAnimationUpdated(fraction, left, top, right, bottom)
    }

    open override fun onAppearAnimationSkipped() {
        wrappedMock?.onAppearAnimationSkipped()
    }

    open override fun onAppearAnimationFinished(
        wasAppearing: Boolean,
        isCycling: Boolean,
        cancelled: Boolean,
    ) {
        wrappedMock?.onAppearAnimationFinished(wasAppearing, isCycling, cancelled)
    }

    open override fun onDisappearAnimationStarted(clipSide: ExpandableView.ClipSide) {
        wrappedMock?.onDisappearAnimationStarted(clipSide)
    }

    open override fun onDisappearAnimationFinished(cancelled: Boolean) {
        wrappedMock?.onDisappearAnimationFinished(cancelled)
    }

    open override fun resetColors() {
        wrappedMock?.resetColors()
    }

    open override fun reset() {
        wrappedMock?.reset()
    }

    open override fun setActualHeight(height: Int) {
        wrappedMock?.setActualHeight(height)
    }

    open override fun setRadii(top: Float, bottom: Float) {
        wrappedMock?.setRadii(top, bottom)
    }

    open override fun getBackgroundHeight(): Int {
        return wrappedMock?.getBackgroundHeight() ?: 0
    }
}
