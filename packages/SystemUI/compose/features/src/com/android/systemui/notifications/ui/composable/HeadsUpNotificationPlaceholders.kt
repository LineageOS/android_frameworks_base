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

package com.android.systemui.notifications.ui.composable

import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.ContentScope
import com.android.compose.modifiers.onUnplaced
import com.android.compose.modifiers.thenIf
import com.android.compose.modifiers.width
import com.android.systemui.Flags
import com.android.systemui.media.remedia.ui.compose.Media
import com.android.systemui.media.remedia.ui.compose.MediaCard
import com.android.systemui.res.R
import com.android.systemui.statusbar.notification.stack.ui.view.NotificationScrollView
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.HeadsUpMediaAlertViewModel
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationsPlaceholderViewModel
import kotlin.math.roundToInt

/**
 * Defines the area where heads up notifications (HUNs) can appear.
 *
 * This is a simple placeholder that reports its bounds and does not handle any user input. For an
 * interactive version that supports snoozing, see [SnoozableHeadsUpPlaceholder].
 *
 * @param tag A debugging and logging tag prefix identifying the specific placeholder instance.
 * @param stackScrollView The legacy view that hosts the notification stack.
 * @param viewModel The view model for placeholder state.
 * @param modifier The [Modifier] to be applied to this placeholder.
 * @param onMediaHunPlaced A callback invoked when the Media HUN (`Media` composable) is placed on
 *   the screen, providing its exact measured height (in pixels) to dynamically calculate off-screen
 *   gesture boundaries.
 * @param extraContent Optional extra content (like [MediaCard]) to be composed only when necessary.
 */
