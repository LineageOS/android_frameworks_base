/*
 * Copyright (C) 2023 The Android Open Source Project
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
 *
 */

package com.android.systemui.notifications.ui.composable

import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.withoutVisualEffect
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastMaxOf
import androidx.compose.ui.util.fastMinOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.HeadsUpContentPicker
import com.android.compose.animation.scene.ValueKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.gesture.effect.OffsetOverscrollEffect
import com.android.compose.gesture.effect.rememberOffsetOverscrollEffect
import com.android.compose.modifiers.animateContentSizeNoClip
import com.android.compose.modifiers.animatedBackground
import com.android.compose.modifiers.noOpScrollable
import com.android.compose.modifiers.onUnplaced
import com.android.compose.modifiers.padding
import com.android.compose.modifiers.thenIf
import com.android.compose.nestedscroll.OnStopScope
import com.android.compose.nestedscroll.PriorityNestedScrollConnection
import com.android.compose.nestedscroll.ScrollController
import com.android.compose.snapshot.ObserveReads
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.internal.jank.Cuj.CUJ_NOTIFICATION_SHADE_ROW_EXPAND
import com.android.internal.jank.Cuj.CUJ_NOTIFICATION_SHADE_SCROLL_FLING
import com.android.internal.jank.InteractionJankMonitor
import com.android.systemui.DejankUtils
import com.android.systemui.Flags
import com.android.systemui.Flags.enableShortContentOverscrollUnconditionally
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.notifications.intelligence.rules.shared.NotificationRulesUi
import com.android.systemui.notifications.intelligence.rules.ui.viewmodel.NotificationRulesParentViewModel
import com.android.systemui.notifications.ui.YSpace
import com.android.systemui.res.R
import com.android.systemui.scene.session.ui.composable.SaveableSession
import com.android.systemui.scene.session.ui.composable.sessionCoroutineScope
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.notification.shared.EmptyShadeInCompose
import com.android.systemui.statusbar.notification.shared.NsslTouchDispatchFix
import com.android.systemui.statusbar.notification.shared.ScrollShadeOnBottomNotifExpand
import com.android.systemui.statusbar.notification.stack.shared.model.AccessibilityScrollEvent
import com.android.systemui.statusbar.notification.stack.shared.model.ShadeScrimRounding
import com.android.systemui.statusbar.notification.stack.shared.model.ShadeScrollState
import com.android.systemui.statusbar.notification.stack.ui.view.NotificationScrollView
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationTransitionThresholds.EXPANSION_FOR_MAX_SCRIM_ALPHA
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationsPlaceholderViewModel
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch

object Notifications {
    object Elements {
        /**
         * The [ElementKey] identifying the rounded rect surface behind Notifications the shade.
         * This surface is fully defined in Compose, so this key can be used to define the Scrim's
         * behavior during STL transitions.
         */
        val NotificationScrim = ElementKey("NotificationScrim")
        /**
         * The [ElementKey] identifying the space reserved for the main list of notifications. This
         * key only links to an empty box sized to the height of the Stack (placeholder), so STL
         * transitions are not fully supported here, except vertical positioning.
         *
         * If you change the contentPicker of this element, consider also changing
         * [StackPlaceholderContentPicker].
         */
        val StackPlaceholder = ElementKey("StackPlaceholder")
        /** The message that appears when there are no notifications in the shade. */
        val EmptyShadeContent = ElementKey("EmptyShade")
        /**
         * The [ElementKey] identifying the space reserved for the top HUN. This key only links to
         * an empty box sized to the height of Notifications (placeholder), so STL transitions are
         * not fully supported here, except vertical positioning.
         *
         * If you change the contentPicker of this element, consider also changing
         * [HeadsUpPlaceholderContentPicker].
         */
        val HeadsUpNotificationPlaceholder =
            ElementKey(
                "HeadsUpNotificationPlaceholder",
                contentPicker =
                    HeadsUpContentPicker(
                        sceneWithShadeCollapsed = Scenes.Lockscreen,
                        sceneWithShadeExpanded = Scenes.Shade,
                    ),
            )
    }

