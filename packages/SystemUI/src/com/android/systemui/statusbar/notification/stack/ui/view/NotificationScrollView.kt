/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.stack.ui.view

import android.view.View
import com.android.systemui.notifications.ui.YSpace
import com.android.systemui.notifications.ui.composable.SwipeToExpandCallback
import com.android.systemui.statusbar.notification.stack.shared.model.AccessibilityScrollEvent
import com.android.systemui.statusbar.notification.stack.shared.model.NotificationShadeChildType
import com.android.systemui.statusbar.notification.stack.shared.model.ShadeScrimShape
import com.android.systemui.statusbar.notification.stack.shared.model.ShadeScrollState
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationScrollViewModel.HeightSuppressionState
import com.android.systemui.util.state.ObservableState
import java.util.function.Consumer

/**
 * This view (interface) is the view which scrolls and positions the heads up notification and
 * notification stack, but is otherwise agnostic to the content.
 */
interface NotificationScrollView {

    /**
     * Height in view pixels at which the Notification Stack would like to be laid out, including
     * Notification rows, paddings the Shelf and the Footer.
     */
    val intrinsicStackHeight: Int

    /** Height in pixels required to display the top HeadsUp Notification. */
    val topHeadsUpHeight: Int

    /** Bottom inset of the Notification Stack that us used to display the Shelf. */
    val stackBottomInset: Int

    /**
     * Since this is an interface rather than a literal View, this provides cast-like access to the
     * underlying view.
     */
    fun asView(): View

    /** An Observable State representing [View.getLeft] for this scroll view. */
    val observableLeft: ObservableState<Int>

    /** Max alpha for this view */
    fun setMaxAlpha(alpha: Float)

    /** Sets whether the full-width shade layout is enabled. */
    fun setFullWidthShade(enabled: Boolean)

    /** Sets whether accordion expansion should be used during shade gesture. */
    fun setUseAccordionExpansion(useAccordion: Boolean)

    /** Alpha set on the placeholder composable. */
    fun setPlaceholderAlpha(alpha: Float)

    /** Set whether this view is occluded by something else. */
    fun setOccluded(isOccluded: Boolean)

    /** Sets a clipping shape, which defines the drawable area of this view. */
    fun setClippingShape(shape: ShadeScrimShape?)

    /**
     * Sets a clipping shape, which defines the non-drawable area of this view. The final drawing
     * area is the difference of the clipping shape, and the negative clipping shape.
     */
    fun setNegativeClippingShape(shape: ShadeScrimShape?)

    /**
     * Sets a blur effect on the view. A radius of 0 means no blur.
     *
     * @param radius blur radius in pixels
     */
    fun setBlurRadius(radius: Float)

    /** Set whether this view is active for touch, focus, and accessibility. */
    fun setInteractive(blurredOut: Boolean)

    fun setEnabled(enabled: Boolean)

    /** set the y position in px of the top of the stack in this view's coordinates */
    fun setStackScrollTop(stackTop: Float)

    /** sets the vertical bounds for the user visible area of the notification stack */
    fun updateStackBounds(boundsInWindow: YSpace)

    /** set the y position in px of the top of the HUN in this view's coordinates */
    fun setHeadsUpTop(headsUpTop: Float)

    /** set the bottom-most y position in px, where we can draw HUNs in this view's coordinates */
    fun setHeadsUpBottom(headsUpBottom: Float)

    /** Updates the current scroll state of the notification shade. */
    fun setScrollState(scrollState: ShadeScrollState)

    /** Set a consumer for synthetic scroll events */
    fun setSyntheticScrollEventConsumer(consumer: Consumer<Float>?)

    /** Set a consumer for accessibility actions to be handled by the placeholder. */
    fun setAccessibilityScrollEventConsumer(consumer: Consumer<AccessibilityScrollEvent>?)

