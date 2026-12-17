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
 */

package com.android.systemui.shade.ui.composable

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.fastCoerceAtLeast
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.LowestZIndexContentPicker
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.compose.animation.scene.animateContentDpAsState
import com.android.compose.animation.scene.animateContentFloatAsState
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.rememberMutableSceneTransitionLayoutState
import com.android.compose.animation.scene.transitions
import com.android.compose.gesture.DynamicFlingSpringFlag
import com.android.compose.gesture.effect.ContentOverscrollEffectOptions
import com.android.compose.gesture.effect.OffsetOverscrollEffect
import com.android.compose.gesture.effect.rememberOffsetOverscrollEffect
import com.android.compose.gesture.gesturesDisabled
import com.android.compose.lifecycle.DisposableEffectWithLifecycle
import com.android.compose.lifecycle.LaunchedEffectWithLifecycle
import com.android.compose.modifiers.animateContentSizeNoClip
import com.android.compose.modifiers.height
import com.android.compose.modifiers.noOpScrollable
import com.android.compose.modifiers.onUnplaced
import com.android.compose.modifiers.padding
import com.android.compose.modifiers.thenIf
import com.android.compose.ui.graphics.ContainerState
import com.android.compose.ui.graphics.container
import com.android.compose.ui.graphics.drawInContainer
import com.android.internal.jank.InteractionJankMonitor
import com.android.systemui.Flags
import com.android.systemui.Flags.enableShortContentOverscrollUnconditionally
import com.android.systemui.blur.ui.composable.blur
import com.android.systemui.brightness.ui.compose.BrightnessSliderContainer
import com.android.systemui.brightness.ui.compose.ContainerColors
import com.android.systemui.common.ui.composable.motionDriverOnCoordinates
import com.android.systemui.common.ui.compose.windowinsets.CutoutLocation
import com.android.systemui.common.ui.compose.windowinsets.LocalDisplayCutout
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.media.remedia.ui.compose.Media
import com.android.systemui.media.remedia.ui.compose.MediaPresentationStyle
import com.android.systemui.notifications.intelligence.rules.shared.NotificationRulesUi
import com.android.systemui.notifications.intelligence.rules.ui.viewmodel.NotificationRulesParentViewModel
import com.android.systemui.notifications.ui.composable.AnimatedEmptyNotificationShade
import com.android.systemui.notifications.ui.composable.HeadsUpPlaceholder
import com.android.systemui.notifications.ui.composable.NestedScrollingNotificationPanel
import com.android.systemui.notifications.ui.composable.NotificationRulesEntryPoint
import com.android.systemui.notifications.ui.composable.Notifications
import com.android.systemui.notifications.ui.composable.ScrollingNotificationPanel
import com.android.systemui.notifications.ui.composable.StackPlaceholder
import com.android.systemui.notifications.ui.composable.rawYSpaceInWindow
import com.android.systemui.notifications.ui.modifier.drawPunchHole
import com.android.systemui.qs.composefragment.ui.GridAnchor
import com.android.systemui.qs.footer.ui.compose.FooterActionsWithAnimatedVisibility
import com.android.systemui.qs.panels.shared.flags.QsLayoutMode
import com.android.systemui.qs.panels.shared.model.QsShadeComponent
import com.android.systemui.qs.panels.shared.model.QsShadeComponentOrdering
import com.android.systemui.qs.panels.ui.compose.EditMode
import com.android.systemui.qs.panels.ui.compose.QuickQuickSettings
import com.android.systemui.qs.panels.ui.viewmodel.QsShadeComponentsViewModel
import com.android.systemui.qs.shared.ui.QuickSettings
import com.android.systemui.qs.shared.ui.QuickSettings.Elements.SplitShadeQuickSettings
import com.android.systemui.qs.ui.composable.QuickSettingsContent
import com.android.systemui.qs.ui.composable.QuickSettingsShade
import com.android.systemui.qs.ui.composable.QuickSettingsShade.systemGestureExclusionInShade
import com.android.systemui.qs.ui.composable.TileRevealFlag
import com.android.systemui.res.R
import com.android.systemui.scene.session.ui.composable.SaveableSession
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.ui.composable.Scene
import com.android.systemui.scene.ui.composable.ShadeDimens
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.shade.ui.composable.ShadeScene.Companion.SplitShadeInternalScenes.Edit
import com.android.systemui.shade.ui.composable.ShadeScene.Companion.SplitShadeInternalScenes.QS
import com.android.systemui.shade.ui.composable.ShadeScene.Companion.SplitShadeInternalScenes.transitions
import com.android.systemui.shade.ui.viewmodel.ShadeHeaderViewModel
import com.android.systemui.shade.ui.viewmodel.ShadeSceneContentViewModel
import com.android.systemui.shade.ui.viewmodel.ShadeUserActionsViewModel
import com.android.systemui.statusbar.notification.shared.EmptyShadeInCompose
import com.android.systemui.statusbar.notification.stack.ui.view.NotificationScrollView
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationsPlaceholderViewModel
import dagger.Lazy
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow

