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

package com.android.systemui.headline.ui.composable

import android.annotation.IdRes
import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.approachLayout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.viewinterop.AndroidView
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.android.compose.animation.Expandable
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.SceneTransitionLayout
import com.android.compose.animation.scene.SceneTransitionLayoutState
import com.android.compose.animation.scene.Swipe
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.compose.gesture.effect.OffsetOverscrollEffectFactory
import com.android.compose.gesture.effect.TanhOverscrollDistanceConverter
import com.android.compose.modifiers.thenIf
import com.android.compose.theme.PlatformTheme
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.animation.Expandable
import com.android.systemui.animation.TransitionSource
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.common.ui.compose.load
import com.android.systemui.common.ui.compose.windowinsets.LocalDisplayCutout
import com.android.systemui.compose.modifiers.sysUiResTagContainer
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.headline.shared.HeadlineContentColor
import com.android.systemui.headline.ui.composable.HeadlineDefaults.DotIndicatorOffset
import com.android.systemui.headline.ui.composable.HeadlineDefaults.DotIndicatorSize
import com.android.systemui.headline.ui.composable.HeadlineDefaults.HeadlineHeight
import com.android.systemui.headline.ui.composable.HeadlineDefaults.HeadlineHorizontalPadding
import com.android.systemui.headline.ui.composable.HeadlineDefaults.IconSize
import com.android.systemui.headline.ui.composable.HeadlineDefaults.MaxHeadlineChipWidth
import com.android.systemui.headline.ui.composable.HeadlineDefaults.OVERSCROLL_TILT
import com.android.systemui.headline.ui.composable.HeadlineDefaults.OutlineWidth
import com.android.systemui.headline.ui.composable.HeadlineDefaults.OverscrollMaxDistance
import com.android.systemui.headline.ui.composable.HeadlineDefaults.StatusBarIconViewId
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel.Companion.GoneScene
import com.android.systemui.headline.ui.viewmodel.toHeadlineItemKey
import com.android.systemui.statusbar.chips.ui.compose.neverDecreaseWidth
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.ClickBehavior
import com.android.systemui.statusbar.chips.ui.viewmodel.formatTimeRemainingData
import com.android.systemui.statusbar.chips.ui.viewmodel.rememberChronometerState
import com.android.systemui.statusbar.chips.ui.viewmodel.rememberTimeRemainingState
import com.android.systemui.statusbar.chips.ui.viewmodel.toFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.launch

/** Implementation of the [Headline] composer. */
class HeadlineImpl @Inject constructor() : Headline {
    @Composable
    override fun Content(viewModel: HeadlineViewModel, modifier: Modifier) {
        Headline(viewModel, modifier = modifier)
    }

    @Composable
    override fun ExpandedContent(viewModel: HeadlineViewModel, modifier: Modifier) {
        ExpandedHeadline(viewModel, modifier = modifier)
    }
}

