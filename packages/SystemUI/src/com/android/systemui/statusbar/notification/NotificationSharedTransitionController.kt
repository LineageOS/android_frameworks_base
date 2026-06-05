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

package com.android.systemui.statusbar.notification

import android.view.ViewGroup
import com.android.systemui.animation.TransitionAnimator
import com.android.systemui.animation.TransitionSource
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.notification.stack.NotificationListContainer
import kotlin.math.max

private const val TAG = "NotificationSharedAnimatorController"

/**
 * A [TransitionAnimator.Controller] that animates an [ExpandableNotificationRow] as part of a
 * shared container transition. Views used as sources of a shared container transition should use an
 * instance of this class when creating a [TransitionSource] instance.
 */
class NotificationSharedTransitionController(
    private val notificationListContainer: NotificationListContainer,
    private val notification: ExpandableNotificationRow,
    override val isLaunching: Boolean,
) : TransitionAnimator.Controller {
    override var transitionContainer: ViewGroup
        get() = notification.rootView as ViewGroup
        set(_) {
            // Do nothing. Notifications are always animated inside their rootView.
        }

    private var targetRadii: Pair<Float, Float>? = null

    override fun createAnimatorState(): TransitionAnimator.State {
        // If the notification panel is collapsed, the clip may be larger than the height.
        val clipBottomAmount =
            notification.clipBottomAmount.coerceAtLeast(notification.bottomOverlap)
        val height = max(0, notification.actualHeight - clipBottomAmount)
        val location = notification.locationOnScreen

        val clipStartLocation = notificationListContainer.topClippingStartLocation
        val roundedTopClipping = (clipStartLocation - location[1]).coerceAtLeast(0)
        val windowTop = location[1] + roundedTopClipping
        val (topCornerRadius, bottomCornerRadius) = calculateTargetRadii()

        val state =
            TransitionAnimator.State(
                top = windowTop,
                bottom = location[1] + height,
                left = location[0],
                right = location[0] + notification.width,
                topCornerRadius = topCornerRadius,
                bottomCornerRadius = bottomCornerRadius,
            )
        return state
    }

    override fun onTransitionAnimationStart(isExpandingFullyAbove: Boolean) {
        notification.isSharedContainerAnimationRunning = true
    }

    override fun onTransitionAnimationProgress(
        state: TransitionAnimator.State,
        progress: Float,
        linearProgress: Float,
    ) {
        notification.applySharedAnimationState(state)
    }

    override fun onTransitionAnimationEnd(isExpandingFullyAbove: Boolean) {
        notification.isSharedContainerAnimationRunning = false
    }

    private fun calculateTargetRadii(): Pair<Float, Float> {
        targetRadii?.let {
            return it
        }

        val radii = Pair(notification.topCornerRadius, notification.bottomCornerRadius)
        targetRadii = radii
        return radii
    }
}
