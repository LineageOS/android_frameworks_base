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
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.approachLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import com.airbnb.lottie.compose.LottieConstants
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
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.gesture.effect.OffsetOverscrollEffectFactory
import com.android.compose.gesture.effect.TanhOverscrollDistanceConverter
import com.android.compose.modifiers.skipToLookaheadSize
import com.android.compose.modifiers.thenIf
import com.android.compose.theme.PlatformTheme
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.internal.jank.InteractionJankMonitor
import com.android.systemui.animation.Expandable
import com.android.systemui.animation.TransitionSource
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.common.ui.compose.load
import com.android.systemui.common.ui.compose.windowinsets.LocalDisplayCutout
import com.android.systemui.compose.modifiers.sysUiResTagContainer
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.headline.shared.HeadlineContentColor
import com.android.systemui.headline.ui.composable.HeadlineDefaults.CompactHeadlineHeight
import com.android.systemui.headline.ui.composable.HeadlineDefaults.CompactIconSize
import com.android.systemui.headline.ui.composable.HeadlineDefaults.DotIndicatorOffset
import com.android.systemui.headline.ui.composable.HeadlineDefaults.DotIndicatorSize
import com.android.systemui.headline.ui.composable.HeadlineDefaults.Grey30
import com.android.systemui.headline.ui.composable.HeadlineDefaults.HeadlineHeight
import com.android.systemui.headline.ui.composable.HeadlineDefaults.HeadlineHorizontalPadding
import com.android.systemui.headline.ui.composable.HeadlineDefaults.IconSize
import com.android.systemui.headline.ui.composable.HeadlineDefaults.MaxHeadlineChipWidth
import com.android.systemui.headline.ui.composable.HeadlineDefaults.OVERSCROLL_TILT
import com.android.systemui.headline.ui.composable.HeadlineDefaults.OutlineWidth
import com.android.systemui.headline.ui.composable.HeadlineDefaults.OverscrollMaxDistance
import com.android.systemui.headline.ui.composable.HeadlineDefaults.StatusBarIconViewId
import com.android.systemui.headline.ui.model.HeadlineIconBackgroundModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.IconBasedContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel.Companion.GoneScene
import com.android.systemui.headline.ui.viewmodel.toHeadlineItemKey
import com.android.systemui.res.R
import com.android.systemui.statusbar.chips.ui.compose.neverDecreaseWidth
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.ClickBehavior
import com.android.systemui.statusbar.chips.ui.viewmodel.formatTimeRemainingData
import com.android.systemui.statusbar.chips.ui.viewmodel.rememberChronometerState
import com.android.systemui.statusbar.chips.ui.viewmodel.rememberTimeRemainingState
import com.android.systemui.statusbar.chips.ui.viewmodel.toFormatter
import com.android.systemui.statusbar.ui.common.composable.StatusBarDimensions
import com.android.systemui.statusbar.ui.common.composable.alignWithCutout
import java.text.NumberFormat
import java.util.Locale
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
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
        ExtraBoldAwareTextStyleProvider {
            // Wrap SceneTransitionLayout in a full-width Box to make cutout alignment stable during
            // transitions. If we applied alignWithCutout directly to SceneTransitionLayout, it
            // would cause small horizontal jumps as the layout changes size during transitions.
            Box(
                modifier =
                    modifier
                        .sysUiResTagContainer()
                        .fillMaxWidth()
                        .headlineHeight(enforceMax = false)
                        .alignWithCutout(LocalDisplayCutout.current, minHeight = HeadlineHeight)
            ) {
                val overscrollEffectFactory = rememberHeadlineOffsetOverscrollEffectFactory()
                var stlBounds by remember { mutableStateOf(Rect.Zero) }

                val density = LocalDensity.current
                val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                val dotSpacingPx = with(density) { DotIndicatorOffset.toPx() }

                LaunchedEffect(viewModel, sceneState, isRtl, dotSpacingPx) {
                    snapshotFlow {
                            calculateUiBounds(
                                bounds = stlBounds,
                                activeSceneKey = sceneState.state.transitionState.activeSceneKey(),
                                allChipsScenes = sceneState.allChipsScenes,
                                isRtl = isRtl,
                                dotSpacingPx = dotSpacingPx,
                            )
                        }
                        .collect { viewModel.uiBounds = it }
                }

                val view = LocalView.current
                LaunchedEffect(sceneState.state, view) {
                    val jankMonitor = InteractionJankMonitor.getInstance()
                    var activeCuj: Int? = null
                    try {
                        snapshotFlow { sceneState.state.transitionState }
                            .collect { state ->
                                when (state) {
                                    is TransitionState.Transition -> {
                                        activeCuj?.let { jankMonitor.cancel(it) }
                                        val (cuj, tag) = state.resolveHeadlineCuj()
                                        jankMonitor.begin(view, cuj, tag)
                                        activeCuj = cuj
                                    }
                                    is TransitionState.Idle -> {
                                        activeCuj?.let { jankMonitor.end(it) }
                                        activeCuj = null
                                    }
                                }
                            }
                    } finally {
                        activeCuj?.let { jankMonitor.cancel(it) }
                    }
                }

                LaunchedEffect(sceneState) {
                    // When there is a privacy-sensitive chip, automatically scroll back to it
                    // after a timeout
                    snapshotFlow {
                            val currentScene = sceneState.state.transitionState.currentScene
                            val firstChip = sceneState.allChipsScenes.firstOrNull()
                            val isImportantForPrivacy = firstChip?.isImportantForPrivacy
                            val firstScene = firstChip?.key?.toSceneKey()
                            Triple(currentScene, firstScene, isImportantForPrivacy)
                        }
                        .collectLatest { (currentScene, firstScene, isImportantForPrivacy) ->
                            if (isImportantForPrivacy == true && currentScene != firstScene) {
                                delay(5.seconds)
                                sceneState.animateOrSnapTo(
                                    sceneState.allChipsScenes.firstOrNull()?.key?.toSceneKey()
                                )
                            }
                        }
                }
                data class TransitionInfo(
                    val fromIndex: Int,
                    val fromItem: HeadlineChipItemViewModel?,
                    val toIndex: Int,
                    val toItem: HeadlineChipItemViewModel?,
                )

                val transitionInfo: TransitionInfo by remember {
                    derivedStateOf {
                        fun ContentKey.asHeadlineItemKey() =
                            (this as? SceneKey)?.toHeadlineItemKey()?.takeIf {
                                it !== HeadlineItemKey.None
                            }
                        val (fromScene: HeadlineItemKey?, toScene: HeadlineItemKey?) =
                            when (val tState = sceneState.state.transitionState) {
                                is TransitionState.Transition -> {
                                    Pair(
                                        tState.fromContent.asHeadlineItemKey(),
                                        tState.toContent.asHeadlineItemKey(),
                                    )
                                }

                                else -> null to null
                            }
                        val (fromIndex: Int, fromItem: HeadlineChipItemViewModel?) =
                            fromScene?.let { fromKey ->
                                sceneState.allChipsScenes.withIndex().firstOrNull { (_, it) ->
                                    it.key == fromKey
                                }
                            } ?: IndexedValue(-1, null)
                        val (toIndex: Int, toItem: HeadlineChipItemViewModel?) =
                            toScene?.let { toScene ->
                                sceneState.allChipsScenes.withIndex().firstOrNull { (_, it) ->
                                    it.key == toScene
                                }
                            } ?: IndexedValue(-1, null)

                        TransitionInfo(fromIndex, fromItem, toIndex, toItem)
                    }
                }

                SceneTransitionLayout(
                    state = sceneState.state,
                    transitions = HeadlineTransitions,
                    modifier =
                        Modifier.align(Alignment.Center)
                            .fillMaxHeight()
                            .onPlaced { stlBounds = Rect(it.positionInRoot(), it.size.toSize()) }
                            .thenIf(
                                (sceneState.state.transitionState as? TransitionState.Transition)
                                    ?.isHunTransition() == true
                            ) {
                                // During HUN transitions the only animation is a fade. By skipping
                                // to the lookahead size we avoid the scale+translation animation
                                // which otherwise causes the HUN close animation to boomerang to
                                // the side.
                                Modifier.skipToLookaheadSize()
                            },
                    debugName = "Headline",
                ) {
                    scene(GoneScene) { GoneScene() }

                    sceneState.allChipsScenes.indices.forEach { i ->
                        val item = sceneState.allChipsScenes[i]
                        val (fromIndex, fromItem, toIndex, toItem) = transitionInfo
                        val previousItem: HeadlineChipItemViewModel? =
                            when {
                                toIndex == i && toIndex > fromIndex -> fromItem
                                toIndex > -1 && i > toIndex -> toItem
                                i > 0 -> sceneState.allChipsScenes[i - 1]
                                else -> null
                            }
                        val nextItem: HeadlineChipItemViewModel? =
                            when {
                                toIndex == i && toIndex < fromIndex -> fromItem
                                toIndex > -1 && i < toIndex -> toItem
                                i < sceneState.allChipsScenes.size - 1 ->
                                    sceneState.allChipsScenes[i + 1]
                                else -> null
                            }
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
                                cameraProtectionBounds = viewModel.cameraProtectionBounds,
                            )
                        }
                    }

                    sceneState.allBriefsScenes.forEach { item ->
                        scene(key = item.key.toSceneKey()) {
                            HeadlineBriefItemScene(
                                item = item,
                                onItemClicked = viewModel::onItemClicked,
                                iconViewStore = viewModel::iconView,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ExtraBoldAwareTextStyleProvider(content: @Composable () -> Unit) {
    val config = LocalConfiguration.current
    val isBoldTextEnabled by remember(config) { derivedStateOf { config.fontWeightAdjustment > 0 } }
    val fontWeight = if (isBoldTextEnabled) FontWeight.ExtraBold else FontWeight.Medium
    CompositionLocalProvider(
        LocalTextStyle provides
            MaterialTheme.typography.titleSmallEmphasized.copy(fontWeight = fontWeight),
        content,
    )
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

@Composable
private fun ContentScope.GoneScene(modifier: Modifier = Modifier) {
    // Find the last item that is animated from/to the Gone scene (unless it was a HUN animation),
    // so that we can tag the dark circle using that item pill key and get the shared transition
    // animation.
    val lastGoneTransition =
        layoutState.currentTransitions.lastOrNull { it.isGoneTransition() && !it.isHunTransition() }
    val otherContent =
        lastGoneTransition?.toContent?.takeIf { it != GoneScene } ?: lastGoneTransition?.fromContent
    val elementKey = otherContent?.let { it as SceneKey }?.toHeadlineItemKey()?.toPillElementKey()

    // Draw the largest possible circle that is centered and fits the max parent constraints.
    Box(modifier.sysuiResTag("headline_gone").fillMaxHeight()) {
        Box(
            Modifier.thenIf(elementKey != null) { Modifier.element(elementKey!!) }
                .size(0.dp)
                .align(Alignment.Center)
                .drawBehind { drawCircle(Color.Black) }
        )
    }
}

@Composable
private fun ContentScope.HeadlineBriefItemScene(
    item: HeadlineItemViewModel,
    onItemClicked: (HeadlineItemViewModel, Expandable) -> Unit,
    iconViewStore: (key: String) -> ImageView?,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.Center).padding(horizontal = DotIndicatorOffset)) {
            HeadlinePill(item = item, onItemClicked = onItemClicked) {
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
    modifier: Modifier = Modifier,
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
    val shape = RoundedCornerShape(percent = 50)
    Expandable(
        color = Color.Black,
        shape = shape,
        modifier =
            modifier
                .element(item.key.toPillElementKey())
                .sysuiResTag(item.key.key.toString())
                .clip(shape)
                .combinedClickable(
                    role = Role.Button,
                    enabled = isClickable,
                    onClickLabel = clickLabel,
                    onClick = { onItemClicked(item, item.expandable) },
                    onLongClick = { onItemLongClicked?.invoke(item) },
                )
                .semantics(mergeDescendants = true) {},
        borderStroke = BorderStroke(OutlineWidth, Grey30),
        expandable = item.expandable,
        priority = priority,
    ) {
        Box { content() }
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
    cameraProtectionBounds: android.graphics.Rect?,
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

    Box(modifier.fillMaxHeight().then(overscrollModifier).overscroll(horizontalOverscrollEffect)) {
        Box(
            modifier =
                Modifier.align(Alignment.Center)
                    .fillMaxHeight()
                    .padding(horizontal = DotIndicatorOffset)
        ) {
            // Dot indicator before the pill.
            AnimatableDotIndicator(
                modifier = Modifier.align(Alignment.CenterStart).offset(-DotIndicatorOffset),
                item = previousItem,
                onClick = onDotClicked,
                contentDescription = stringResource(R.string.headline_previous_content_description),
            )

            // Dot indicator after the pill.
            AnimatableDotIndicator(
                modifier = Modifier.align(Alignment.CenterEnd).offset(DotIndicatorOffset),
                item = nextItem,
                onClick = onDotClicked,
                contentDescription = stringResource(R.string.headline_next_content_description),
            )

            // Pill.
            HeadlinePill(
                item = item,
                onItemClicked = onItemClicked,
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
                    cameraProtectionBounds = cameraProtectionBounds,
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
private fun ContentScope.AnimatableDotIndicator(
    item: HeadlineItemViewModel?,
    onClick: (HeadlineItemViewModel) -> Unit,
    contentDescription: String,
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

    // ExpandableDotIndicator internally requires an instance of Expandable (the object) to pass to
    // Expandable (the composable). If the item is null, it needs a new empty instance each time.
    // This is costly, as the object internally creates snapshot state and could cause further
    // recomposition. Since itemless dots are not clickable anyway, they don't need to use
    // Expandable, so in that case the wrapper can be bypassed altogether.
    if (item != null) {
        ExpandableDotIndicator(
            item = item,
            alpha = alpha,
            scale = scale,
            onClick = onClick,
            contentDescription = contentDescription,
            modifier = modifier,
        )
    } else {
        DotIndicator(alpha = alpha, scale = scale, modifier = modifier)
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun ContentScope.ExpandableDotIndicator(
    item: HeadlineItemViewModel,
    alpha: Animatable<Float, AnimationVector1D>,
    scale: Animatable<Float, AnimationVector1D>,
    onClick: (HeadlineItemViewModel) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val priority =
        resolveTransitionSourcePriority(
            currentScene = contentKey,
            targetScene = layoutState.transitionState.currentScene,
        )

    // This key is required so the same composable is not reused for dots associated to different
    // items, which would break the transition animations. This is because the same transition
    // source (the composable) can only be associated to at most one Expandable object (the
    // expandable parameter)
    key(item.key) {
        Expandable(
            color = Color.Transparent,
            shape = CircleShape,
            modifier =
                modifier
                    .element(item.key.toPillElementKey())
                    .clickable { onClick(item) }
                    .semantics { this.contentDescription = contentDescription },
            expandable = item.expandable,
            priority = priority,
            onClick = null,
            defaultMinSize = false,
        ) {
            DotIndicator(alpha, scale)
        }
    }
}

@Composable
private fun DotIndicator(
    alpha: Animatable<Float, AnimationVector1D>,
    scale: Animatable<Float, AnimationVector1D>,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(DotIndicatorSize)
            .graphicsLayer {
                this.alpha = alpha.value
                this.scaleX = scale.value
                this.scaleY = scale.value
            }
            .border(OutlineWidth, Grey30, CircleShape)
            .clip(CircleShape)
            .background(color = Color.Black)
    )
}

@Composable
private fun HeadlinePillContentsLayout(
    startContent: @Composable () -> Unit,
    endContent: @Composable () -> Unit,
    cameraProtectionBounds: android.graphics.Rect? = null,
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
        val centerPadding =
            if (cameraProtectionBounds != null && !cameraProtectionBounds.isEmpty) {
                ((cameraProtectionBounds.width() - constraints.maxHeight) / 2).coerceAtLeast(0)
            } else if (cameraProtectionBounds != null) {
                2.dp.roundToPx()
            } else {
                0
            }
        val centerSize = constraints.maxHeight + centerPadding * 2
        val maxChildWidth =
            ((constraints.maxWidth - centerSize) / 2 - horizontalPadding).coerceAtLeast(0)
        val minChildWidth =
            (constraints.maxHeight - DotIndicatorSize.roundToPx() / 2).coerceIn(0, maxChildWidth)
        val childConstraints =
            Constraints(
                minWidth = minChildWidth,
                maxWidth = maxChildWidth,
                maxHeight = constraints.maxHeight,
            )
        val startPlaceable = measurables[0][0].measure(childConstraints)
        val endPlaceable = measurables[1][0].measure(childConstraints)

        val width =
            centerSize + horizontalPadding * 2 + maxOf(startPlaceable.width, endPlaceable.width) * 2

        layout(width, constraints.maxHeight) {
            startPlaceable.placeRelative(
                horizontalPadding,
                (constraints.maxHeight - startPlaceable.height) / 2,
            )
            endPlaceable.placeRelative(
                width - endPlaceable.width - horizontalPadding,
                (constraints.maxHeight - endPlaceable.height) / 2,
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
                is HeadlineItemContent.Spacer -> {
                    Spacer(modifier = Modifier.size(8.dp))
                }
                is IconBasedContent -> {
                    IconBasedContent(i, content, iconViewStore)
                }
                is HeadlineItemContent.TextBasedContent -> {
                    TextBasedHeadlineItem(
                        content = content,
                        isReversed = isReversed,
                        isFirst = i == 0,
                        isLast = i == contents.lastIndex,
                    )
                }
            }
        }
    }
}

@Composable
private fun IconBasedContent(
    index: Int,
    content: IconBasedContent,
    iconViewStore: (key: String) -> ImageView?,
    modifier: Modifier = Modifier,
) {
    IconBackground(model = content.iconBackgroundModel, modifier = modifier) { iconSize ->
        when (content) {
            is IconBasedContent.IconItem -> {
                Icon(content.icon, Modifier.size(iconSize))
            }
            is IconBasedContent.ClippedIconItem -> {
                val modifier =
                    Modifier.size(width = iconSize * 2, height = iconSize)
                        .clip(RoundedCornerShape(percent = 50))
                Crossfade(targetState = content.icon, modifier = Modifier) { icon ->
                    val painter =
                        when (icon) {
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
            }
            is IconBasedContent.ImageViewItem -> {
                val contentDescription = content.contentDescription.load()
                Box(
                    Modifier.clearAndSetSemantics {
                        // Merging semantics does not work across AndroidView, so adding the
                        // content description to a parent box as a workaround
                        if (contentDescription != null) {
                            this.contentDescription = contentDescription
                        }
                    }
                ) {
                    StatusBarIcon(iconSize = iconSize) { iconViewStore(content.iconKey) }
                }
            }
            is IconBasedContent.AnimatedIconItem -> {
                AnimatedIcon(content, Modifier.size(iconSize))
            }
            is IconBasedContent.DrawableItem -> {
                key(index) {
                    Image(
                        painter = rememberDrawablePainter(content.drawable),
                        contentDescription = content.contentDescription.load(),
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
        }
    }
}

@Composable
private fun IconBackground(
    model: HeadlineIconBackgroundModel,
    modifier: Modifier = Modifier,
    content: @Composable (iconSize: Dp) -> Unit,
) {
    val color = model.color(LocalContext.current)?.let { Color(it) }
    if (color != null) {
        Box(
            modifier = modifier.size(IconSize).background(color, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            content(CompactIconSize)
        }
    } else {
        content(IconSize)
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
        is HeadlineItemContent.TextBasedContent.CountdownItem -> {
            val text = NumberFormat.getIntegerInstance().format(content.secondsUntilStarted)
            HeadlineText(
                text = text,
                isReversed = isReversed,
                isFirst = isFirst,
                isLast = isLast,
                modifier = modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            )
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
    modifier: Modifier = Modifier,
    iconSize: Dp = IconSize,
    iconFactory: () -> ImageView?,
) {
    val context = LocalContext.current
    val contentColor = LocalContentColor.current
    val colorTintList = remember(contentColor) { ColorStateList.valueOf(contentColor.toArgb()) }
    AndroidView(
        modifier = modifier.size(iconSize),
        factory = { _ ->
            // Use a wrapper frame layout so that we still return a view even if the icon is null
            val wrapperFrameLayout = FrameLayout(context)

            val icon = iconFactory.invoke()
            if (icon != null) {
                icon.apply {
                    id = StatusBarIconViewId
                    layoutParams =
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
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
private fun AnimatedIcon(
    content: IconBasedContent.AnimatedIconItem,
    modifier: Modifier = Modifier,
) {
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
            val progress by
                animateLottieCompositionAsState(
                    playingComposition,
                    iterations = LottieConstants.IterateForever,
                )
            LottieAnimation(
                composition = playingComposition,
                progress = { progress },
                modifier = modifier,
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
                modifier = modifier,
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
                modifier = modifier,
            )
        }
        IconAnimationState.Idle -> {
            Icon(
                icon = Icon.Resource(content.idleRes, contentDescription = null),
                modifier = modifier,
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

private fun TransitionState.activeSceneKey(): SceneKey {
    return when (this) {
        is TransitionState.Transition.ChangeScene -> {
            if (progress < 0.5f) this.fromScene else this.toScene
        }
        else -> {
            currentScene
        }
    }
}

private fun calculateUiBounds(
    bounds: Rect,
    activeSceneKey: SceneKey,
    allChipsScenes: List<HeadlineChipItemViewModel>,
    isRtl: Boolean,
    dotSpacingPx: Float,
): Rect {
    if (bounds.width == 0f) {
        return Rect.Zero
    }

    val key = activeSceneKey.toHeadlineItemKey()
    return if (key is HeadlineItemKey.HeadlineChipItemKey) {
        val index = allChipsScenes.indexOfFirst { it.key == key }
        val hasPrevious = index > 0
        val hasNext = index != -1 && index < allChipsScenes.lastIndex

        // Adjust left/right bounds based on dots visibility
        val leftAdjustment =
            if (isRtl) {
                if (hasNext) 0f else dotSpacingPx
            } else {
                if (hasPrevious) 0f else dotSpacingPx
            }

        val rightAdjustment =
            if (isRtl) {
                if (hasPrevious) 0f else -dotSpacingPx
            } else {
                if (hasNext) 0f else -dotSpacingPx
            }

        Rect(
            left = bounds.left + leftAdjustment,
            top = bounds.top,
            right = bounds.right + rightAdjustment,
            bottom = bounds.bottom,
        )
    } else {
        bounds
    }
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

/**
 * A modifier that adjusts the constraints to use a compact height if the available space is
 * constrained.
 *
 * @param enforceMax If true, it will also restrict the height to [HeadlineHeight] when there is
 *   enough space. This is useful for components that don't have other height-enforcing modifiers
 *   (like [ExpandedHeadline]). If false, it will allow the height to grow beyond [HeadlineHeight]
 *   if constraints allow (useful when combined with [alignWithCutout] which can expand for cutout).
 */
fun Modifier.headlineHeight(enforceMax: Boolean = true): Modifier {
    return layout { measurable, constraints ->
        val headlineHeightPx = HeadlineHeight.roundToPx()
        val targetConstraints =
            if (constraints.maxHeight < headlineHeightPx) {
                val compactHeightPx =
                    CompactHeadlineHeight.roundToPx().coerceAtMost(constraints.maxHeight)
                constraints.copy(
                    minHeight = minOf(constraints.minHeight, compactHeightPx),
                    maxHeight = compactHeightPx,
                )
            } else if (enforceMax) {
                constraints.copy(
                    minHeight = minOf(constraints.minHeight, headlineHeightPx),
                    maxHeight = headlineHeightPx,
                )
            } else {
                constraints
            }
        val placeable = measurable.measure(targetConstraints)
        layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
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
    val HeadlineHeight: Dp = StatusBarDimensions.ChipHeight
    val CompactHeadlineHeight: Dp = 24.dp
    val MaxHeadlineChipWidth: Dp = 166.dp
    val MaxHeadlineCompactChipWidth: Dp = 124.dp
    val CompactIconSize: Dp = 16.dp
    val IconSize: Dp = 20.dp
    val DotIndicatorSize = 8.dp
    val DotIndicatorOffset = DotIndicatorSize * 1.5f
    val HeadlineHorizontalPadding: Dp = 8.dp
    val OutlineWidth: Dp = .4.dp
    val OverscrollMaxDistance: Dp = 4.dp
    val Grey30 = Color(0xFF474747)
    const val OVERSCROLL_TILT: Float = 10f
    @IdRes val StatusBarIconViewId = View.generateViewId()
}

private enum class IconAnimationState {
    Playing,
    In,
    Out,
    Idle,
}