object Shade {
    object Elements {
        val ShadeHeader = ElementKey("ShadeHeader")
        val BackgroundScrim =
            ElementKey("ShadeBackgroundScrim", contentPicker = LowestZIndexContentPicker)
    }
}

/** The shade scene shows scrolling list of notifications and some of the quick setting tiles. */
@SysUISingleton
class ShadeScene
@Inject
constructor(
    private val shadeSession: SaveableSession,
    private val notificationStackScrollView: Lazy<NotificationScrollView>,
    private val actionsViewModelFactory: ShadeUserActionsViewModel.Factory,
    private val contentViewModelFactory: ShadeSceneContentViewModel.Factory,
    private val notificationsPlaceholderViewModelFactory: NotificationsPlaceholderViewModel.Factory,
    private val notificationRulesParentViewModelFactory: NotificationRulesParentViewModel.Factory,
    private val jankMonitor: InteractionJankMonitor,
) : ExclusiveActivatable(), Scene {

    override val key = Scenes.Shade

    private val actionsViewModel: ShadeUserActionsViewModel by lazy {
        actionsViewModelFactory.create()
    }

    override suspend fun onActivated() {
        actionsViewModel.activate()
    }

    override val userActions: Flow<Map<UserAction, UserActionResult>> = actionsViewModel.actions
    override val userActionsInitialized = actionsViewModel.actionsInitialized

    override val alwaysCompose: Boolean = true

    @Composable
    override fun ContentScope.Content(modifier: Modifier) {
        val viewModel =
            rememberViewModel("ShadeScene-viewModel") { contentViewModelFactory.create() }
        val headerViewModel =
            rememberViewModel("ShadeScene-headerViewModel") {
                viewModel.shadeHeaderViewModelFactory.create()
            }
        val notificationsPlaceholderViewModel =
            rememberViewModel("ShadeScene-notifPlaceholderViewModel") {
                notificationsPlaceholderViewModelFactory.create(Scenes.Shade)
            }
        val notificationRulesParentViewModel =
            if (NotificationRulesUi.isEnabled) {
                rememberViewModel("ShadeScene-notifRulesParentViewModel") {
                    notificationRulesParentViewModelFactory.create()
                }
            } else {
                null
            }

        val targetBlur by
            remember(layoutState) {
                derivedStateOf { viewModel.calculateBlur(layoutState.transitionState) }
            }
        val animatedBlurRadiusPxState: Float by
            animateFloatAsState(targetValue = targetBlur, label = "Shade-blurRadius")
        ShadeScene(
            notificationStackScrollView.get(),
            viewModel = viewModel,
            headerViewModel = headerViewModel,
            notificationsPlaceholderViewModel = notificationsPlaceholderViewModel,
            notificationRulesParentViewModel = notificationRulesParentViewModel,
            jankMonitor = jankMonitor,
            modifier = modifier.blur("shade-Scene") { animatedBlurRadiusPxState },
            shadeSession = shadeSession,
        )
    }

    companion object {
        object SplitShadeInternalScenes {
            val QS = SceneKey("QuickSettingsMainPanel")
            val Edit = SceneKey("QuickSettingsEditPanel")

            private const val EDIT_MODE_TIME_MILLIS = 500

            val transitions = transitions {
                from(QS, Edit) {
                    spec = tween(durationMillis = EDIT_MODE_TIME_MILLIS)
                    fractionRange(start = 0.5f) { fade(Edit.rootElementKey) }
                    fractionRange(end = 0.5f) { fade(QS.rootElementKey) }
                }
            }
        }
    }
}

@Composable
private fun ContentScope.ShadeScene(
    notificationStackScrollView: NotificationScrollView,
    viewModel: ShadeSceneContentViewModel,
    headerViewModel: ShadeHeaderViewModel,
    notificationsPlaceholderViewModel: NotificationsPlaceholderViewModel,
    notificationRulesParentViewModel: NotificationRulesParentViewModel?,
    jankMonitor: InteractionJankMonitor,
    modifier: Modifier = Modifier,
    shadeSession: SaveableSession,
) {
    if (viewModel.shadeMode is ShadeMode.Split) {
        SplitShade(
            tag = "ShadeScene",
            notificationStackScrollView = notificationStackScrollView,
            viewModel = viewModel,
            headerViewModel = headerViewModel,
            notificationsPlaceholderViewModel = notificationsPlaceholderViewModel,
            notificationRulesParentViewModel = notificationRulesParentViewModel,
            modifier = modifier,
            shadeSession = shadeSession,
            jankMonitor = jankMonitor,
        )
    } else {
        // Compose SingleShade even if we're in Dual shade mode; the view-model will take care of
        // switching scenes.
        SingleShade(
            tag = "ShadeScene",
            notificationStackScrollView = notificationStackScrollView,
            viewModel = viewModel,
            headerViewModel = headerViewModel,
            notificationsPlaceholderViewModel = notificationsPlaceholderViewModel,
            notificationRulesParentViewModel = notificationRulesParentViewModel,
            modifier = modifier,
            shadeSession = shadeSession,
            jankMonitor = jankMonitor,
        )
    }
}