/** The top-level composable for the Headline UI. */
@Composable
fun Headline(viewModel: HeadlineViewModel, modifier: Modifier = Modifier) {
    val sceneState = rememberHeadlineCarouselSceneState(viewModel)
    Headline(viewModel, sceneState, modifier)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
fun Headline(
    viewModel: HeadlineViewModel,
    sceneState: HeadlineCarouselSceneState,
    modifier: Modifier = Modifier,
) {
    ContentColorProvider {
        var stlPositionInRoot by remember { mutableStateOf(Offset.Zero) }
        CompositionLocalProvider(
            LocalTextStyle provides MaterialTheme.typography.titleSmallEmphasized
        ) {
            // Wrap SceneTransitionLayout in a full-width Box to make cutout alignment stable during
            // transitions. If we applied alignWithCutout directly to SceneTransitionLayout, it
            // would cause small horizontal jumps as the layout changes size during transitions.
            Box(
                modifier =
                    modifier
                        .sysUiResTagContainer()
                        .fillMaxWidth()
                        .alignWithCutout(LocalDisplayCutout.current, minHeight = HeadlineHeight)
            ) {
                // Each scene should report their target bounds for the scrim animation
                val onNewBounds =
                    remember(viewModel) { { rect: Rect -> viewModel.uiBounds = rect } }
                val overscrollEffectFactory = rememberHeadlineOffsetOverscrollEffectFactory()

                SceneTransitionLayout(
                    state = sceneState.state,
                    transitions = HeadlineTransitions,
                    modifier =
                        Modifier.align(Alignment.Center).fillMaxHeight().onPlaced {
                            stlPositionInRoot = it.positionInRoot()
                        },
                    debugName = "Headline",
                ) {
                    scene(GoneScene) {
                        GoneScene(
                            onNewBounds = onNewBounds,
                            currentBounds = { viewModel.uiBounds },
                            stlPositionInRoot = stlPositionInRoot,
                        )
                    }

                    sceneState.allChipsScenes.forEachWithNeighbors { previousItem, item, nextItem ->
                        scene(
                            key = item.key.toSceneKey(),
                            userActions = userActions(previousItem, nextItem),
                            effectFactory = overscrollEffectFactory,
                        ) {
                            HeadlineItemScene(
                                item = item,
                                previousItem = previousItem,
                                nextItem = nextItem,
                                onItemClicked = viewModel::onItemClicked,
                                onItemLongClicked = viewModel::onItemLongClicked,
                                onDotClicked = { sceneState.animateOrSnapTo(it.key.toSceneKey()) },
                                iconViewStore = viewModel::iconView,
                                onNewBounds = onNewBounds,
                                currentBounds = { viewModel.uiBounds },
                                stlPositionInRoot = stlPositionInRoot,
                            )
                        }
                    }

                    sceneState.allBriefsScenes.forEach { item ->
                        scene(key = item.key.toSceneKey()) {
                            HeadlineBriefItemScene(
                                item = item,
                                onItemClicked = viewModel::onItemClicked,
                                iconViewStore = viewModel::iconView,
                                onNewBounds = onNewBounds,
                                currentBounds = { viewModel.uiBounds },
                                stlPositionInRoot = stlPositionInRoot,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ContentColorProvider(content: @Composable () -> Unit) {
    if (HeadlineContentColor.isEnabled) {
        AlwaysDarkTheme {
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.secondary,
                content,
            )
        }
    } else {
        CompositionLocalProvider(LocalContentColor provides Color.White, content)
    }
}

private inline fun <T> List<T>.forEachWithNeighbors(
    action: (previous: T?, current: T, next: T?) -> Unit
) {
    val size = this.size
    for (i in 0 until size) {
        val prev = if (i > 0) this[i - 1] else null
        val curr = this[i]
        val next = if (i < size - 1) this[i + 1] else null
        action(prev, curr, next)
    }
}

@Composable
private fun ContentScope.GoneScene(
    onNewBounds: (Rect) -> Unit,
    currentBounds: () -> Rect,
    stlPositionInRoot: Offset,
    modifier: Modifier = Modifier,
) {
    // Find the last item that is animated from/to the Gone scene, so that we can tag the dark
    // circle using that item pill key and get the shared transition animation.
    val lastGoneTransition = layoutState.currentTransitions.lastOrNull { it.isGoneTransition() }
    val otherContent =
        lastGoneTransition?.toContent?.takeIf { it != GoneScene } ?: lastGoneTransition?.fromContent
    val elementKey = otherContent?.let { it as SceneKey }?.toHeadlineItemKey()?.toPillElementKey()

    // Draw the largest possible circle that is centered and fits the max parent constraints.
    Box(modifier.sysuiResTag("headline_gone").fillMaxSize()) {
        // We wrap the shared element in a non-shared parent Box of size 0.dp to bypass
        // the shared element placement delay in SceneTransitionLayout, ensuring bounds
        // are reported on the very first frame of the transition
        TrackBounds(
            elementKey = elementKey,
            stlPositionInRoot = stlPositionInRoot,
            currentBounds = currentBounds,
            onNewBounds = onNewBounds,
            modifier = Modifier.align(Alignment.Center).size(0.dp),
        ) {
            Box(
                Modifier.thenIf(elementKey != null) { Modifier.element(elementKey!!) }
                    .size(0.dp)
                    .drawBehind { drawCircle(Color.Black) }
            )
        }
    }
}

@Composable
private fun ContentScope.HeadlineBriefItemScene(
    item: HeadlineItemViewModel,
    onItemClicked: (HeadlineItemViewModel, Expandable) -> Unit,
    iconViewStore: (key: String) -> ImageView?,
    onNewBounds: (Rect) -> Unit,
    currentBounds: () -> Rect,
    stlPositionInRoot: Offset,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.Center).padding(horizontal = DotIndicatorOffset)) {
            HeadlinePill(
                item = item,
                onItemClicked = onItemClicked,
                onNewBounds = onNewBounds,
                currentBounds = currentBounds,
                stlPositionInRoot = stlPositionInRoot,
            ) {
                HeadlineBriefPill(
                    startContent = {
                        HeadlineItemContents(
                            key = item.key.toStartContentElementKey(),
                            iconViewStore = iconViewStore,
                            contents = item.startContents,
                        )
                    },
                    endContent = {
                        HeadlineItemContents(
                            key = item.key.toEndContentElementKey(),
                            iconViewStore = iconViewStore,
                            contents = item.endContents,
                            isReversed = true,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun ContentScope.HeadlinePill(
    item: HeadlineItemViewModel,
    onItemClicked: (HeadlineItemViewModel, Expandable) -> Unit,
    onNewBounds: (Rect) -> Unit,
    currentBounds: () -> Rect,
    stlPositionInRoot: Offset,
    modifier: Modifier = Modifier,
    leftSpacingPx: Float = 0f,
    rightSpacingPx: Float = 0f,
    onItemLongClicked: ((HeadlineItemViewModel) -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val priority =
        resolveTransitionSourcePriority(
            currentScene = contentKey,
            targetScene = layoutState.transitionState.currentScene,
        )
    val isClickable = item.clickBehavior !is ClickBehavior.None
    val clickLabel = item.clickBehavior.customOnClickLabel?.let { stringResource(it) }

    TrackBounds(
        elementKey = item.key.toPillElementKey(),
        stlPositionInRoot = stlPositionInRoot,
        currentBounds = currentBounds,
        onNewBounds = onNewBounds,
        leftSpacingPx = leftSpacingPx,
        rightSpacingPx = rightSpacingPx,
        modifier = modifier,
    ) {
        Expandable(
            color = Color.Black,
            shape = RoundedCornerShape(percent = 50),
            modifier =
                Modifier.element(item.key.toPillElementKey())
                    .sysuiResTag(item.key.key.toString())
                    .combinedClickable(
                        enabled = isClickable,
                        onClickLabel = clickLabel,
                        onClick = { onItemClicked(item, item.expandable) },
                        onLongClick = { onItemLongClicked?.invoke(item) },
                    ),
            borderStroke = BorderStroke(OutlineWidth, MaterialTheme.colorScheme.outline),
            expandable = item.expandable,
            priority = priority,
            onClickLabel = clickLabel,
        ) {
            content()
        }
    }
}

@Composable
private fun ContentScope.HeadlineItemScene(
    item: HeadlineItemViewModel,
    previousItem: HeadlineItemViewModel?,
    nextItem: HeadlineItemViewModel?,
    onItemClicked: (HeadlineItemViewModel, Expandable) -> Unit,
    onItemLongClicked: (HeadlineItemViewModel) -> Unit,
    onDotClicked: (HeadlineItemViewModel) -> Unit,
    iconViewStore: (key: String) -> ImageView?,
    onNewBounds: (Rect) -> Unit,
    currentBounds: () -> Rect,
    stlPositionInRoot: Offset,
    modifier: Modifier = Modifier,
) {
    // STL won't have overscroll if there's only one scene available, so we add a scrollable
    // modifier to the chip to still get the effect
    val isOnlyScene = previousItem == null && nextItem == null
    val overscrollModifier =
        if (isOnlyScene) {
            Modifier.scrollable(
                state = rememberScrollableState { 0f },
                orientation = Orientation.Horizontal,
                overscrollEffect = horizontalOverscrollEffect,
            )
        } else {
            Modifier
        }

    Box(modifier.fillMaxSize().then(overscrollModifier).overscroll(horizontalOverscrollEffect)) {
        Box(
            modifier =
                Modifier.align(Alignment.Center)
                    .fillMaxHeight()
                    .padding(horizontal = DotIndicatorOffset)
        ) {
            // Dot indicator before the pill.
            DotIndicator(
                modifier = Modifier.align(Alignment.CenterStart).offset(-DotIndicatorOffset),
                item = previousItem,
                onClick = onDotClicked,
            )

            // Dot indicator after the pill.
            DotIndicator(
                modifier = Modifier.align(Alignment.CenterEnd).offset(DotIndicatorOffset),
                item = nextItem,
                onClick = onDotClicked,
            )

            val density = LocalDensity.current
            val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val dotSpacingPx = with(density) { DotIndicatorOffset.toPx() }

            val leftSpacingPx =
                if (isRtl) {
                    if (nextItem != null) dotSpacingPx else 0f
                } else {
                    if (previousItem != null) dotSpacingPx else 0f
                }

            val rightSpacingPx =
                if (isRtl) {
                    if (previousItem != null) dotSpacingPx else 0f
                } else {
                    if (nextItem != null) dotSpacingPx else 0f
                }

            // Pill.
            HeadlinePill(
                item = item,
                onItemClicked = onItemClicked,
                onNewBounds = onNewBounds,
                currentBounds = currentBounds,
                stlPositionInRoot = stlPositionInRoot,
                leftSpacingPx = leftSpacingPx,
                rightSpacingPx = rightSpacingPx,
                onItemLongClicked = onItemLongClicked,
                modifier = Modifier.widthIn(max = MaxHeadlineChipWidth).align(Alignment.Center),
            ) {
                HeadlinePillContentsLayout(
                    startContent = {
                        HeadlineItemContents(
                            key = item.key.toStartContentElementKey(),
                            iconViewStore = iconViewStore,
                            contents = item.startContents,
                        )
                    },
                    endContent = {
                        HeadlineItemContents(
                            key = item.key.toEndContentElementKey(),
                            iconViewStore = iconViewStore,
                            contents = item.endContents,
                            isReversed = true,
                        )
                    },
                )
            }
        }
    }
}

private fun userActions(
    previousItem: HeadlineItemViewModel?,
    nextItem: HeadlineItemViewModel?,
): Map<UserAction, UserActionResult> {
    if (previousItem == null && nextItem == null) {
        return emptyMap()
    }

    return buildMap {
        previousItem?.let { put(Swipe.End, UserActionResult(it.key.toSceneKey())) }
        nextItem?.let { put(Swipe.Start, UserActionResult(it.key.toSceneKey())) }
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun ContentScope.DotIndicator(
    item: HeadlineItemViewModel?,
    onClick: (HeadlineItemViewModel) -> Unit,
    modifier: Modifier = Modifier,
) {
    fun targetValue(isShown: Boolean) = if (isShown) 1f else 0f

    // Make sure that the indicator never instantly (dis)appears, even when the STL is idle. This
    // makes sure that the indicator nicely animates out when the live activity next to the current
    // one is removed.
    val isShown = item != null
    val alpha = remember { Animatable(targetValue(isShown)) }
    val scale = remember { Animatable(targetValue(isShown)) }
    val motionScheme = MaterialTheme.motionScheme
    LaunchedEffect(isShown) {
        val targetValue = targetValue(isShown)
        launch { alpha.animateTo(targetValue, motionScheme.defaultEffectsSpec()) }
        scale.animateTo(targetValue, motionScheme.defaultSpatialSpec())
    }

    val priority =
        resolveTransitionSourcePriority(
            currentScene = contentKey,
            targetScene = layoutState.transitionState.currentScene,
        )

    // This key is required so the same composable is not reused for dots associated to different
    // items, which would break the transition animations. This is because the same transition
    // source (the composable) can only be associated to at most one Expandable object (the
    // expandable parameter)
    key(item?.key) {
        Expandable(
            color = Color.Transparent,
            shape = CircleShape,
            modifier =
                modifier.thenIf(item != null) {
                    Modifier.element(item!!.key.toPillElementKey()).clickable { onClick(item) }
                },
            expandable = item?.expandable,
            priority = priority,
            onClick = null,
            defaultMinSize = false,
        ) {
            Box(
                modifier =
                    Modifier.size(DotIndicatorSize)
                        .graphicsLayer {
                            this.alpha = alpha.value
                            this.scaleX = scale.value
                            this.scaleY = scale.value
                        }
                        .border(OutlineWidth, MaterialTheme.colorScheme.outline, CircleShape)
                        .clip(CircleShape)
                        .background(color = Color.Black)
            )
        }
    }
}

@Composable
private fun HeadlinePillContentsLayout(
    startContent: @Composable () -> Unit,
    endContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(modifier = modifier, contents = listOf(startContent, endContent)) {
        measurables,
        constraints ->
        check(measurables.size == 2) { "The list passed to Layout.contents should have 2 contents" }
        check(measurables[0].size == 1) { "HeadlinePill.startContent should emit exactly one node" }
        check(measurables[1].size == 1) { "HeadlinePill.endContent should emit exactly one node" }
        check(constraints.hasBoundedWidth) { "HeadlinePill should have a maxWidth" }
        check(constraints.hasBoundedHeight) { "HeadlinePill should have a maxHeight" }

        val horizontalPadding = HeadlineHorizontalPadding.roundToPx()
        val centerSize = constraints.maxHeight
        val maxChildWidth =
            ((constraints.maxWidth - centerSize) / 2 - horizontalPadding).coerceAtLeast(0)
        val minChildWidth =
            (centerSize - DotIndicatorSize.roundToPx() / 2).coerceIn(0, maxChildWidth)
        val childConstraints =
            Constraints(minWidth = minChildWidth, maxWidth = maxChildWidth, maxHeight = centerSize)
        val startPlaceable = measurables[0][0].measure(childConstraints)
        val endPlaceable = measurables[1][0].measure(childConstraints)

        val width =
            centerSize + horizontalPadding * 2 + maxOf(startPlaceable.width, endPlaceable.width) * 2

        layout(width, centerSize) {
            startPlaceable.placeRelative(
                horizontalPadding,
                (centerSize - startPlaceable.height) / 2,
            )
            endPlaceable.placeRelative(
                width - endPlaceable.width - horizontalPadding,
                (centerSize - endPlaceable.height) / 2,
            )
        }
    }
}

@Composable
private fun HeadlineBriefPill(
    startContent: @Composable () -> Unit,
    endContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(modifier = modifier, contents = listOf(startContent, endContent)) {
        measurables,
        constraints ->
        check(measurables.size == 2) { "The list passed to Layout.contents should have 2 contents" }
        check(measurables[0].size == 1) { "HeadlinePill.startContent should emit exactly one node" }
        check(measurables[1].size == 1) { "HeadlinePill.endContent should emit exactly one node" }
        check(constraints.hasBoundedWidth) { "HeadlinePill should have a maxWidth" }
        check(constraints.hasBoundedHeight) { "HeadlinePill should have a maxHeight" }

        val horizontalPadding = HeadlineHorizontalPadding.roundToPx()
        val centerSize = constraints.maxHeight
        val maxChildWidth =
            ((constraints.maxWidth - centerSize) / 2 - horizontalPadding).coerceAtLeast(0)
        val minChildWidth =
            (centerSize - DotIndicatorSize.roundToPx() / 2).coerceIn(0, maxChildWidth)
        val childConstraints =
            Constraints(minWidth = minChildWidth, maxWidth = maxChildWidth, maxHeight = centerSize)
        val startPlaceable = measurables[0][0].measure(childConstraints)
        val endPlaceable = measurables[1][0].measure(childConstraints)

        val width = constraints.maxWidth

        layout(width, centerSize) {
            startPlaceable.placeRelative(
                horizontalPadding,
                (centerSize - startPlaceable.height) / 2,
            )
            // Start-align end placeable
            endPlaceable.placeRelative(
                width - endPlaceable.width - horizontalPadding,
                (centerSize - endPlaceable.height) / 2,
            )
        }
    }
}

@Composable
private fun ContentScope.HeadlineItemContents(
    key: ElementKey,
    contents: List<HeadlineItemContent>,
    iconViewStore: (key: String) -> ImageView?,
    modifier: Modifier = Modifier,
    isReversed: Boolean = false,
) {
    HeadlineItemContents(
        contents = contents,
        iconViewStore = iconViewStore,
        modifier = modifier.noResizeContentDuringTransitions(layoutState, isReversed).element(key),
        isReversed = isReversed,
    )
}

@Composable
fun HeadlineItemContents(
    contents: List<HeadlineItemContent>,
    iconViewStore: (key: String) -> ImageView?,
    modifier: Modifier = Modifier,
    isReversed: Boolean = false,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (isReversed) Arrangement.End else Arrangement.Start,
    ) {
        contents.forEachIndexed { i, content ->
            when (content) {
                is HeadlineItemContent.IconItem -> {
                    Icon(content.icon, Modifier.size(IconSize))
                }
                is HeadlineItemContent.ClippedIconItem -> {
                    val modifier =
                        Modifier.size(width = IconSize * 2, height = IconSize)
                            .clip(RoundedCornerShape(percent = 50))
                    val painter =
                        when (val icon = content.icon) {
                            is Icon.Loaded -> rememberDrawablePainter(icon.drawable)
                            is Icon.Resource -> painterResource(icon.resId)
                        }
                    Image(
                        painter = painter,
                        contentDescription = content.icon.contentDescription?.load(),
                        modifier = modifier,
                        contentScale = ContentScale.Crop,
                    )
                }
                is HeadlineItemContent.ImageViewItem -> {
                    StatusBarIcon(content.contentDescription.load()) {
                        iconViewStore(content.iconKey)
                    }
                }
                is HeadlineItemContent.TextBasedContent -> {
                    TextBasedHeadlineItem(
                        content = content,
                        isReversed = isReversed,
                        isFirst = i == 0,
                        isLast = i == contents.lastIndex,
                    )
                }

                is HeadlineItemContent.DrawableItem -> {
                    key(i) {
                        Image(
                            painter = rememberDrawablePainter(content.drawable),
                            contentDescription = content.contentDescription.load(),
                        )
                    }
                }

                is HeadlineItemContent.AnimatedIconItem -> {
                    AnimatedIcon(content)
                }
            }
        }
    }
}

@Composable
private fun TextBasedHeadlineItem(
    content: HeadlineItemContent.TextBasedContent,
    isReversed: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val locale: Locale? = LocalConfiguration.current.locales[0]

    when (content) {
        is HeadlineItemContent.TextBasedContent.TextItem -> {
            content.text.load()?.let {
                HeadlineText(
                    text = it,
                    isReversed = isReversed,
                    isFirst = isFirst,
                    isLast = isLast,
                    modifier = modifier,
                )
            }
        }
        is HeadlineItemContent.TextBasedContent.ShortTimeDelta -> {
            val timeRemainingState =
                rememberTimeRemainingState(
                    futureTimeMillis = content.time,
                    timeSource = content.timeSource,
                )
            timeRemainingState.timeRemainingData?.let {
                val text = formatTimeRemainingData(it)
                HeadlineText(
                    text = text,
                    isReversed = isReversed,
                    isFirst = isFirst,
                    isLast = isLast,
                    modifier = modifier.neverDecreaseWidth(density, locale, text.length),
                )
            }
        }
        is HeadlineItemContent.TextBasedContent.TimerItem -> {
            val timerState =
                rememberChronometerState(
                    chronometer = content.timer.value,
                    formatter = content.timer.format.toFormatter(),
                    timeSource = content.timer.timeSource,
                )
            timerState.currentTimeText?.let {
                HeadlineText(
                    text = it,
                    isReversed = isReversed,
                    isFirst = isFirst,
                    isLast = isLast,
                    modifier = modifier.neverDecreaseWidth(density, locale, it.length),
                )
            }
        }
    }
}

@Composable
private fun HeadlineText(
    text: String,
    isReversed: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    modifier: Modifier = Modifier,
) {
    // Ensure that there is a minimum spacing between a Text and its siblings.
    val textModifier =
        when {
            isReversed && !isLast -> modifier.padding(end = 4.dp)
            !isReversed && !isFirst -> modifier.padding(start = 4.dp)
            else -> modifier
        }
    val style = LocalTextStyle.current
    val textMeasurer = rememberTextMeasurer()
    Text(
        text = text,
        maxLines = 1,
        style = style,
        softWrap = false,
        modifier =
            textModifier.thenIf(isLast) {
                Modifier.fadeEdgeIfTextDoesNotFit(text, style, textMeasurer)
            },
    )
}

@Composable
private fun StatusBarIcon(
    contentDescription: String?,
    modifier: Modifier = Modifier,
    iconFactory: () -> ImageView?,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val iconSizePx = with(density) { IconSize.roundToPx() }
    val colorTintList = ColorStateList.valueOf(LocalContentColor.current.toArgb())
    AndroidView(
        modifier =
            modifier.semantics {
                if (contentDescription != null) {
                    this.contentDescription = contentDescription
                }
            },
        factory = { _ ->
            // Use a wrapper frame layout so that we still return a view even if the icon is null
            val wrapperFrameLayout = FrameLayout(context)

            val icon = iconFactory.invoke()
            if (icon != null) {
                icon.apply {
                    id = StatusBarIconViewId
                    layoutParams = ViewGroup.LayoutParams(iconSizePx, iconSizePx)
                }

                // If needed, remove the icon from its old parent (views can only be attached
                // to 1 parent at a time)
                (icon.parent as? ViewGroup)?.apply {
                    this.removeView(icon)
                    this.removeTransientView(icon)
                }
                wrapperFrameLayout.addView(icon)
            }

            wrapperFrameLayout
        },
        update = { frameLayout ->
            frameLayout.findViewById<ImageView>(StatusBarIconViewId)?.apply {
                this.imageTintList = colorTintList
            }
        },
    )
}

@Composable
private fun AnimatedIcon(content: HeadlineItemContent.AnimatedIconItem) {
    var state by remember { mutableStateOf(IconAnimationState.Idle) }
    val isPlaying = content.isPlaying

    val playingComposition by
        rememberLottieComposition(LottieCompositionSpec.RawRes(content.playingRes))
    val inComposition by rememberLottieComposition(LottieCompositionSpec.RawRes(content.inRes))
    val outComposition by rememberLottieComposition(LottieCompositionSpec.RawRes(content.outRes))

    LaunchedEffect(isPlaying) {
        when {
            isPlaying && state != IconAnimationState.Playing -> state = IconAnimationState.In
            !isPlaying && state != IconAnimationState.Idle -> state = IconAnimationState.Out
        }
    }

    when (state) {
        IconAnimationState.Playing -> {
            val progress by animateLottieCompositionAsState(playingComposition, iterations = 2)
            LottieAnimation(
                composition = playingComposition,
                progress = { progress },
                modifier = Modifier.size(IconSize),
            )
        }
        IconAnimationState.In -> {
            val animState = animateLottieCompositionAsState(inComposition, iterations = 1)
            LaunchedEffect(animState.isAtEnd) {
                if (animState.isAtEnd) {
                    state = IconAnimationState.Playing
                }
            }
            LottieAnimation(
                composition = inComposition,
                progress = { animState.progress },
                modifier = Modifier.size(IconSize),
            )
        }
        IconAnimationState.Out -> {
            val animState = animateLottieCompositionAsState(outComposition, iterations = 1)
            LaunchedEffect(animState.isAtEnd) {
                if (animState.isAtEnd) {
                    state = IconAnimationState.Idle
                }
            }
            LottieAnimation(
                composition = outComposition,
                progress = { animState.progress },
                modifier = Modifier.size(IconSize),
            )
        }
        IconAnimationState.Idle -> {
            Icon(
                icon = Icon.Resource(content.idleRes, contentDescription = null),
                modifier = Modifier.size(IconSize),
            )
        }
    }
}

@Composable
fun AlwaysDarkTheme(content: @Composable () -> Unit) {
    // Fallback to MaterialTheme for previews
    if (LocalInspectionMode.current) {
        MaterialTheme(colorScheme = darkColorScheme(), content = content)
    } else {
        PlatformTheme(isDarkTheme = true, content = content)
    }
}

/**
 * A modifier that ensures that the content inside the pill is not resized during transitions, to
 * avoid text and icons shrinking because the pill container is getting smaller. This is better both
 * visually and performance wise, as it avoid unnecessarily remeasuring and reflowing text.
 */
private fun Modifier.noResizeContentDuringTransitions(
    layoutState: SceneTransitionLayoutState,
    isReversed: Boolean,
): Modifier {
    return approachLayout(isMeasurementApproachInProgress = { layoutState.isTransitioning() }) {
        measurable,
        constraints ->
        if (isLookingAhead) {
            return@approachLayout measurable.measure(constraints).run {
                layout(width, height) { place(0, 0) }
            }
        }

        val placeable = measurable.measure(lookaheadConstraints)
        check(placeable.width == lookaheadSize.width) {
            "HeadlineItemContents.width != lookaheadWidth"
        }
        check(placeable.height == lookaheadSize.height) {
            "HeadlineItemContents.height != lookaheadHeight"
        }
        val size = constraints.constrain(lookaheadSize)
        layout(size.width, size.height) {
            if (isReversed) {
                placeable.placeRelative(
                    size.width - placeable.width,
                    (size.height - lookaheadSize.height) / 2,
                )
            } else {
                placeable.placeRelative(0, (size.height - lookaheadSize.height) / 2)
            }
        }
    }
}

/**
 * A layout that tracks the bounds of a specific element and reports them via [onNewBounds] when
 * this scene is the target scene OR the current idle scene.
 *
 * During transitions, if [elementKey] is provided, it uses Lookahead scope to query the target size
 * and offset of the element in the target scene immediately when the transition starts. These
 * target bounds are converted to root coordinates using [stlPositionInRoot] and reported in the
 * same frame.
 *
 * When idle, or if target bounds are not yet available, it falls back to reporting the actual
 * placed bounds via [onPlaced].
 *
 * @param elementKey The key of the element to track target bounds for.
 * @param stlPositionInRoot The position of the parent SceneTransitionLayout in the root.
 * @param onNewBounds Callback to report the tracked bounds in root coordinates.
 * @param modifier Modifier to apply to the layout container.
 * @param content The content to be laid out and tracked.
 */
@Composable
private fun ContentScope.TrackBounds(
    elementKey: ElementKey?,
    stlPositionInRoot: Offset,
    currentBounds: () -> Rect,
    onNewBounds: (Rect) -> Unit,
    modifier: Modifier = Modifier,
    leftSpacingPx: Float = 0f,
    rightSpacingPx: Float = 0f,
    content: @Composable BoxScope.() -> Unit,
) {
    val transition = layoutState.currentTransition
    val isPriorityState =
        remember(transition, contentKey) {
            derivedStateOf {
                if (transition != null) {
                    when (contentKey) {
                        transition.toContent -> transition.progress >= 0.5f
                        transition.fromContent -> transition.progress < 0.5f
                        else -> false
                    }
                } else {
                    layoutState.isIdle(contentKey)
                }
            }
        }
    val isPriority = isPriorityState.value

    // Use rememberUpdatedState to allow long-lived effects and callbacks to access the latest
    // values without restarting the effects or invalidating modifiers when they change.
    val latestOnNewBounds by rememberUpdatedState(onNewBounds)
    val latestIsPriority by rememberUpdatedState(isPriority)
    val latestLeftSpacing by rememberUpdatedState(leftSpacingPx)
    val latestRightSpacing by rememberUpdatedState(rightSpacingPx)
    val latestCurrentBounds by rememberUpdatedState(currentBounds)

    // Use Ref (plain mutable objects) to store bounds across recompositions without triggering
    // recomposition on write.
    val boundsRef = remember { Ref<Rect>() }

    val targetBounds =
        if (transition != null && elementKey != null) {
            val targetSize = elementKey.targetSize(contentKey)
            val targetOffset = elementKey.targetOffset(contentKey)
            if (targetSize != null && targetOffset != null) {
                val baseRect = Rect(stlPositionInRoot + targetOffset, targetSize.toSize())
                Rect(
                    left = baseRect.left - leftSpacingPx,
                    top = baseRect.top,
                    right = baseRect.right + rightSpacingPx,
                    bottom = baseRect.bottom,
                )
            } else {
                null
            }
        } else {
            null
        }

    if (latestIsPriority && targetBounds != null && targetBounds != latestCurrentBounds()) {
        SideEffect { latestOnNewBounds(targetBounds) }
    }

    LaunchedEffect(latestIsPriority, transition) {
        if (latestIsPriority && targetBounds == null) {
            boundsRef.value?.let {
                val adjusted =
                    Rect(
                        left = it.left - latestLeftSpacing,
                        top = it.top,
                        right = it.right + latestRightSpacing,
                        bottom = it.bottom,
                    )
                if (adjusted != latestCurrentBounds()) {
                    latestOnNewBounds(adjusted)
                }
            }
        }
    }

    Box(
        modifier.onPlaced { coordinates ->
            val baseRect = Rect(coordinates.positionInRoot(), coordinates.size.toSize())
            boundsRef.value = baseRect
            if (latestIsPriority && targetBounds == null) {
                val adjusted =
                    Rect(
                        left = baseRect.left - latestLeftSpacing,
                        top = baseRect.top,
                        right = baseRect.right + latestRightSpacing,
                        bottom = baseRect.bottom,
                    )
                if (adjusted != latestCurrentBounds()) {
                    latestOnNewBounds(adjusted)
                }
            }
        },
        content = content,
    )
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun rememberHeadlineOffsetOverscrollEffectFactory(
    animationSpec: AnimationSpec<Float> = MaterialTheme.motionScheme.slowSpatialSpec()
): OverscrollFactory {
    val density = LocalDensity.current
    val overscrollDistanceConverter =
        remember(density) {
            with(density) {
                TanhOverscrollDistanceConverter(
                    maxVisualDistance = OverscrollMaxDistance,
                    tilt = OVERSCROLL_TILT,
                )
            }
        }
    val animationScope = rememberCoroutineScope()
    return remember(animationScope, animationSpec, overscrollDistanceConverter) {
        OffsetOverscrollEffectFactory(animationScope, animationSpec, overscrollDistanceConverter)
    }
}

fun resolveTransitionSourcePriority(
    currentScene: ContentKey,
    targetScene: ContentKey,
): TransitionSource.Priority =
    if (currentScene == targetScene) {
        TransitionSource.Priority.HIGH
    } else {
        TransitionSource.Priority.LOW
    }

object HeadlineDefaults {
    val HeadlineHeight: Dp = 36.dp
    val MaxHeadlineChipWidth: Dp = 166.dp
    val MaxHeadlineCompactChipWidth: Dp = 124.dp
    val IconSize: Dp = 20.dp
    val DotIndicatorSize = 8.dp
    val DotIndicatorOffset = DotIndicatorSize * 1.5f
    val HeadlineHorizontalPadding: Dp = 8.dp
    val OutlineWidth: Dp = .5.dp
    val OverscrollMaxDistance: Dp = 4.dp
    const val OVERSCROLL_TILT: Float = 10f
    @IdRes val StatusBarIconViewId = View.generateViewId()
}

private enum class IconAnimationState {
    Playing,
    In,
    Out,
    Idle,
}
