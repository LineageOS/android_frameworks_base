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

package com.android.systemui.animation

import android.view.ViewGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/** Fake controller for shared container animations that simply invokes various callbacks. */
class FakeSharedContainerTransitionController(
    override val transitionContainer: ViewGroup,
    override val backgroundColor: Int = Color.Black.toArgb(),
    private val onStartDrawingInOverlayOf: () -> Unit = {},
    private val onStopDrawingInOverlay: () -> Unit = {},
    onStart: () -> Unit = {},
    onEnd: () -> Unit = {},
) : SharedContainerTransitionAnimator.Controller {
    val controller: TransitionAnimator.Controller =
        FakeTransitionController(transitionContainer, onStart, onEnd)

    override fun createTransitionController(): TransitionAnimator.Controller {
        return controller
    }

    override fun startDrawingInOverlayOf(viewGroup: ViewGroup) {
        onStartDrawingInOverlayOf()
    }

    override fun stopDrawingInOverlay() {
        onStopDrawingInOverlay()
    }
}

private class FakeTransitionController(
    override var transitionContainer: ViewGroup,
    private val onStart: () -> Unit = {},
    private val onEnd: () -> Unit = {},
) : TransitionAnimator.Controller {
    override val isLaunching = true

    override fun createAnimatorState(): TransitionAnimator.State {
        val location = IntArray(2)
        transitionContainer.getLocationOnScreen(location)
        return TransitionAnimator.State(
            left = location[0],
            top = location[1],
            right = location[0] + transitionContainer.width,
            bottom = location[1] + transitionContainer.height,
        )
    }

    override fun onTransitionAnimationStart(isExpandingFullyAbove: Boolean) {
        onStart()
    }

    override fun onTransitionAnimationEnd(isExpandingFullyAbove: Boolean) {
        onEnd()
    }
}