    /** Set a consumer for current gesture expanding notification events */
    fun setCurrentGestureExpandingNotificationConsumer(consumer: Consumer<Boolean>?)

    /** Set a consumer for current gesture in guts events */
    fun setCurrentGestureInGutsConsumer(consumer: Consumer<Boolean>?)

    /** Set a consumer for current remote input notification row bottom bound events */
    fun setRemoteInputRowBottomBoundConsumer(consumer: Consumer<Float?>?)

    /** sets that scrolling is allowed */
    fun setScrollingEnabled(enabled: Boolean)

    /** sets the current expand fraction */
    fun setExpandFraction(expandFraction: Float)

    /** sets the current QS expand fraction */
    fun setQsExpandFraction(expandFraction: Float)

    /**
     * Returns the number of max Notifications that can be fitted in the given space without
     * clipping their height.
     */
    fun calculateMaxNotifications(space: Int, useExtraShelfSpace: Boolean): Int

    /** Set the max number of notifications that can be displayed. */
    fun setMaxDisplayedNotifications(maxDisplayedNotifications: Int)

    /** TBD what is the diff here exactly? */
    fun setOnLockscreen(onLockScreen: Boolean)

    /** set whether we are idle on the lockscreen scene */
    fun setShowingStackOnLockscreen(showingStackOnLockscreen: Boolean)

    /** set the alpha from 0-1f of stack fade-in on lockscreen */
    fun setAlphaForLockscreenFadeIn(alphaForLockscreenFadeIn: Float)

    /** Sets whether the current scene is lockscreen */
    fun setCurrentSceneLockscreen(isCurrentLockscreen: Boolean)

    /**
     * Sets which child view types should temporarily bypass normal view clipping to prevent
     * cropping during transitions.
     */
    fun setUnclippedChildTypes(types: Set<@JvmSuppressWildcards NotificationShadeChildType>)

    /** Sets whether the view is displayed in doze mode. */
    fun setDozing(dozing: Boolean)

    /** Sets whether the view is displayed in pulsing mode. */
    fun setPulsing(pulsing: Boolean, animated: Boolean)

    /**
     * @param shelfWidthFraction The width fraction to apply to the shelf, in the range [0..1]. 0
     *   indicates the shelf width should be minimal (fitting up to 4 icons), 1 indicates the shelf
     *   should be as wide as the notification rows.
     */
    fun setShelfWidthFraction(shelfWidthFraction: Float)

    /**
     * Signals that any open Notification guts should be closed, as scene container is handling
     * touch events.
     */
    fun closeGutsOnSceneTouch()

    /** Adds a listener to be notified, when the stack height might have changed. */
    fun addStackHeightChangedListener(runnable: Runnable)

    /** @see addStackHeightChangedListener */
    fun removeStackHeightChangedListener(runnable: Runnable)

    /**
     * Adds a listener to be notified, when the height of the top heads up notification might have
     * changed.
     */
    fun addHeadsUpHeightChangedListener(runnable: Runnable)

    /** @see addHeadsUpHeightChangedListener */
    fun removeHeadsUpHeightChangedListener(runnable: Runnable)

    /** Sets whether height updates to the stack are suppressed. */
    fun suppressHeightUpdates(suppress: HeightSuppressionState)

    /** Sets whether touch and animations on the stack are enabled. */
    fun setAnimationsEnabled(enabled: Boolean)

    /**
     * Requests an animation for the next stack height update, to animate from the constrained stack
     * displayed on the lock screen, to the scrollable stack displayed in the expanded shade.
     */
    fun animateGoToFullShade()

    /** @return a callback to access the ExpandableNotificationRows to be manipulated. */
    fun getExpandHelperCallback(): SwipeToExpandCallback

    /**
     * Sets the side padding configuration, including the base padding and whether to align to the
     * QQS tiles.
     */
    fun setSidePaddingConfig(basePadding: Int, alignToInnerQqsTiles: Boolean)
}