@Composable
private fun ContentScope.SingleShade(
    tag: String,
    notificationStackScrollView: NotificationScrollView,
    viewModel: ShadeSceneContentViewModel,
    headerViewModel: ShadeHeaderViewModel,
    notificationsPlaceholderViewModel: NotificationsPlaceholderViewModel,
    notificationRulesParentViewModel: NotificationRulesParentViewModel?,
    jankMonitor: InteractionJankMonitor,
    modifier: Modifier = Modifier,
    shadeSession: SaveableSession,
) {
    val cutoutLocation = LocalDisplayCutout.current().location
    val cutoutInsets = WindowInsets.displayCutout

    if (!TileRevealFlag.isEnabledInSingleShade) {
        val tileSquishiness by
            animateContentFloatAsState(
                value = 1f,
                key = QuickSettings.SharedValues.TilesSquishiness,
                canOverflow = false,
            )
        LaunchedEffectWithLifecycle(Unit) {
            snapshotFlow { tileSquishiness }.collect { viewModel.setTileSquishiness(it) }
        }
    }

    LaunchedEffectWithLifecycle(Unit) { viewModel.detectShadeModeChanges() }

    val mediaInRow = viewModel.showMediaInRow

    // Create the QsShadeComponentsViewModel only if layout mode is enabled
    val shadeComponentsViewModel: QsShadeComponentsViewModel? =
        if (QsLayoutMode.isEnabled) {
            rememberViewModel("SingleShade") {
                viewModel.shadeComponentsViewModelFactory.create(isDualShade = false)
            }
        } else {
            null
        }

    val shadeDimensions = if (Flags.unifiedShadeDimensions()) ShadeDimens.Notifications else null
    val (startMargin, endMargin) =
        if (shadeDimensions != null) {
            with(shadeDimensions.margins) {
                val layoutDirection = LocalLayoutDirection.current
                calculateStartPadding(layoutDirection) to calculateEndPadding(layoutDirection)
            }
        } else {
            val marginHorizontal = dimensionResource(R.dimen.notification_panel_margin_horizontal)
            marginHorizontal to marginHorizontal
        }
    val density = LocalDensity.current
    val paddingTop =
        shadeDimensions?.contentPaddingTop
            ?: dimensionResource(id = R.dimen.notification_side_paddings_single)
    val paddingTopPx: Density.() -> Int = { paddingTop.roundToPx() }
    val systemBarsWindowInsets = WindowInsets.systemBars
    val paddingBottomPx: Density.() -> Int =
        if (shadeDimensions != null) {
            { shadeDimensions.contentPaddingBottom.roundToPx() }
        } else {
            { systemBarsWindowInsets.getBottom(this) }
        }

    val targetScrimCornerRadius = dimensionResource(R.dimen.notification_scrim_corner_radius)
    val animatedScrimCornerRadius by
        animateContentDpAsState(
            value = targetScrimCornerRadius,
            key = Notifications.SharedValues.NotificationScrimCornerRadius,
            canOverflow = false,
        )

    val shadeContainerState = remember { ContainerState() }

    Box(modifier.container(shadeContainerState)) {
        val scrollState =
            shadeSession.rememberSaveableSession(
                saver = ScrollState.Saver,
                key = "NestedScrollState",
            ) {
                ScrollState(initial = 0)
            }
        val scrollingContentOverscrollEffect =
            if (enableShortContentOverscrollUnconditionally()) null
            else rememberOffsetOverscrollEffect()

        val shortContentOverscrollEffectOptions =
            if (enableShortContentOverscrollUnconditionally()) {
                ContentOverscrollEffectOptions(alwaysConsumeFullFling = true)
            } else {
                ContentOverscrollEffectOptions.Defaults
            }
        val shortContentOverscrollEffect =
            rememberOffsetOverscrollEffect(options = shortContentOverscrollEffectOptions)

        // This lambda is automatically remembered by the compiler, staying stable and preventing
        // unnecessary recompositions while still reacting to overscroll changes.
        val visualOffsetProvider: Density.() -> Int =
            if (DynamicFlingSpringFlag.isEnabled) {
                {
                    val scrollEffectValue =
                        scrollingContentOverscrollEffect?.visualDistance?.value ?: 0f
                    val shortEffectValue = shortContentOverscrollEffect.visualDistance.value
                    val sceneOffsetValue =
                        (((verticalOverscrollEffect as? OffsetOverscrollEffect)
                            ?.visualDistance
                            ?.value) ?: 0f)

                    (scrollEffectValue + shortEffectValue + sceneOffsetValue).toInt()
                }
            } else {
                {
                    val totalOverscroll =
                        (scrollingContentOverscrollEffect?.rawDistance?.value ?: 0f) +
                            shortContentOverscrollEffect.rawDistance.value +
                            (((verticalOverscrollEffect as? OffsetOverscrollEffect)
                                ?.rawDistance
                                ?.value) ?: 0f)

                    OffsetOverscrollEffect.computeOffset(density = this, totalOverscroll)
                }
            }

        ShadePanelScrim(viewModel.isTransparencyEnabled)
        SingleShadeNestedScrollLayout(
            shadeSession = shadeSession,
            viewModel = notificationsPlaceholderViewModel,
            contentScrollState = scrollState,
            jankMonitor = jankMonitor,
            statusBarHeader = {
                CollapsedShadeHeader(
                    viewModel = headerViewModel,
                    isSplitShade = false,
                    modifier = Modifier.element(Shade.Elements.ShadeHeader),
                )
            },
            mediaAndQqsHeader = {
                val qqsLayoutPaddingBottom = 16.dp
                val qqsHorizontalMargin =
                    startMargin + dimensionResource(id = R.dimen.qs_horizontal_margin)
                val drawMediaInContainer by
                    remember(layoutState, notificationsPlaceholderViewModel) {
                        derivedStateOf {
                            val isTransitioning =
                                layoutState.isTransitioning(from = Scenes.Gone, to = Scenes.Shade)
                            val isMediaHunActive =
                                StatusBarHeadline.isEnabled &&
                                    notificationsPlaceholderViewModel.headsUpMediaAlertViewModel !=
                                        null
                            isTransitioning && isMediaHunActive
                        }
                    }
                val qqsViewModel =
                    rememberViewModel(traceName = "shade_scene_qqs") {
                        viewModel.quickQuickSettingsViewModel.create()
                    }
                MediaAndQqsLayout(
                    modifier =
                        Modifier.element(QuickSettings.Elements.QuickQuickSettingsAndMedia)
                            .offset {
                                // Centering offset when the shade is being dragged down.
                                val down = visualOffsetProvider().fastCoerceAtLeast(0)
                                IntOffset(x = 0, y = down / 2)
                            }
                            .padding(bottom = qqsLayoutPaddingBottom)
                            .padding(horizontal = qqsHorizontalMargin),
                    tiles =
                        @Composable {
                            // Because the ShadeScene is always composed, we need to manually tell
                            // the tiles when they're actually visible and should be listening, just
                            // like in the [QuickSettingsContent] Composable.
                            var listening by remember { mutableStateOf(false) }
                            LifecycleStartEffect(Unit) {
                                listening = true

                                onStopOrDispose { listening = false }
                            }
                            Box(
                                Modifier.drawPunchHole {
                                        notificationsPlaceholderViewModel.singleShadeRoundedRect(
                                            with(density) { animatedScrimCornerRadius.toPx() }
                                        )
                                    }
                                    // This no-op scrollable is added here for an odd reason. It's
                                    // here plainly to "mark" this compose node as a "scrollable
                                    // container" such that child elements within its subtree delay
                                    // the appearance of their pressed visual indication. This is
                                    // the background highlight and/or "ripple" effect that shows up
                                    // when certain elements like buttons or QS tiles are pressed
                                    // on. The delay is just long enough to make sure that the user
                                    // has enough time to drag down on the shade scene but not so
                                    // long that it makes the pressed elements feel unresponsive.
                                    .noOpScrollable(orientation = Orientation.Vertical)
                            ) {
                                if (viewModel.isQsEnabled) {
                                    val enableRevealEffect = TileRevealFlag.isEnabledInSingleShade
                                    val revealModifier =
                                        if (enableRevealEffect) {
                                            val marginBottom =
                                                with(LocalDensity.current) {
                                                    QuickSettingsShade.Dimensions.VerticalPadding
                                                        .toPx()
                                                }

                                            Modifier.motionDriverOnCoordinates("QQSArea") {
                                                val scrimOffset =
                                                    viewModel.scrimViewModel.scrimOffset(it)?.y
                                                        ?: return@motionDriverOnCoordinates it
                                                            .findRootCoordinates()
                                                            .size
                                                            .height
                                                            .toFloat()

                                                scrimOffset - marginBottom
                                            }
                                        } else {
                                            Modifier
                                        }

                                    QuickQuickSettings(
                                        qqsViewModel,
                                        listening = { listening },
                                        modifier =
                                            Modifier.sysuiResTag("quick_qs_panel")
                                                .then(revealModifier),
                                        enableRevealEffect = enableRevealEffect,
                                    )
                                }
                            }
                        },
                    media = {
                        if (isAlwaysComposedContentVisible()) {
                            if (viewModel.isQsEnabled && viewModel.showMedia) {
                                val expansion = {
                                    if (Flags.mediaComposeCompressedDefaultTransition()) {
                                        val state = layoutState.transitionState
                                        if (state !is TransitionState.Transition.ChangeScene) {
                                            0f
                                        } else {
                                            when {
                                                state.toScene == Scenes.Shade &&
                                                    state.fromScene == Scenes.QuickSettings ->
                                                    1f - state.progress

                                                state.fromScene == Scenes.Shade &&
                                                    state.toScene == Scenes.QuickSettings ->
                                                    state.progress

                                                else -> 0f
                                            }
                                        }
                                    } else {
                                        0f
                                    }
                                }
                                val mediaModifier =
                                    Modifier.thenIf(
                                            Flags.mediaComposeCompressedDefaultTransition() &&
                                                mediaInRow
                                        ) {
                                            Modifier.height {
                                                lerp(
                                                        Media.COMPRESSED_HEIGHT,
                                                        Media.DEFAULT_HEIGHT,
                                                        expansion(),
                                                    )
                                                    .roundToPx()
                                            }
                                        }
                                        .drawInContainer(
                                            state = shadeContainerState,
                                            enabled = { drawMediaInContainer },
                                        )
                                        .drawPunchHole {
                                            if (drawMediaInContainer) {
                                                null
                                            } else {
                                                notificationsPlaceholderViewModel
                                                    .singleShadeRoundedRect(
                                                        with(density) {
                                                            animatedScrimCornerRadius.toPx()
                                                        }
                                                    )
                                            }
                                        }
                                        .thenIf(StatusBarHeadline.isEnabled) {
                                            Modifier.onPlaced { coordinates ->
                                                    if (
                                                        notificationsPlaceholderViewModel
                                                            .headsUpMediaAlertViewModel != null
                                                    ) {
                                                        notificationsPlaceholderViewModel
                                                            .setShadeMediaBounds(
                                                                coordinates.rawYSpaceInWindow()
                                                            )
                                                    }
                                                }
                                                .onUnplaced {
                                                    notificationsPlaceholderViewModel
                                                        .resetShadeMediaBounds()
                                                }
                                        }

                                if (StatusBarHeadline.isEnabled) {
                                    val isMediaHunActive by
                                        remember(notificationsPlaceholderViewModel) {
                                            derivedStateOf {
                                                notificationsPlaceholderViewModel
                                                    .headsUpMediaAlertViewModel != null
                                            }
                                        }
                                    // Separate width animation from vertical swipe progress.
                                    val carouselExpansionTarget by
                                        remember(layoutState) {
                                            derivedStateOf {
                                                viewModel.carouselExpansionTarget(
                                                    transitionState = layoutState.transitionState,
                                                    isMediaHunActive = isMediaHunActive,
                                                )
                                            }
                                        }

                                    val carouselExpansionAmount by
                                        animateFloatAsState(
                                            targetValue = carouselExpansionTarget,
                                            label = "MediaCarouselWidthAnimation",
                                        )
                                    Media(
                                        viewModelFactory = viewModel.mediaViewModelFactory,
                                        presentationStyle =
                                            if (mediaInRow) {
                                                MediaPresentationStyle.Compressed
                                            } else {
                                                MediaPresentationStyle.Default
                                            },
                                        behavior = ShadeSceneContentViewModel.qqsMediaUiBehavior,
                                        onDismissed = viewModel::onMediaSwipeToDismiss,
                                        modifier = mediaModifier,
                                        location = Media.Location.SHADE,
                                        expansion = expansion,
                                        carouselExpansion = {
                                            if (isMediaHunActive) carouselExpansionAmount else 1f
                                        },
                                        canShowMediaSettings = { false },
                                    )
                                } else { // StatusBarHeadline.isEnabled is false
                                    Element(
                                        key = Media.Elements.MediaCarousel,
                                        modifier = mediaModifier,
                                    ) {
                                        Media(
                                            viewModelFactory = viewModel.mediaViewModelFactory,
                                            presentationStyle =
                                                if (mediaInRow) {
                                                    MediaPresentationStyle.Compressed
                                                } else {
                                                    MediaPresentationStyle.Default
                                                },
                                            behavior =
                                                ShadeSceneContentViewModel.qqsMediaUiBehavior,
                                            onDismissed = viewModel::onMediaSwipeToDismiss,
                                            location = Media.Location.SHADE,
                                            expansion = expansion,
                                            canShowMediaSettings = { false },
                                        )
                                    }
                                }
                            }
                        } else { // isAlwaysComposedContentVisible() is false
                            // Add an empty box when QQS content is not visible to keep the same
                            // number of elements.
                            Box(modifier = Modifier)
                        }
                    },
                    brightness =
                        @Composable {
                            if (viewModel.isQsEnabled && qqsViewModel.isBrightnessSliderVisible) {
                                // Shared with the QS slider so that it morphs with the shade.
                                Element(
                                    key = QuickSettings.Elements.BrightnessSlider,
                                    modifier = Modifier,
                                ) {
                                    Box(
                                        Modifier.systemGestureExclusionInShade(
                                            enabled = {
                                                layoutState.transitionState is TransitionState.Idle
                                            }
                                        )
                                    ) {
                                        BrightnessSliderContainer(
                                            viewModel = qqsViewModel.brightnessSliderViewModel,
                                            containerColors =
                                                ContainerColors(
                                                    Color.Transparent,
                                                    ContainerColors.defaultContainerColor,
                                                ),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        },
                    ordering = shadeComponentsViewModel?.qsShadeComponents,
                    mediaInRow = mediaInRow,
                    isBrightnessAtBottom = qqsViewModel.isBrightnessSliderAtBottom,
                )
            },
            scrollableScrim = { onContentHeightChanged, isScrimAtRest ->
                NestedScrollingNotificationPanel(
                    tag = "$tag.Single",
                    shadeSession = shadeSession,
                    stackScrollView = notificationStackScrollView,
                    viewModel = notificationsPlaceholderViewModel,
                    jankMonitor = jankMonitor,
                    shouldContentFillMaxSize = true,
                    shouldScrimBackgroundFillMaxHeight = true,
                    stackTopPadding = paddingTopPx,
                    stackBottomPadding = paddingBottomPx,
                    contentScrollState = scrollState,
                    scrollingContentOverscrollEffect = scrollingContentOverscrollEffect,
                    shortContentOverscrollEffect = shortContentOverscrollEffect,
                    modifier = Modifier.padding(start = startMargin, end = endMargin),
                    allowSwipeToExpandChildren = isScrimAtRest,
                    animatedScrimCornerRadius = { animatedScrimCornerRadius },
                    scrollableContent = {
                        Box(
                            Modifier.onSizeChanged { size ->
                                with(density) {
                                    onContentHeightChanged(
                                        size.height + paddingTopPx() + paddingBottomPx()
                                    )
                                }
                            }
                        ) {
                            StackPlaceholder(
                                tag = "$tag.Single",
                                viewModel = notificationsPlaceholderViewModel,
                                stackScrollView = notificationStackScrollView,
                            )
                        }
                    },
                    fixedContent = {
                        Box(modifier = Modifier.fillMaxSize()) {
                            // In Single Shade, empty shade is placed in fixed content to overlay
                            // and center itself in the available space.
                            if (EmptyShadeInCompose.isEnabled) {
                                AnimatedEmptyNotificationShade(
                                    viewModel = notificationsPlaceholderViewModel,
                                    modifier = Modifier.align(Alignment.Center),
                                )
                            }

                            HeadsUpPlaceholder(
                                tag = "$tag.Single",
                                stackScrollView = notificationStackScrollView,
                                viewModel = notificationsPlaceholderViewModel,
                                modifier = Modifier.padding(top = paddingTop),
                            )

                            if (NotificationRulesUi.isEnabled) {
                                NotificationRulesEntryPoint(
                                    notificationRulesParentViewModel =
                                        notificationRulesParentViewModel,
                                    modifier =
                                        Modifier.fillMaxWidth()
                                            .align(alignment = Alignment.BottomStart),
                                )
                            }
                        }
                    },
                )
            },
            cutoutInsetsProvider = {
                if (cutoutLocation == CutoutLocation.CENTER) {
                    null
                } else {
                    cutoutInsets
                }
            },
        )
        Spacer(
            modifier =
                Modifier.align(Alignment.BottomCenter)
                    .height(paddingBottomPx)
                    // Intercepts touches, prevents the scrollable container behind from scrolling.
                    .clickable(interactionSource = null, indication = null) { /* do nothing */ }
                    .semantics { hideFromAccessibility() }
        )
    }
}

@Composable
private fun MediaAndQqsLayout(
    tiles: @Composable () -> Unit,
    media: @Composable () -> Unit,
    brightness: @Composable () -> Unit,
    ordering: QsShadeComponentOrdering?,
    mediaInRow: Boolean,
    isBrightnessAtBottom: Boolean,
    modifier: Modifier = Modifier,
) {
    val modifierAnimated =
        modifier.animateContentSizeNoClip(MaterialTheme.motionScheme.defaultSpatialSpec())
    Column(modifier = modifierAnimated, verticalArrangement = spacedBy(16.dp)) {
        // ordering is null if layout mode is off
        if (!mediaInRow && ordering != null) {
            ordering.elements.forEach {
                when (it) {
                    QsShadeComponent.MEDIA -> media()
                    QsShadeComponent.TILES_GRID -> tiles()
                    QsShadeComponent.BRIGHTNESS -> brightness()
                }
            }
        } else {
            if (!isBrightnessAtBottom) {
                brightness()
            }
            if (mediaInRow) {
                Row(
                    horizontalArrangement =
                        if (Flags.mediaComposeCompressedDefaultTransition()) {
                            spacedBy(QuickSettingsShade.Dimensions.HorizontalPadding)
                        } else {
                            spacedBy(dimensionResource(R.dimen.qs_tile_margin_vertical))
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) { tiles() }
                    Box(modifier = Modifier.weight(1f)) { media() }
                }
            } else {
                tiles()
                media()
            }
            if (isBrightnessAtBottom) {
                brightness()
            }
        }
    }
}

@Composable
private fun ContentScope.SplitShade(
    tag: String,
    notificationStackScrollView: NotificationScrollView,
    viewModel: ShadeSceneContentViewModel,
    headerViewModel: ShadeHeaderViewModel,
    notificationsPlaceholderViewModel: NotificationsPlaceholderViewModel,
    notificationRulesParentViewModel: NotificationRulesParentViewModel?,
    modifier: Modifier = Modifier,
    shadeSession: SaveableSession,
    jankMonitor: InteractionJankMonitor,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val footerActionsViewModel =
        remember(lifecycleOwner, viewModel) { viewModel.getFooterActionsViewModel(lifecycleOwner) }

    val qsContainerViewModel =
        rememberViewModel(traceName = "SplitShade.QSContainerViewModel") {
            viewModel.qsContainerViewModelFactory.create(supportsBrightnessMirroring = true)
        }

    val notificationStackPadding = dimensionResource(id = R.dimen.notification_side_paddings_split)
    val navBarBottomHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val qsDimensions = if (Flags.unifiedShadeDimensions()) ShadeDimens.QuickSettings else null
    val notifsDimensions = if (Flags.unifiedShadeDimensions()) ShadeDimens.Notifications else null
    val brightnessMirrorShowing = qsContainerViewModel.brightnessSliderViewModel.showMirror

    val contentAlpha by
        animateFloatAsState(
            targetValue = if (brightnessMirrorShowing) 0f else 1f,
            label = "alphaAnimationBrightnessMirrorContentHiding",
        )

    LaunchedEffectWithLifecycle(key1 = Unit) {
        try {
            snapshotFlow { contentAlpha }
                .collect { notificationsPlaceholderViewModel.setAlphaForBrightnessMirror(it) }
        } finally {
            notificationsPlaceholderViewModel.setAlphaForBrightnessMirror(1f)
        }
    }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = contentAlpha
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .thenIf(brightnessMirrorShowing) { Modifier.gesturesDisabled() }
    ) {
        ShadePanelScrim(viewModel.isTransparencyEnabled)

        Column(modifier = Modifier.fillMaxSize()) {
            CollapsedShadeHeader(
                viewModel = headerViewModel,
                isSplitShade = true,
                modifier =
                    // unfoldTranslationXForStartSide may be updated every frame, so only read value
                    // in the layout phase by using lambda.
                    Modifier.element(Shade.Elements.ShadeHeader)
                        .padding(
                            horizontal = { viewModel.unfoldTranslationXForStartSide.roundToInt() }
                        ),
            )

            Row(
                modifier = Modifier.overscroll(verticalOverscrollEffect).fillMaxWidth().weight(1f)
            ) {
                Box(
                    modifier =
                        Modifier.element(SplitShadeQuickSettings)
                            .sysuiResTag("quick_settings_container")
                            .weight(1f)
                            // unfoldTranslationXForStartSide may be updated every frame, so only
                            // read value in the draw phase.
                            .graphicsLayer {
                                translationX = viewModel.unfoldTranslationXForStartSide
                            }
                            .fillMaxSize()
                            .padding(
                                bottom = qsDimensions?.contentPaddingBottom ?: navBarBottomHeight
                            )
                ) {
                    if (viewModel.isQsEnabled) {
                        val sceneState =
                            rememberMutableSceneTransitionLayoutState(
                                initialScene =
                                    remember { if (qsContainerViewModel.isEditing) Edit else QS },
                                transitions = transitions,
                            )

                        val coroutineScope = rememberCoroutineScope()

                        DisposableEffectWithLifecycle(
                            key1 = qsContainerViewModel,
                            key2 = sceneState,
                        ) {
                            onDispose {
                                qsContainerViewModel.editModeViewModel.stopEditing()
                                sceneState.snapTo(QS)
                            }
                        }

                        LaunchedEffect(sceneState, qsContainerViewModel.isEditing, coroutineScope) {
                            if (qsContainerViewModel.isEditing) {
                                sceneState.setTargetScene(Edit, coroutineScope)
                            } else {
                                sceneState.setTargetScene(QS, coroutineScope)
                            }
                        }

                        NestedSceneTransitionLayout(
                            state = sceneState,
                            debugName = "SplitShade",
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            scene(QS) {
                                val tileSquishiness by
                                    with(this@SplitShade) {
                                        animateContentFloatAsState(
                                            value = 1f,
                                            key = QuickSettings.SharedValues.TilesSquishiness,
                                            canOverflow = false,
                                        )
                                    }

                                if (!TileRevealFlag.isEnabledInSingleShade) {
                                    LaunchedEffectWithLifecycle(Unit) {
                                        snapshotFlow { tileSquishiness }
                                            .collect { viewModel.setTileSquishiness(it) }
                                    }
                                }

                                Element(QS.rootElementKey, Modifier) {
                                    Column {
                                        Box(
                                            Modifier.weight(1f)
                                                .sysuiResTag("expanded_qs_scroll_view")
                                                .verticalScroll(rememberScrollState())
                                                .wrapContentHeight(
                                                    align = Alignment.Top,
                                                    unbounded = true,
                                                )
                                        ) {
                                            QuickSettingsContent(
                                                qsContainerViewModel,
                                                mediaInRow = false,
                                                mediaSquishiness =
                                                    if (TileRevealFlag.isEnabledInSingleShade) {
                                                        { 1f }
                                                    } else {
                                                        { tileSquishiness }
                                                    },
                                                // In Split Shade, the notification scrim does not
                                                // slide down from the top of the screen.
                                                enableRevealEffect = false,
                                            )
                                        }
                                        FooterActionsWithAnimatedVisibility(
                                            viewModel = footerActionsViewModel,
                                            isCustomizing = false,
                                            customizingAnimationDuration = 0,
                                            modifier =
                                                Modifier.align(Alignment.CenterHorizontally)
                                                    .sysuiResTag("qs_footer_actions"),
                                        )
                                    }
                                }
                            }

                            scene(Edit) {
                                Element(Edit.rootElementKey, Modifier) {
                                    GridAnchor()
                                    EditMode(
                                        qsContainerViewModel.editModeViewModel,
                                        Modifier.testTag("edit_mode_scene")
                                            .padding(
                                                horizontal =
                                                    qsDimensions?.contentPaddingHorizontal
                                                        ?: dimensionResource(
                                                            id =
                                                                R.dimen
                                                                    .overlay_qs_layout_horizontal_padding
                                                        )
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }

                ScrollingNotificationPanel(
                    tag = "$tag.Split",
                    shadeSession = shadeSession,
                    stackScrollView = notificationStackScrollView,
                    viewModel = notificationsPlaceholderViewModel,
                    jankMonitor = jankMonitor,
                    stackTopPadding = {
                        (notifsDimensions?.contentPaddingTop ?: notificationStackPadding)
                            .roundToPx()
                    },
                    stackBottomPadding = {
                        (notifsDimensions?.contentPaddingBottom ?: notificationStackPadding)
                            .roundToPx()
                    },
                    shouldFillMaxHeight = true,
                    useVerticalOverscrollEffect = false,
                    modifier =
                        Modifier.weight(weight = 1f)
                            .fillMaxHeight()
                            .padding(
                                end =
                                    notifsDimensions
                                        ?.margins
                                        ?.calculateEndPadding(LocalLayoutDirection.current)
                                        ?: dimensionResource(
                                            id = R.dimen.notification_panel_margin_horizontal
                                        ),
                                bottom =
                                    notifsDimensions?.margins?.calculateBottomPadding()
                                        ?: navBarBottomHeight,
                            ),
                    scrollableContent = {
                        StackPlaceholder(
                            tag = "$tag.Split",
                            viewModel = notificationsPlaceholderViewModel,
                            stackScrollView = notificationStackScrollView,
                        )
                    },
                    fixedContent = {
                        Box(modifier = Modifier.fillMaxSize()) {
                            // In Split Shade, empty shade is placed in fixed content to overlay
                            // and center itself in the available space.
                            if (EmptyShadeInCompose.isEnabled) {
                                AnimatedEmptyNotificationShade(
                                    viewModel = notificationsPlaceholderViewModel,
                                    modifier = Modifier.align(Alignment.Center),
                                )
                            }

                            HeadsUpPlaceholder(
                                tag = "$tag.Split",
                                stackScrollView = notificationStackScrollView,
                                viewModel = notificationsPlaceholderViewModel,
                                modifier =
                                    Modifier.padding(
                                        top =
                                            notifsDimensions?.contentPaddingTop
                                                ?: notificationStackPadding
                                    ),
                            )

                            if (NotificationRulesUi.isEnabled) {
                                NotificationRulesEntryPoint(
                                    notificationRulesParentViewModel =
                                        notificationRulesParentViewModel,
                                    modifier =
                                        Modifier.fillMaxWidth()
                                            .align(alignment = Alignment.BottomStart),
                                )
                            }
                        }
                    },
                )
            }
        }
    }
}