    object SharedValues {
        /**
         * The [ValueKey] identifying the animated value of the rounded rect surface behind
         * Notifications the shade, tagged with the key [Elements.NotificationScrim].
         */
        val NotificationScrimCornerRadius = ValueKey("NotificationScrimCornerRadius")
    }
}

/** Adds the space where notification stack should appear in the scene. */
@Composable
fun ContentScope.ConstrainedNotificationStack(
    stackScrollView: NotificationScrollView,
    viewModel: NotificationsPlaceholderViewModel,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .onSizeChanged { viewModel.onConstrainedAvailableSpaceChanged(it.height) }
                .onPlaced {
                    val rawBounds = it.rawYSpaceInWindow()
                    debugLog(viewModel) { "Constrained.container onPlaced bounds=$rawBounds" }
                    viewModel.setStackBounds(rawBounds)
                }
                .onUnplaced {
                    debugLog(viewModel) { "Constrained.container onUnplaced" }
                    viewModel.resetStackBounds()
                    viewModel.onLockScreenStackBottomChanged(-1f)
                }
    ) {
        StackPlaceholder(
            tag = "Constrained",
            viewModel = viewModel,
            modifier =
                Modifier.fillMaxWidth()
                    .notificationStackHeight(view = stackScrollView, constrainToMaxHeight = true)
                    .onGloballyPositioned { coordinates ->
                        viewModel.onLockScreenStackBottomChanged(
                            coordinates.boundsInWindow().bottom
                        )
                    },
        )
        HeadsUpNotificationPlaceholder(
            tag = "Constrained",
            stackScrollView = stackScrollView,
            viewModel = viewModel,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

/** Standalone version of the Scrolling Notification Stack. */
@Composable
fun ContentScope.ScrollingNotificationPanel(
    tag: String,
    shadeSession: SaveableSession,
    stackScrollView: NotificationScrollView,
    viewModel: NotificationsPlaceholderViewModel,
    jankMonitor: InteractionJankMonitor,
    stackTopPadding: Dp,
    stackBottomPadding: () -> Dp,
    modifier: Modifier = Modifier,
    shouldFillMaxHeight: Boolean = false,
    shouldDrawScrimBackground: Boolean = true,
    useVerticalOverscrollEffect: Boolean = true,
    isActivated: Boolean = true,
    contentScrollState: ScrollState =
        shadeSession.rememberSaveableSession(saver = ScrollState.Saver, key = "ScrollState") {
            ScrollState(initial = 0)
        },
    isEmptySpaceClickable: Boolean = false,
    onEmptySpaceClick: (TransitionState) -> Unit = {},
    scrollableContent: @Composable () -> Unit,
    fixedContent: @Composable () -> Unit = {},
) {
    val scrollingContentOverscrollEffect =
        if (enableShortContentOverscrollUnconditionally()) null
        else rememberOffsetOverscrollEffect()
    val shortContentOverscrollEffect = rememberOffsetOverscrollEffect()

    if (isActivated && isAlwaysComposedContentVisible()) {
        ObserveReads {
            val scrollState =
                ShadeScrollState(
                    // we are not scrolled to the top unless the scroll position is zero,
                    isScrolledToTop = contentScrollState.value == 0,
                    scrollPosition = contentScrollState.value,
                    maxScrollPosition = contentScrollState.maxValue,
                )
            viewModel.setScrollState(scrollState)
        }
    }
    val composeViewRoot = LocalView.current
    NestedScrollingNotificationPanel(
        tag = "$tag.Scrolling",
        shadeSession = shadeSession,
        stackScrollView = stackScrollView,
        viewModel = viewModel,
        jankMonitor = jankMonitor,
        modifier =
            modifier
                .disableSwipesWhenScrolling() // prevents scene changes
                .trackScrolling(
                    onScrollStarted = {
                        DejankUtils.notifyRendererOfExpensiveFrame(composeViewRoot, "NotifScroll")
                        jankMonitor.begin(composeViewRoot, CUJ_NOTIFICATION_SHADE_SCROLL_FLING)
                        debugLog(viewModel) { "SCROLL START" }
                    },
                    onScrollFinished = {
                        debugLog(viewModel) { "SCROLL END" }
                        jankMonitor.end(CUJ_NOTIFICATION_SHADE_SCROLL_FLING)
                    },
                ),
        stackTopPadding = stackTopPadding,
        stackBottomPadding = stackBottomPadding,
        shouldContentFillMaxSize = shouldFillMaxHeight,
        shouldScrimBackgroundFillMaxHeight = false,
        shouldDrawScrimBackground = shouldDrawScrimBackground,
        useVerticalOverscrollEffect = useVerticalOverscrollEffect,
        isActivated = isActivated,
        contentScrollState = contentScrollState,
        scrollingContentOverscrollEffect = scrollingContentOverscrollEffect,
        shortContentOverscrollEffect = shortContentOverscrollEffect,
        isEmptySpaceClickable = isEmptySpaceClickable,
        onEmptySpaceClick = onEmptySpaceClick,
        scrollableContent = scrollableContent,
        fixedContent = fixedContent,
    )
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun ContentScope.NestedScrollingNotificationPanel(
    tag: String,
    shadeSession: SaveableSession,
    stackScrollView: NotificationScrollView,
    viewModel: NotificationsPlaceholderViewModel,
    jankMonitor: InteractionJankMonitor,
    stackTopPadding: Dp,
    stackBottomPadding: () -> Dp,
    contentScrollState: ScrollState,
    scrollingContentOverscrollEffect: OffsetOverscrollEffect?,
    shortContentOverscrollEffect: OffsetOverscrollEffect,
    modifier: Modifier = Modifier,
    shouldContentFillMaxSize: Boolean,
    shouldScrimBackgroundFillMaxHeight: Boolean,
    shouldDrawScrimBackground: Boolean = true,
    animatedScrimCornerRadius: (() -> Dp)? = null,
    useVerticalOverscrollEffect: Boolean = true,
    isActivated: Boolean = true,
    isEmptySpaceClickable: Boolean,
    onEmptySpaceClick: (TransitionState) -> Unit,
    allowSwipeToExpandChildren: () -> Boolean = { contentScrollState.value == 0 },
    scrollableContent: @Composable () -> Unit,
    fixedContent: @Composable () -> Unit = {},
) {
    if (enableShortContentOverscrollUnconditionally()) {
        require(scrollingContentOverscrollEffect == null)
    } else {
        requireNotNull(scrollingContentOverscrollEffect)
    }
    /**
     * Space available for the notification stack on the screen. These bounds don't scroll off the
     * screen, and respect the scrim paddings, scrim clipping.
     */
    val stackBoundsOnScreen = remember { mutableStateOf(Rect.Zero) }

    /**
     * This connection is only needed to dispatch on-demand scroll events upwards in the nested
     * scrolling hierarchy.
     */
    val nestedScrollDispatcher = remember { NestedScrollDispatcher() }

    // The top y bound of the IME.
    val imeTop = remember { mutableFloatStateOf(0f) }

    // Some scenes or overlays that use this Composable may be using alwaysCompose=true which will
    // cause them to compose everything but not be visible. Because these side effects push UI state
    // upstream to observers which are shared between callers of this composable, invisible
    // components could pollute the shared state with incorrect values. The cleanest way to prevent
    // this is to remove these side effects when the content is not visible.
    if (isActivated && isAlwaysComposedContentVisible()) {
        val coroutineScope = shadeSession.sessionCoroutineScope(key = "NotificationScrollingStack")

        val isRemoteInputActive by viewModel.isRemoteInputActive.collectAsStateWithLifecycle(false)

        // The bottom Y bound of the currently focused remote input notification.
        val remoteInputRowBottom by
            viewModel.remoteInputRowBottomBound.collectAsStateWithLifecycle(0f)

        // if remote input state changes, compare the row and IME's overlap and offset the scrim and
        // placeholder accordingly.
        LaunchedEffect(isRemoteInputActive, remoteInputRowBottom, imeTop) {
            imeTop.floatValue = 0f
            snapshotFlow { imeTop.floatValue }
                .collect { imeTopValue ->
                    // Only scroll the stack if IME value has been populated (IME placeholder has
                    // been composed at least once), and our remote input row overlaps with the ime
                    // bounds.
                    if (
                        isRemoteInputActive &&
                            imeTopValue > 0f &&
                            remoteInputRowBottom > imeTopValue
                    ) {
                        scrollStackBy(
                            delta = Offset(x = 0f, y = remoteInputRowBottom - imeTopValue),
                            nestedScrollDispatcher = nestedScrollDispatcher,
                            scrollState = contentScrollState,
                        )
                    }
                }
        }

        // TalkBack sends a scroll event, when it wants to navigate to an item that is not displayed
        // in the current viewport.
        LaunchedEffect(viewModel) {
            viewModel.setAccessibilityScrollEventConsumer { event ->
                // scroll up, or down by the height of the visible portion of the notification stack
                val direction =
                    when (event) {
                        AccessibilityScrollEvent.SCROLL_UP -> -1
                        AccessibilityScrollEvent.SCROLL_DOWN -> 1
                    }
                val viewPortHeight = stackBoundsOnScreen.value.height
                val scrollStep = max(0f, viewPortHeight - stackScrollView.stackBottomInset)
                val scrollPosition = contentScrollState.value.toFloat()
                val scrollRange = contentScrollState.maxValue.toFloat()
                val targetScroll =
                    (scrollPosition + direction * scrollStep).coerceIn(0f, scrollRange)
                coroutineScope.launch {
                    scrollStackBy(
                        delta = Offset(x = 0f, y = targetScroll - scrollPosition),
                        nestedScrollDispatcher = nestedScrollDispatcher,
                        scrollState = contentScrollState,
                    )
                }
            }
            try {
                awaitCancellation()
            } finally {
                viewModel.setAccessibilityScrollEventConsumer(null)
            }
        }

        // When expanding the bottom-most notification row, NSSL emits the overflow scroll deltas
        // in syntheticScroll. We collect these events here to synchronously scroll the Compose
        // Column down during the drag gesture and spring animations.
        if (ScrollShadeOnBottomNotifExpand.isEnabled) {
            LaunchedEffect(viewModel) {
                viewModel.syntheticScroll.collect { delta ->
                    if (delta > 0f) {
                        contentScrollState.dispatchRawDelta(delta)
                    }
                }
            }
        }
    }

    val density = LocalDensity.current
    val expansionFraction by viewModel.expandFraction.collectAsStateWithLifecycle(0f)
    val screenHeight = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }

    /** Total vertical stack padding in pixels. */
    val stackVerticalPaddingPx = {
        with(density) { (stackTopPadding + stackBottomPadding()).toPx() }.roundToInt()
    }

    val scrimRounding =
        viewModel.shadeScrimRounding.collectAsStateWithLifecycle(ShadeScrimRounding())

    val swipeToExpandNotificationScrollConnection =
        shadeSession.rememberSession(
            key = "SwipeToExpandNotificationScrollConnection",
            density,
            viewModel.isCurrentGestureExpandingNotification,
        ) {
            PriorityNestedScrollConnection(
                orientation = Orientation.Vertical,
                // Enable preScroll for nested connection while expanding notification
                // so that the scrim does not consume the scroll event.
                canStartPreScroll = { offsetAvailable, _, _ ->
                    offsetAvailable < 0 && viewModel.isCurrentGestureExpandingNotification
                },
                canStartPostScroll = { _, _, _ -> viewModel.isCurrentGestureExpandingNotification },
                onStart = { _ ->
                    object : ScrollController {
                        override fun onScroll(
                            deltaScroll: Float,
                            source: NestedScrollSource,
                        ): Float {
                            return if (viewModel.isCurrentGestureExpandingNotification) {
                                // consume all the amount, when this swipe is expanding a
                                // notification
                                deltaScroll
                            } else {
                                // don't consume anything, when the expansion is done
                                0f
                            }
                        }

                        override fun onCancel() {
                            // No-op
                        }

                        override fun canStopOnPreFling(): Boolean = false

                        override suspend fun OnStopScope.onStop(initialVelocity: Float): Float = 0f
                    }
                },
            )
        }

    // A NestedScrollConnection that locks scrolling while expanding a notification.
    // It consumes all vertical scroll deltas to prevent the parent Scene Container
    // from scrolling the shade or Quick Settings panel down during the downward swipe.
    var isExpandingNotification by remember { mutableStateOf(false) }
    val swipeToExpandNotificationScrollLockConnection =
        remember(viewModel) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    return if (isExpandingNotification) {
                        Offset(x = 0f, y = available.y)
                    } else {
                        Offset.Zero
                    }
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    return if (isExpandingNotification) {
                        Offset(x = 0f, y = available.y)
                    } else {
                        Offset.Zero
                    }
                }
            }
        }

    val interactionSource = remember { MutableInteractionSource() }

    val expansionOverscrollEffect = rememberOffsetOverscrollEffect()

    ScrimContainer(
        modifier =
            modifier
                .element(Notifications.Elements.NotificationScrim)
                // Only apply visual effects when the background is drawn.
                .thenIf(shouldDrawScrimBackground) {
                    // When the background is not drawn, this tag is applied to the outer container.
                    Modifier.sysuiResTag("notifications_container")
                        // Apply overscroll visuals (visuals only, no event handling):
                        .thenIf(useVerticalOverscrollEffect) {
                            // SceneContainer transitions
                            Modifier.overscroll(verticalOverscrollEffect)
                        }
                        .thenIf(scrollingContentOverscrollEffect != null) {
                            // Content scrolling, obsolete once
                            // `com.android.systemui.short_content_overscroll` is enabled
                            Modifier.overscroll(scrollingContentOverscrollEffect)
                        }
                        .overscroll(shortContentOverscrollEffect) // Short/Empty content swipes
                        .overscroll(expansionOverscrollEffect) // Child swipe-to-expand gesture
                }
                .clickable(
                    enabled = isEmptySpaceClickable,
                    interactionSource = interactionSource,
                    indication = null, // Prevent flicker on transition
                    onClick = { onEmptySpaceClick(layoutState.transitionState) },
                ),
        shouldBackgroundFillMaxHeight = shouldScrimBackgroundFillMaxHeight,
        content = {
            /**
             * Whether the is too short use [verticalScroll], in which case the short content
             * scrollable workaround is enabled. Always enabled with
             * scrollingContentOverscrollEffect
             */
            val enableShortContentScrollable by
                remember(contentScrollState) {
                    derivedStateOf {
                        enableShortContentOverscrollUnconditionally() ||
                            contentScrollState.maxValue == 0
                    }
                }

            var layoutCoordinates: LayoutCoordinates? by remember { mutableStateOf(null) }

            val composeViewRoot = LocalView.current

            // NotificationPanel content
            Box(
                Modifier.thenIf(Flags.notificationPanelAnimateSize() && !shouldContentFillMaxSize) {
                    Modifier.animateContentSizeNoClip()
                }
            ) {
                Column(
                    modifier =
                        Modifier.then(
                                if (shouldContentFillMaxSize) Modifier.fillMaxSize()
                                else Modifier.fillMaxWidth()
                            )
                            .padding(
                                top = { stackTopPadding.roundToPx() },
                                bottom = { stackBottomPadding().roundToPx() },
                            )
                            .onPlaced {
                                val rawBounds = it.rawYSpaceInWindow()
                                debugLog(viewModel) {
                                    "$tag.NestedScroll.container onPlaced bounds=$rawBounds"
                                }
                                viewModel.setStackBounds(rawBounds)
                                layoutCoordinates = it
                            }
                            .onUnplaced {
                                debugLog(viewModel) { "$tag.NestedScroll.container onUnplaced" }
                                viewModel.resetStackBounds()
                                layoutCoordinates = null
                            }
                            .debugBackground(viewModel, DEBUG_BOX_COLOR)
                            // TODO(b/492154283): When NsslTouchDispatchFix is permanently enabled
                            //  and the legacy touch path is removed, we can remove both scroll lock
                            //  connections (also swipeToExpandNotificationScrollLockConnection).
                            //  We can instead rely entirely on pointer consumption in
                            //  SwipeToExpandNotificationModifier to lock parent scrolling.
                            .thenIf(!NsslTouchDispatchFix.isEnabled) {
                                Modifier.nestedScroll(swipeToExpandNotificationScrollConnection)
                            }
                            .thenIf(ScrollShadeOnBottomNotifExpand.isEnabled) {
                                Modifier.nestedScroll(swipeToExpandNotificationScrollLockConnection)
                            }
                            .nestedScroll(
                                connection = remember { object : NestedScrollConnection {} },
                                dispatcher = nestedScrollDispatcher,
                            )
                            // Scroll vertically when content exceeds available height.
                            .verticalScroll(
                                contentScrollState,
                                // Disable visuals; The effect applies to the scrim.
                                overscrollEffect =
                                    scrollingContentOverscrollEffect?.withoutVisualEffect(),
                            )
                            // Workaround: Separate scrollable to enable overscroll on short
                            // content that fits in the vertical bounds (b/295810376).
                            .noOpScrollable(
                                orientation = Orientation.Vertical,
                                // This node doesn't apply visuals; No wrapper needed.
                                overscrollEffect = shortContentOverscrollEffect,
                                // Active only when the content is non-scrollable.
                                enabled = enableShortContentScrollable,
                            )
                            .thenIf(NsslTouchDispatchFix.isEnabled) {
                                Modifier.swipeToExpandNotification(
                                    callback = stackScrollView.getExpandHelperCallback(),
                                    onGestureStarted = {
                                        isExpandingNotification = true
                                        jankMonitor.begin(
                                            composeViewRoot,
                                            CUJ_NOTIFICATION_SHADE_ROW_EXPAND,
                                        )
                                    },
                                    onGestureFinished = {
                                        isExpandingNotification = false
                                        jankMonitor.end(CUJ_NOTIFICATION_SHADE_ROW_EXPAND)
                                    },
                                    overscrollEffect = expansionOverscrollEffect,
                                    layoutCoordinatesProvider = { layoutCoordinates },
                                    allowStartGesture = allowSwipeToExpandChildren,
                                    velocityThresholdPx = with(density) { 125.dp.toPx() }, // px/sec
                                    distanceThresholdPx = with(density) { 56.dp.toPx() },
                                )
                            }
                            // Added extra bottom padding for keeping footerView inside
                            // parent ViewBounds during overscroll, refer to b/437347340#comment3
                            .padding(bottom = 4.dp)
                            .onGloballyPositioned { coordinates ->
                                stackBoundsOnScreen.value = coordinates.boundsInWindow()
                            }
                ) {
                    scrollableContent()
                    Spacer(
                        modifier =
                            Modifier.windowInsetsBottomHeight(WindowInsets.imeAnimationTarget)
                                .onGloballyPositioned { coordinates: LayoutCoordinates ->
                                    imeTop.floatValue = screenHeight - coordinates.size.height
                                }
                    )
                }

                fixedContent()

                if (viewModel.isVisualDebuggingEnabled) {
                    Text(
                        text = "$tag.Nested",
                        color = DEBUG_BOX_COLOR.copy(alpha = 0.7f),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
        },
        background = {
            // NotificationPanel background
            val scrimBackgroundColor = LocalAndroidColorScheme.current.surfaceEffect0
            val scrimCornerRadius = dimensionResource(R.dimen.notification_scrim_corner_radius)
            Box(
                modifier =
                    // Use onPlaced/onUnplaced instead of onGloballyPositioned to avoid
                    // receiving 0x0 bounds when the element is detached/unplaced but still
                    // composed.
                    // Use the ScrimBounds from the component that draws this element, and is being
                    // sized correctly to cover any holes during Scene transition.
                    Modifier.onPlaced { coordinates ->
                            if (!isAlwaysComposedContentVisible()) return@onPlaced

                            val boundsInWindow = coordinates.boundsInWindow(clipBounds = false)
                            debugLog(viewModel) {
                                "$tag.SCRIM onGloballyPositioned:" +
                                    " size=${coordinates.size}" +
                                    " bounds=$boundsInWindow"
                            }
                            viewModel.onScrimBoundsChanged(boundsInWindow)
                        }
                        .onUnplaced { viewModel.onScrimBoundsChanged(null) }
                        // The background color that makes the surface behind Notifications.
                        .thenIf(shouldDrawScrimBackground) {
                            Modifier.animatedBackground(
                                alpha = {
                                    (expansionFraction / EXPANSION_FOR_MAX_SCRIM_ALPHA)
                                        .coerceAtMost(1f)
                                },
                                color = { scrimBackgroundColor },
                                shape = {
                                    val cornerRadius =
                                        animatedScrimCornerRadius?.invoke() ?: scrimCornerRadius
                                    scrimRounding.value.toRoundedCornerShape(cornerRadius)
                                },
                            )
                        }
            )
        },
    )
}

/** Contents of the NotificationShade that are not scrollable. */
@Composable
internal fun ContentScope.NonScrollingNotificationShadeContent(
    tag: String,
    viewModel: NotificationsPlaceholderViewModel,
    stackScrollView: NotificationScrollView,
    notificationRulesParentViewModel: NotificationRulesParentViewModel?,
    stackTopPadding: Dp,
    modifier: Modifier = Modifier,
    shouldIncludeHeadsUpSpace: Boolean = true,
) {
    Box(modifier) {
        if (EmptyShadeInCompose.isEnabled) {
            val isEmptyShadeVisible by
                viewModel.isEmptyShadeVisible.collectAsStateWithLifecycle(initialValue = false)
            AnimatedVisibility(
                visible = isEmptyShadeVisible,
                modifier = Modifier.align(Alignment.Center),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                viewModel.emptyShadeComposer.Content(
                    viewModelFactory = viewModel.emptyShadeViewModelFactory,
                    modifier =
                        Modifier.element(Notifications.Elements.EmptyShadeContent)
                            .sysuiResTag("empty_shade_content"),
                )
            }
        }
        if (shouldIncludeHeadsUpSpace) {
            HeadsUpNotificationPlaceholder(
                tag = tag,
                stackScrollView = stackScrollView,
                viewModel = viewModel,
                modifier = Modifier.padding(top = stackTopPadding),
            )
        }
        if (NotificationRulesUi.isEnabled) {
            NotificationRulesEntryPoint(
                notificationRulesParentViewModel = notificationRulesParentViewModel,
                modifier = Modifier.fillMaxWidth().align(alignment = Alignment.BottomStart),
            )
        }
    }
}

/** Composable showing an entry point into the notification rules page. */
@Composable
private fun NotificationRulesEntryPoint(
    notificationRulesParentViewModel: NotificationRulesParentViewModel?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    if (!NotificationRulesUi.isEnabled || notificationRulesParentViewModel == null) {
        return
    }
    Box(modifier = modifier) {
        Button(
            onClick = { notificationRulesParentViewModel.launchNotificationRulesActivity(context) }
        ) {
            Icon(
                imageVector = Icons.Filled.FilterList,
                contentDescription = stringResource(R.string.notification_rules_activity_title),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * Scrolls the Stack by a given [delta] while properly dispatching nested scroll events.
 *
 * Note: [delta] represents **"scroll deltas"** (where positive means scrolling DOWN the list,
 * simulating a finger dragging UP).
 */
@VisibleForTesting
suspend fun scrollStackBy(
    delta: Offset,
    nestedScrollDispatcher: NestedScrollDispatcher,
    scrollState: ScrollState,
): Offset {
    // Invert because ScrollState expects scroll space (positive = up), and delta is pointer space.
    val invertedConsumed =
        performNestedScroll(delta = -delta, nestedScrollDispatcher = nestedScrollDispatcher) {
            available ->
            val consumedByScroll = scrollState.scrollBy(-available.y)
            Offset(x = 0f, y = -consumedByScroll)
        }
    return -invertedConsumed
}

/** A utility for wrapping a scroll operation with the Compose Nested Scroll protocol. */
private inline fun performNestedScroll(
    delta: Offset,
    nestedScrollDispatcher: NestedScrollDispatcher,
    performScroll: (Offset) -> Offset,
): Offset {
    val preConsumed =
        nestedScrollDispatcher.dispatchPreScroll(
            available = delta,
            source = NestedScrollSource.UserInput,
        )
    val available = delta - preConsumed
    val consumed = performScroll(available)
    val left = available - consumed
    val postConsumed =
        nestedScrollDispatcher.dispatchPostScroll(
            consumed = consumed,
            available = left,
            source = NestedScrollSource.UserInput,
        )
    return consumed + preConsumed + postConsumed
}

internal inline fun debugLog(viewModel: NotificationsPlaceholderViewModel, msg: () -> Any) {
    if (viewModel.isDebugLoggingEnabled) {
        Log.d(TAG, msg().toString())
    }
}

internal fun Modifier.debugBackground(
    viewModel: NotificationsPlaceholderViewModel,
    color: Color,
): Modifier =
    if (viewModel.isVisualDebuggingEnabled) {
        background(color)
    } else {
        this
    }

private fun ShadeScrimRounding.toRoundedCornerShape(radius: Dp): RoundedCornerShape {
    val topRadius = if (isTopRounded) radius else 0.dp
    val bottomRadius = if (isBottomRounded) radius else 0.dp
    return RoundedCornerShape(
        topStart = topRadius,
        topEnd = topRadius,
        bottomStart = bottomRadius,
        bottomEnd = bottomRadius,
    )
}

private const val TAG = "FlexiNotifs"
private val DEBUG_BOX_COLOR = Color(0f, 1f, 0f, 0.2f)

/**
 * The vertical boundaries of this layout relative to the window's origin, without being clipped to
 * the window bounds.
 *
 * This is different from [boundsInWindow], which clips the bounds to the window. Unclipped bounds
 * are needed when a layout is positioned off-screen, for example during a scene transition.
 */
internal fun LayoutCoordinates.rawYSpaceInWindow(): YSpace {
    val root = findRootCoordinates()

    // Explicitly set clipBounds=false to ensure we get the raw, unclipped bounds, as the default
    // (true) would clip if any layout between sourceCoordinates and root has clip enabled.
    val bounds = root.localBoundingBoxOf(sourceCoordinates = this, clipBounds = false)
    val boundsLeft = bounds.left
    val boundsTop = bounds.top
    val boundsRight = bounds.right
    val boundsBottom = bounds.bottom

    if (boundsLeft == boundsRight || boundsTop == boundsBottom) {
        return YSpace.Zero
    }

    val topLeft = root.localToWindow(Offset(boundsLeft, boundsTop))
    val topRight = root.localToWindow(Offset(boundsRight, boundsTop))
    val bottomRight = root.localToWindow(Offset(boundsRight, boundsBottom))
    val bottomLeft = root.localToWindow(Offset(boundsLeft, boundsBottom))

    val top = fastMinOf(topLeft.y, topRight.y, bottomLeft.y, bottomRight.y)
    val bottom = fastMaxOf(topLeft.y, topRight.y, bottomLeft.y, bottomRight.y)

    return YSpace(top, bottom)
}

/**
 * The boundaries of this layout relative to the window's origin, without being clipped to the
 * window bounds.
 *
 * This is different from [boundsInWindow], which clips the bounds to the window. Unclipped bounds
 * are needed when a layout is positioned off-screen, for example during a scene transition.
 */
internal fun LayoutCoordinates.rawBoundsInWindow(): Rect {
    val root = findRootCoordinates()

    // Explicitly set clipBounds=false to ensure we get the raw, unclipped bounds, as the default
    // (true) would clip if any layout between sourceCoordinates and root has clip enabled.
    val bounds = root.localBoundingBoxOf(sourceCoordinates = this, clipBounds = false)
    val boundsLeft = bounds.left
    val boundsTop = bounds.top
    val boundsRight = bounds.right
    val boundsBottom = bounds.bottom

    val topLeft = root.localToWindow(Offset(boundsLeft, boundsTop))
    val topRight = root.localToWindow(Offset(boundsRight, boundsTop))
    val bottomRight = root.localToWindow(Offset(boundsRight, boundsBottom))
    val bottomLeft = root.localToWindow(Offset(boundsLeft, boundsBottom))

    return Rect(
        left = fastMinOf(topLeft.x, topRight.x, bottomLeft.x, bottomRight.x),
        top = fastMinOf(topLeft.y, topRight.y, bottomLeft.y, bottomRight.y),
        right = fastMaxOf(topLeft.x, topRight.x, bottomLeft.x, bottomRight.x),
        bottom = fastMaxOf(topLeft.y, topRight.y, bottomLeft.y, bottomRight.y),
    )
}
