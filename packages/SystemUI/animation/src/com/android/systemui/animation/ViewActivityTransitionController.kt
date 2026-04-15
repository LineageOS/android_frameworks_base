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

import android.content.ComponentName
import android.view.View
import com.android.internal.jank.Cuj.CujType
import com.android.internal.jank.InteractionJankMonitor

/**
 * Activity-specific extension of [GhostedViewTransitionAnimatorController].
 *
 * Note: Avoid instantiating this directly and use the provided utilities whenever possible instead,
 * e.g. [ActivityTransitionAnimator.Controller.fromView].
 */
open class ViewActivityTransitionController
@JvmOverloads
constructor(
    /** The view that will be ghosted and from which the background will be extracted. */
    transitioningView: View,

    /** The [CujType] associated to this launch animation. */
    launchCujType: Int? = null,

    /** The [CujType] associated to this return animation. */
    returnCujType: Int? = null,
    interactionJankMonitor: InteractionJankMonitor = InteractionJankMonitor.getInstance(),
    override val transitionCookie: ActivityTransitionAnimator.TransitionCookie? = null,
    override val component: ComponentName? = null,

    /**
     * Whether this controller should be invalidated after its first use, and whenever [ghostedView]
     * is detached.
     */
    private val isEphemeral: Boolean = false,
) :
    GhostedViewTransitionAnimatorController(
        transitioningView,
        launchCujType,
        returnCujType,
        interactionJankMonitor,
    ),
    ActivityTransitionAnimator.Controller {
    /**
     * Used to automatically clean up the internal state once [ghostedView] is detached from the
     * hierarchy.
     */
    private val detachListener =
        object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}

            override fun onViewDetachedFromWindow(v: View) {
                onDispose()
            }
        }

    init {
        if (isEphemeral) ghostedView.addOnAttachStateChangeListener(detachListener)
    }

    override fun onDispose() {
        ghostedView.removeOnAttachStateChangeListener(detachListener)
    }

    override fun onTransitionAnimationEnd(isExpandingFullyAbove: Boolean) {
        super<GhostedViewTransitionAnimatorController>.onTransitionAnimationEnd(
            isExpandingFullyAbove
        )

        if (isEphemeral) onDispose()
    }
}
