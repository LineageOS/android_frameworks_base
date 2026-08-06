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

package com.android.systemui.keyguard.ui.composable.elements

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import com.android.compose.animation.Easings
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementContentScope
import com.android.compose.animation.scene.PropertyTransformationBuilder
import com.android.compose.animation.scene.TransitionBuilder
import com.android.systemui.Flags
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.keyguard.shared.model.ClockSize
import com.android.systemui.keyguard.ui.viewmodel.LockscreenUpperRegionViewModel
import com.android.systemui.keyguard.ui.viewmodel.LockscreenUpperRegionViewModel.Decision
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.log.dagger.KeyguardBlueprintLog
import com.android.systemui.plugins.keyguard.ui.composable.elements.BaseLockscreenElement.ElementSource
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElement
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys.Clock
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys.MediaCarousel
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys.Notifications
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys.Region
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys.Smartspace
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementProvider
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenMovableParentKeys.UpperRegion.NarrowLayout as NarrowScenes
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenMovableParentKeys.UpperRegion.WideLayout as WideScenes
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenScope
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenScope.Companion.LockscreenElement
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenScope.Companion.NestedScenes
import com.android.systemui.res.R
import com.android.systemui.scene.ui.composable.ShadeDimens
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.shade.shared.model.ShadeMode
import com.google.errorprone.annotations.CompileTimeConstant
import javax.inject.Inject