@Composable
fun ContentScope.HeadsUpPlaceholder(
    tag: String,
    stackScrollView: NotificationScrollView,
    viewModel: NotificationsPlaceholderViewModel,
    modifier: Modifier = Modifier,
    onMediaHunPlaced: ((Float) -> Unit)? = null,
    extraContent: @Composable () -> Unit = {},
) {
    val mediaAlertVm = viewModel.headsUpMediaAlertViewModel
    if (Flags.umoHeadsUp()) {
        // TODO(b/516870353) Rename elementKey and composable to HeadsUpContent
        Box(
            modifier =
                modifier
                    .element(Notifications.Elements.HeadsUpPlaceholder)
                    .onPlaced { coordinates ->
                        // Note: [boundsInWindow] doesn't scroll off the screen, so use
                        // [rawYSpaceInWindow], which can scroll off-screen while snoozing.
                        val rawBounds = coordinates.rawYSpaceInWindow()
                        viewModel.setHeadsUpBounds(rawBounds)
                        debugLog(viewModel) {
                            "$tag.HUNS onPlaced: size=${coordinates.size} bounds=$rawBounds"
                        }
                    }
                    .onUnplaced {
                        debugLog(viewModel) { "$tag.HUNS onUnplaced" }
                        viewModel.resetHeadsUpBounds()
                    }
        ) {
            extraContent()
            // TODO(b/526678846) Remove Box if unneeded for Media transitions.
            Box(
                modifier =
                    Modifier.fillMaxWidth()
                        .notificationHeadsUpHeight(stackScrollView)
                        .debugBackground(viewModel, DEBUG_HUN_COLOR)
            ) {
                if (viewModel.isVisualDebuggingEnabled) {
                    Text(
                        text = "$tag.HUNPlaceholder",
                        color = DEBUG_HUN_COLOR.copy(alpha = 0.7f),
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
        }
    } else { // Flags.umoHeadsUp() is false so we do not need Media here
        Box(
            modifier =
                modifier
                    .element(Notifications.Elements.HeadsUpPlaceholder)
                    .fillMaxWidth()
                    .notificationHeadsUpHeight(stackScrollView)
                    .debugBackground(viewModel, DEBUG_HUN_COLOR)
                    .onPlaced { coordinates: LayoutCoordinates ->
                        // Note: [boundsInWindow] doesn't scroll off the screen, so use
                        // [rawYSpaceInWindow], which can scroll off-screen while snoozing.
                        val rawBounds = coordinates.rawYSpaceInWindow()
                        viewModel.setHeadsUpBounds(rawBounds)
                        debugLog(viewModel) {
                            "$tag.HUNS onPlaced: size=${coordinates.size} bounds=$rawBounds"
                        }
                    }
                    .onUnplaced {
                        debugLog(viewModel) { "$tag.HUNS onUnplaced" }
                        viewModel.resetHeadsUpBounds()
                    }
        ) {
            if (viewModel.isVisualDebuggingEnabled) {
                Text(
                    text = "$tag.HUNPlaceholder",
                    color = DEBUG_HUN_COLOR.copy(alpha = 0.7f),
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }
}

/**
 * A version of [HeadsUpPlaceholder] that can be swiped up off the top edge of the screen by the
 * user. When swiped up, the heads up notification is snoozed.
 *
 * @param stackScrollView The legacy view that hosts the notification stack.
 * @param viewModel The view model for placeholder state.
 * @param modifier The [Modifier] to be applied to this placeholder.
 */
@Composable
fun ContentScope.SnoozableHeadsUpPlaceholder(
    tag: String,
    stackScrollView: NotificationScrollView,
    viewModel: NotificationsPlaceholderViewModel,
    modifier: Modifier = Modifier,
) {
    val mediaAlertVm = viewModel.headsUpMediaAlertViewModel
    val isSnoozable by viewModel.isHeadsUpOrAnimatingAway.collectAsStateWithLifecycle(false)

    var scrollOffset by remember { mutableFloatStateOf(0f) }
    val isTracking by viewModel.isTrackingHeadsUp.collectAsStateWithLifecycle(false)
    var mediaHunPlacedHeight by remember { mutableFloatStateOf(0f) }

    val headsUpInset = with(LocalDensity.current) { headsUpTopInset().toPx() }
    // Full physical layout height of the HUN currently top of screen.
    val topHeadsUpHeight: Float =
        if (mediaAlertVm != null) {
            mediaHunPlacedHeight
        } else {
            stackScrollView.topHeadsUpHeight.toFloat()
        }

    // Maximum negative scroll distance required to push the HUN completely off the top of screen.
    val minScrollOffset: Float =
        if (mediaAlertVm != null) {
            -(headsUpInset + topHeadsUpHeight)
        } else {
            -headsUpInset
        }
    val maxScrollOffset = 0f

    val scrollableState = rememberScrollableState { delta ->
        consumeDeltaWithinRange(
            current = scrollOffset,
            setCurrent = { scrollOffset = it },
            min = minScrollOffset,
            max = maxScrollOffset,
            delta,
        )
    }

    val snoozeScrollConnection =
        remember(minScrollOffset) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y != 0f && scrollOffset >= minScrollOffset) {
                        if (!isTracking) {
                            viewModel.setTrackingHeadsUp(true)
                        }
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (
                        velocityOrPositionalThresholdReached(
                            scrollOffset,
                            minScrollOffset,
                            available.y,
                        )
                    ) {
                        scrollableState.animateScrollBy(minScrollOffset, tween())
                    } else {
                        scrollableState.animateScrollBy(-minScrollOffset, tween())
                    }
                    return available
                }
            }
        }

    val horizontalAlignment = viewModel.horizontalAlignment
    val halfScreenWidth = LocalWindowInfo.current.containerSize.width / 2

    // Reset when the HUN state changes
    LaunchedEffect(isSnoozable) {
        if (!isSnoozable) {
            scrollOffset = 0f
            viewModel.setTrackingHeadsUp(false)
        }
    }

    LaunchedEffect(scrollableState.isScrollInProgress) {
        if (!scrollableState.isScrollInProgress) {
            // Only trigger snooze if we actually reached the hidden state
            if (scrollOffset <= minScrollOffset) {
                viewModel.onSwipedUp()
            } else if (isTracking) {
                // snap back to original position.
                viewModel.setTrackingHeadsUp(false)
            }
        }
    }

    HeadsUpPlaceholder(
        tag = "$tag.Snoozable",
        stackScrollView = stackScrollView,
        viewModel = viewModel,
        modifier =
            modifier
                // In side-aligned layouts, HUNs are limited to half the screen width.
                .thenIf(horizontalAlignment != Alignment.CenterHorizontally) {
                    Modifier.width { halfScreenWidth }
                }
                .offset {
                    IntOffset(
                        x = if (horizontalAlignment == Alignment.End) halfScreenWidth else 0,
                        y =
                            if (mediaAlertVm != null) {
                                // 1:1 linear mapping: card moves upward exactly 1px per 1px swipe
                                (headsUpInset + scrollOffset).roundToInt()
                            } else {
                                calculateHeadsUpPlaceholderYOffset(
                                    scrollOffset.roundToInt(),
                                    minScrollOffset.roundToInt(),
                                    stackScrollView.topHeadsUpHeight,
                                )
                            },
                    )
                }
                .let { modifier ->
                    if (Flags.notifFocusableWithQsOpen()) {
                        modifier.thenIf(isSnoozable) {
                            Modifier.nestedScroll(snoozeScrollConnection)
                                .scrollable(
                                    orientation = Orientation.Vertical,
                                    state = scrollableState,
                                )
                        }
                    } else {
                        modifier
                            .thenIf(isSnoozable) { Modifier.nestedScroll(snoozeScrollConnection) }
                            .scrollable(orientation = Orientation.Vertical, state = scrollableState)
                    }
                },
        onMediaHunPlaced = { height -> mediaHunPlacedHeight = height },
    ) {
        val currentMediaAlertVm by rememberUpdatedState(mediaAlertVm)
        if (mediaAlertVm != null) {
            MediaCard(
                viewModelFactory = mediaAlertVm.mediaViewModelFactory,
                location = Media.Location.STATUS_BAR_POPUP,
                modifier =
                    Modifier.padding(
                            horizontal =
                                dimensionResource(id = R.dimen.notification_side_paddings_single)
                        )
                        .pointerInput(Unit) {
                            // Save media session in case it changes or is canceled during gesture
                            var vmOnTouch: HeadsUpMediaAlertViewModel? = null
                            try {
                                awaitEachGesture {
                                    awaitFirstDown(
                                        // Process touches that parents have processed (swipes)
                                        requireUnconsumed = false,
                                        // Process touches before children do (media card internals)
                                        pass = PointerEventPass.Initial,
                                    )
                                    val vm = currentMediaAlertVm
                                    vm?.onTouchDown()
                                    vmOnTouch = vm

                                    // Pause dismiss timer for duration of touch inside card bounds
                                    do {
                                        val event =
                                            awaitPointerEvent(pass = PointerEventPass.Initial)
                                    } while (event.changes.any { it.pressed })

                                    vmOnTouch?.onTouchUp()
                                    vmOnTouch = null
                                }
                            } finally {
                                // Ensure onTouchUp is called if the gesture is canceled
                                // so timer resets and HUN does not get stuck on screen
                                vmOnTouch?.onTouchUp()
                            }
                        }
                        .onPlaced { coords: LayoutCoordinates ->
                            val rawBounds = coords.rawBoundsInWindow()
                            mediaAlertVm.setBounds(rawBounds)
                            mediaHunPlacedHeight = coords.size.height.toFloat()
                        }
                        .onUnplaced { mediaAlertVm.setBounds(null) }
                        .mediaHunSwipeToDismiss(onDismissed = { mediaAlertVm.onSwipeDismissed() }),
            )
        }
    }
}

/** Y position of the HUNs at rest, when the shade is closed. */
@Composable
private fun headsUpTopInset(): Dp {
    val safeTop = WindowInsets.safeContent.asPaddingValues().calculateTopPadding()
    // A constant min padding when the device doesn't require safeTop (such as on Desktop)
    return maxOf(safeTop, dimensionResource(R.dimen.heads_up_status_bar_padding))
}

/**
 * Calculates the vertical offset for the heads-up notification based on the user's scroll.
 *
 * This function implements a linear interpolation that maps the [scrollOffset] to a physical
 * Y-position, so that the notification moves faster than the finger swipe to ensure it completely
 * clears the screen no matter where on the notification the gesture started.
 * - At rest (scrollOffset = 0): Returns -minScrollOffset. This positions the HUN at its rest
 *   position: just below the safeTop (top padding from safeContent, or heads_up_status_bar_padding
 *   if safeContent has 0 topPadding)
 * - Fully offscreen (scrollOffset = minScrollOffset): Returns -topHeadsUpHeight. This positions the
 *   HUN completely off-screen above the window.
 *
 * @param scrollOffset The current scroll value (negative, ranging from [minScrollOffset] to 0).
 * @param minScrollOffset The lower bound of the scroll (negative, equivalent to -[headsUpTopInset])
 * @param topHeadsUpHeight The height of the heads-up notification.
 * @return The Y-offset for the HeadsUpPlaceholder.
 */
private fun calculateHeadsUpPlaceholderYOffset(
    scrollOffset: Int,
    minScrollOffset: Int,
    topHeadsUpHeight: Int,
): Int {
    return -minScrollOffset +
        (scrollOffset * (-minScrollOffset + topHeadsUpHeight) / -minScrollOffset)
}

private fun velocityOrPositionalThresholdReached(
    scrollOffset: Float,
    minScrollOffset: Float,
    availableVelocityY: Float,
): Boolean {
    return availableVelocityY < HUN_SNOOZE_VELOCITY_THRESHOLD ||
        (availableVelocityY <= 0f &&
            scrollOffset < minScrollOffset * HUN_SNOOZE_POSITIONAL_THRESHOLD_FRACTION)
}

/**
 * Takes a range, current value, and delta, and updates the current value by the delta, coercing the
 * result within the given range. Returns how much of the delta was consumed.
 */
private fun consumeDeltaWithinRange(
    current: Float,
    setCurrent: (Float) -> Unit,
    min: Float,
    max: Float,
    delta: Float,
): Float {
    return if (delta < 0 && current > min) {
        val remainder = (current + delta - min).coerceAtMost(0f)
        setCurrent((current + delta).coerceAtLeast(min))
        delta - remainder
    } else if (delta > 0 && current < max) {
        val remainder = (current + delta).coerceAtLeast(0f)
        setCurrent((current + delta).coerceAtMost(max))
        delta - remainder
    } else 0f
}

private val DEBUG_HUN_COLOR = Color(0f, 0f, 1f, 0.2f)
private const val HUN_SNOOZE_POSITIONAL_THRESHOLD_FRACTION = 0.25f
private const val HUN_SNOOZE_VELOCITY_THRESHOLD = -70f