@SysUISingleton
/** Provides a combined element for all lockscreen ui above the lock icon. */
class LockscreenUpperRegionElementProvider
@Inject
constructor(
    @param:ShadeDisplayAware private val context: Context,
    @param:KeyguardBlueprintLog private val blueprintLog: LogBuffer,
    private val viewModelFactory: LockscreenUpperRegionViewModel.Factory,
) : LockscreenElementProvider {
    private val logger = Logger(blueprintLog, "LockscreenUpperRegionElementProvider")
    override val elements: List<LockscreenElement> by lazy { listOf(UpperRegionElement()) }

    private inner class UpperRegionElement : LockscreenElement {
        override val key = Region.Upper
        override val context = this@LockscreenUpperRegionElementProvider.context
        override val source = ElementSource.STANDARD

        @Composable
        override fun LockscreenScope<ElementContentScope>.LockscreenElement() {
            val viewModel = rememberViewModel("LockscreenUpperRegion") { viewModelFactory.create() }
            val narrowLayout =
                if (Flags.unifiedShadeDimensions()) {
                    ShadeDimens.IsFullWidth
                } else {
                    viewModel.narrowLayout
                }
            val layout = if (narrowLayout) NarrowLayout(viewModel) else WideLayout(viewModel)

            with(layout) { Layout() }
        }
    }

    abstract class RegionLayout(val viewModel: LockscreenUpperRegionViewModel) {
        @Composable abstract fun LockscreenScope<ContentScope>.Layout(modifier: Modifier = Modifier)

        @Composable
        protected fun LockscreenScope<ContentScope>.Notifications(
            aodAlignment: Alignment,
            modifier: Modifier = Modifier,
        ) {
            Box(modifier = Modifier.shadeContentWidth().then(modifier)) {
                AODNotifications(Modifier.align(aodAlignment))
                // Make the Notification section overlap with the AOD icons, to avoid jumps while
                // animating them in.
                AnimatedVisibility(viewModel.isNotificationStackActive) {
                    LockscreenElement(
                        Notifications.Stack,
                        modifier = Modifier.burnInAware(isClock = false),
                    )
                }
            }
        }

        @Composable
        protected fun LockscreenScope<ContentScope>.MediaCarousel(modifier: Modifier = Modifier) {
            val narrowLayout =
                if (Flags.unifiedShadeDimensions()) {
                    ShadeDimens.IsFullWidth
                } else {
                    viewModel.narrowLayout
                }
            val topPadding =
                when {
                    narrowLayout -> 0.dp
                    viewModel.shadeMode !is ShadeMode.Dual -> 0.dp
                    viewModel.useDesktopStatusBar -> 0.dp
                    // Push the content down to match its vertical position in the shade.
                    Flags.unifiedShadeDimensions() -> ShadeDimens.Notifications.contentPaddingTop
                    else -> dimensionResource(R.dimen.notification_side_paddings_dual)
                }

            val applyBottomPadding = !viewModel.useDesktopStatusBar || viewModel.isMediaVisible
            val bottomPadding =
                if (applyBottomPadding) {
                    dimensionResource(R.dimen.notification_section_divider_height_lockscreen)
                } else {
                    0.dp
                }

            LockscreenElement(
                MediaCarousel,
                modifier =
                    Modifier.shadeContentWidth()
                        .padding(top = topPadding, bottom = bottomPadding)
                        .then(modifier),
            )
        }

        @Composable
        protected fun LockscreenScope<ContentScope>.AODNotifications(
            modifier: Modifier = Modifier
        ) {
            Column(modifier) {
                LockscreenElement(Notifications.AOD.Promoted, Modifier.padding(bottom = 4.dp))
                LockscreenElement(Notifications.AOD.IconShelf)
            }
        }

        @Composable
        /** Applies the same width as the width of Notifications/Media in the shade. */
        private fun Modifier.shadeContentWidth(): Modifier {
            return if (viewModel.shadeMode is ShadeMode.Dual) {
                if (Flags.unifiedShadeDimensions()) {
                    with(ShadeDimens.Notifications) {
                        width(width - (contentPaddingHorizontal * 2))
                    }
                } else {
                    width(
                        dimensionResource(R.dimen.overlay_panel_width) -
                            dimensionResource(R.dimen.notification_side_paddings_dual) * 2
                    )
                }
            } else {
                fillMaxWidth()
            }
        }

        protected fun TransitionBuilder.configureClockCenteringTransition() {
            val duration =
                if (viewModel.shouldSkipTransition) 1 else CLOCK_CENTERING_DURATION_MILLIS
            spec = tween(duration, easing = Easings.Emphasized)
        }

        protected fun TransitionBuilder.configureClockSwitchTransition(
            enter: PropertyTransformationBuilder.() -> Unit,
            exit: PropertyTransformationBuilder.() -> Unit,
        ) {
            val duration = if (viewModel.shouldSkipTransition) 1 else 300
            spec = tween(duration, easing = Easings.Emphasized)

            // Since Smartspace cards are guaranteed to be shared between the small and large clock
            // regions, it's convenient to anchor the movement of the small clock elements to it.
            anchoredTranslate(Clock.Small, anchor = Smartspace.Cards)
            anchoredTranslate(Smartspace.DWA.SmallClock.Row, anchor = Smartspace.Cards)
            anchoredTranslate(Smartspace.DWA.SmallClock.Column, anchor = Smartspace.Cards)

            if (!viewModel.shouldSkipTransition) {
                timestampRange(endMillis = 133) { exit() }
                timestampRange(startMillis = 133, endMillis = 300) { enter() }
            }
        }

        protected fun PropertyTransformationBuilder.fadeLargeClock() {
            fade(Clock.Large)
            fade(Smartspace.DWA.LargeClock.Above)
            fade(Smartspace.DWA.LargeClock.Below)
        }

        protected fun PropertyTransformationBuilder.fadeSmallClock() {
            fade(Clock.Small)
            fade(Smartspace.DWA.SmallClock.Row)
            fade(Smartspace.DWA.SmallClock.Column)
        }
    }

    /** The Narrow Layouts are intended for phones */
    inner class NarrowLayout(viewModel: LockscreenUpperRegionViewModel) : RegionLayout(viewModel) {
        @Composable
        override fun LockscreenScope<ContentScope>.Layout(modifier: Modifier) {
            val clockSize = logDecision("NarrowLayout: ClockSize") { viewModel.clockSize }

            val narrowPadding =
                if (Flags.unifiedShadeDimensions()) {
                    val layoutDirection = LocalLayoutDirection.current
                    with(ShadeDimens.Notifications) {
                        Modifier.padding(
                            start =
                                margins.calculateStartPadding(layoutDirection) +
                                    contentPaddingHorizontal,
                            end =
                                margins.calculateEndPadding(layoutDirection) +
                                    contentPaddingHorizontal,
                        )
                    }
                } else {
                    Modifier.padding(
                        horizontal =
                            dimensionResource(R.dimen.notification_side_paddings_single) +
                                dimensionResource(R.dimen.notification_panel_margin_horizontal)
                    )
                }

            NestedScenes(
                sceneKey =
                    when (clockSize) {
                        ClockSize.LARGE -> NarrowScenes.LargeClock
                        ClockSize.SMALL -> NarrowScenes.SmallClock
                    },
                transitions = {
                    from(from = NarrowScenes.SmallClock, to = NarrowScenes.LargeClock) {
                        configureClockSwitchTransition(
                            enter = { fadeLargeClock() },
                            exit = { fadeSmallClock() },
                        )
                    }
                    from(from = NarrowScenes.LargeClock, to = NarrowScenes.SmallClock) {
                        configureClockSwitchTransition(
                            enter = { fadeSmallClock() },
                            exit = { fadeLargeClock() },
                        )
                    }
                },
                modifier = narrowPadding.then(modifier),
                debugName = "NarrowLayout - Clocks",
            ) {
                scene(NarrowScenes.LargeClock) { LockscreenElement(Region.Clock.Large) }
                scene(NarrowScenes.SmallClock) {
                    Column {
                        LockscreenElement(Region.Clock.Small)
                        MediaCarousel(Modifier.align(Alignment.Start))
                        Notifications(aodAlignment = Alignment.TopStart)
                    }
                }
            }
        }
    }

    /** The wide layouts are intended for tablets / foldables */
    inner class WideLayout(viewModel: LockscreenUpperRegionViewModel) : RegionLayout(viewModel) {
        @Composable
        override fun LockscreenScope<ContentScope>.Layout(modifier: Modifier) {
            val clockSize = logDecision("WideLayout: ClockSize") { viewModel.clockSize }
            val isTwoColumn = logDecision("WideLayout: TwoColumn") { viewModel.isTwoColumn }

            NestedScenes(
                sceneKey =
                    when {
                        !isTwoColumn -> WideScenes.CenteredClock
                        clockSize == ClockSize.LARGE -> WideScenes.TwoColumn.LargeClock
                        else -> WideScenes.TwoColumn.SmallClock
                    },
                transitions = {
                    from(from = WideScenes.CenteredClock, to = WideScenes.TwoColumn.LargeClock) {
                        configureClockCenteringTransition()
                    }
                    from(from = WideScenes.TwoColumn.LargeClock, to = WideScenes.CenteredClock) {
                        configureClockCenteringTransition()
                    }
                    from(from = WideScenes.CenteredClock, to = WideScenes.TwoColumn.SmallClock) {
                        configureClockSwitchTransition(
                            enter = { fadeSmallClock() },
                            exit = { fadeLargeClock() },
                        )
                    }
                    from(from = WideScenes.TwoColumn.SmallClock, to = WideScenes.CenteredClock) {
                        configureClockSwitchTransition(
                            enter = { fadeLargeClock() },
                            exit = { fadeSmallClock() },
                        )
                    }
                    from(
                        from = WideScenes.TwoColumn.LargeClock,
                        to = WideScenes.TwoColumn.SmallClock,
                    ) {
                        configureClockSwitchTransition(
                            enter = { fadeSmallClock() },
                            exit = { fadeLargeClock() },
                        )
                    }
                    from(
                        from = WideScenes.TwoColumn.SmallClock,
                        to = WideScenes.TwoColumn.LargeClock,
                    ) {
                        configureClockSwitchTransition(
                            enter = { fadeLargeClock() },
                            exit = { fadeSmallClock() },
                        )
                    }
                },
                modifier = Modifier.wideLayoutPaddings().then(modifier),
                debugName = "WideLayout - Clocks",
            ) {
                scene(WideScenes.CenteredClock) {
                    // Media is unsupported with centered large clock
                    LargeClockCenter_NotifsAlign(
                        notifAlignment =
                            when (notificationsAlignment()) {
                                Alignment.Start -> Alignment.TopStart
                                Alignment.End -> Alignment.TopEnd
                                else -> {
                                    logger.wtf("WideLayout state is invalid")
                                    Alignment.TopCenter
                                }
                            }
                    )
                }
                scene(WideScenes.TwoColumn.LargeClock) {
                    when (viewModel.shadeMode) {
                        ShadeMode.Dual -> {
                            if (notificationsAlignment() == Alignment.End) {
                                LargeClockStart_NotifsEnd_MediaEnd()
                            } else {
                                LargeClockEnd_NotifsStart_MediaStart()
                            }
                        }
                        // Media is unsupported with large clock in split shade mode
                        ShadeMode.Split -> LargeClockStart_NotifsEnd()
                        else -> logger.wtf("WideLayout state is invalid")
                    }
                }
                scene(WideScenes.TwoColumn.SmallClock) {
                    when (viewModel.shadeMode) {
                        ShadeMode.Dual -> {
                            if (notificationsAlignment() == Alignment.End) {
                                SmallClockStart_NotifsEnd_MediaEnd()
                            } else {
                                SmallClockEnd_NotifsStart_MediaStart()
                            }
                        }
                        ShadeMode.Split -> SmallClockStart_NotifsEnd_MediaStart()
                        else -> logger.wtf("WideLayout state is invalid")
                    }
                }
            }
        }

        @Composable
        private fun notificationsAlignment(): Alignment.Horizontal {
            return if (Flags.unifiedShadeDimensions()) {
                ShadeDimens.Notifications.horizontalAlignment
            } else {
                viewModel.notificationsHorizontalAlignment
            }
        }

        @Composable
        private fun Modifier.wideLayoutPaddings(): Modifier {
            val layoutDirection = LocalLayoutDirection.current
            return when {
                viewModel.shadeMode !is ShadeMode.Dual ->
                    padding(
                        horizontal = dimensionResource(R.dimen.upper_region_wide_horizontal_padding)
                    )

                !Flags.unifiedShadeDimensions() ->
                    padding(
                        horizontal =
                            max(
                                dimensionResource(R.dimen.overlay_panel_margin_horizontal),
                                WindowInsets.safeDrawing
                                    .asPaddingValues()
                                    .calculateStartPadding(layoutDirection),
                            )
                    )

                ShadeDimens.Notifications.horizontalAlignment == Alignment.Start ->
                    padding(
                        start =
                            ShadeDimens.Notifications.margins.calculateStartPadding(
                                layoutDirection
                            ),
                        end = ShadeDimens.QuickSettings.margins.calculateEndPadding(layoutDirection),
                    )

                else ->
                    // When both shades are end-aligned, their start margin shouldn't be used here,
                    // because then it represents the margin from the middle of the screen. Instead,
                    // assume the margin from the end of the screen should be symmetrical.
                    padding(
                        horizontal =
                            ShadeDimens.Notifications.margins.calculateEndPadding(layoutDirection)
                    )
            }
        }

        @Composable
        private fun LockscreenScope<ContentScope>.LargeClockCenter_NotifsAlign(
            notifAlignment: Alignment,
            modifier: Modifier = Modifier,
        ) {
            // The notifications stack overlaps with large clock region so that large clock is
            // horizontally centered as expected. Since this layout should only be used when all
            // the notifications are on the shelf, these elements won't overlap visually in
            // practice outside of momentarily during certain transitions.
            Box(
                modifier = Modifier.fillMaxSize().then(modifier),
                contentAlignment = Alignment.Center,
            ) {
                LockscreenElement(Region.Clock.Large)
                Notifications(
                    aodAlignment = notifAlignment,
                    modifier = Modifier.align(notifAlignment),
                )
            }
        }

        @Composable
        private fun LockscreenScope<ContentScope>.LargeClockEnd_NotifsStart_MediaStart(
            modifier: Modifier = Modifier
        ) {
            TwoColumn(modifier) {
                StartColumn {
                    MediaCarousel(Modifier.align(Alignment.Start))
                    Notifications(aodAlignment = Alignment.TopStart)
                }
                EndColumn(useLargeClockPadding = true) { LockscreenElement(Region.Clock.Large) }
            }
        }

        @Composable
        private fun LockscreenScope<ContentScope>.SmallClockEnd_NotifsStart_MediaStart(
            modifier: Modifier = Modifier
        ) {
            TwoColumn(modifier) {
                StartColumn {
                    MediaCarousel(Modifier.align(Alignment.Start))
                    Notifications(aodAlignment = Alignment.TopStart)
                }
                EndColumn { LockscreenElement(Region.Clock.Small) }
            }
        }

        @Composable
        private fun LockscreenScope<ContentScope>.LargeClockStart_NotifsEnd(
            modifier: Modifier = Modifier
        ) {
            TwoColumn(modifier) {
                StartColumn(useLargeClockPadding = true) { LockscreenElement(Region.Clock.Large) }
                EndColumn { Notifications(aodAlignment = Alignment.TopEnd) }
            }
        }

        @Composable
        private fun LockscreenScope<ContentScope>.LargeClockStart_NotifsEnd_MediaEnd(
            modifier: Modifier = Modifier
        ) {
            TwoColumn(modifier) {
                StartColumn(useLargeClockPadding = true) { LockscreenElement(Region.Clock.Large) }
                EndColumn {
                    MediaCarousel(Modifier.align(Alignment.End))
                    Notifications(aodAlignment = Alignment.TopEnd)
                }
            }
        }

        @Composable
        private fun LockscreenScope<ContentScope>.SmallClockStart_NotifsEnd_MediaStart(
            modifier: Modifier = Modifier
        ) {
            TwoColumn(modifier) {
                StartColumn {
                    LockscreenElement(Region.Clock.Small)
                    MediaCarousel(Modifier.align(Alignment.Start))
                }
                EndColumn { Notifications(aodAlignment = Alignment.TopEnd) }
            }
        }

        @Composable
        private fun LockscreenScope<ContentScope>.SmallClockStart_NotifsEnd_MediaEnd(
            modifier: Modifier = Modifier
        ) {
            TwoColumn(modifier) {
                StartColumn { LockscreenElement(Region.Clock.Small) }
                EndColumn {
                    MediaCarousel(Modifier.align(Alignment.End))
                    Notifications(aodAlignment = Alignment.TopEnd)
                }
            }
        }

        @Immutable
        inner class TwoColumnScope(private val columnPadding: Dp) {
            @Composable
            fun StartColumn(
                modifier: Modifier = Modifier,
                useLargeClockPadding: Boolean = false,
                content: @Composable ColumnScope.() -> Unit = {},
            ) {
                val paddingModifier =
                    if (useLargeClockPadding) Modifier.padding(end = columnPadding)
                    else Modifier.padding(horizontal = columnPadding)
                Column(
                    Modifier.fillMaxWidth(0.5f)
                        .fillMaxHeight()
                        .then(paddingModifier)
                        .graphicsLayer { translationX = viewModel.unfoldTranslations.start }
                        .then(modifier)
                ) {
                    content()
                }
            }

            @Composable
            fun EndColumn(
                modifier: Modifier = Modifier,
                useLargeClockPadding: Boolean = false,
                content: @Composable ColumnScope.() -> Unit = {},
            ) {
                val paddingModifier =
                    if (useLargeClockPadding) Modifier.padding(start = columnPadding)
                    else Modifier.padding(horizontal = columnPadding)
                Column(
                    Modifier.fillMaxWidth(1f)
                        .fillMaxHeight()
                        .then(paddingModifier)
                        .graphicsLayer { translationX = viewModel.unfoldTranslations.end }
                        .then(modifier)
                ) {
                    content()
                }
            }
        }

        @Composable
        private fun TwoColumn(
            modifier: Modifier = Modifier,
            content: @Composable TwoColumnScope.() -> Unit = {},
        ) {
            Row(modifier) {
                val columnPadding =
                    when {
                        Flags.unifiedShadeDimensions() ->
                            ShadeDimens.Notifications.contentPaddingHorizontal
                        viewModel.shadeMode is ShadeMode.Dual ->
                            dimensionResource(R.dimen.notification_side_paddings_dual)
                        else ->
                            dimensionResource(R.dimen.upper_region_wide_column_horizontal_padding)
                    }
                with(TwoColumnScope(columnPadding)) { content() }
            }
        }
    }

    @Composable
    fun <T> logDecision(
        @CompileTimeConstant prefix: String,
        func: @Composable () -> Decision<T>,
    ): T {
        val decision = func()
        logger.i({ "$prefix: decision=$str1; reason=$str2" }) {
            str1 = "${decision.choice}"
            str2 = decision.reason
        }
        return decision.choice
    }

    companion object {
        const val CLOCK_CENTERING_DURATION_MILLIS = 1000
    }
}
