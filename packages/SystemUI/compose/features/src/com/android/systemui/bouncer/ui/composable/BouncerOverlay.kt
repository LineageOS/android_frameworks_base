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

package com.android.systemui.bouncer.ui.composable

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.overscroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.compose.layout.ContainerConfig
import com.android.compose.layout.containerize
import com.android.compose.modifiers.thenIf
import com.android.internal.R
import com.android.systemui.Flags.focusAnythingOnBouncer2
import com.android.systemui.bouncer.ui.BouncerColors.bouncerContainerColor
import com.android.systemui.bouncer.ui.BouncerColors.surfaceColor
import com.android.systemui.bouncer.ui.viewmodel.BouncerOverlayContentViewModel
import com.android.systemui.bouncer.ui.viewmodel.BouncerUserActionsViewModel
import com.android.systemui.bouncer.ui.viewmodel.FaceAuthRetryButtonViewModel
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.ui.composable.Overlay
import com.android.systemui.statusbar.phone.SystemUIDialog
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

object Bouncer {
    object Elements {
        val Root = ElementKey("BouncerRoot")
        val FullscreenScrim = ElementKey("BouncerFullscreenScrim")
        val Background = ElementKey("BouncerBackground")
        val ContainerBackground = ElementKey("BouncerContainerBackground")
        val BottomButtons = ElementKey("BouncerBottomButtons")
        val Content = ElementKey("BouncerContent")
        val FaceAuthRetryButton = ElementKey("BouncerFaceAuthRetryButton")
    }

    object TestTags {
        const val ROOT = "bouncer_root"
    }
}

/** The bouncer overlay displays authentication challenges like PIN, password, or pattern. */
@SysUISingleton
class BouncerOverlay
@Inject
constructor(
    private val actionsViewModelFactory: BouncerUserActionsViewModel.Factory,
    private val contentViewModelFactory: BouncerOverlayContentViewModel.Factory,
    private val dialogFactory: SystemUIDialog.Factory,
    private val faceAuthRetryButtonViewModelFactory: FaceAuthRetryButtonViewModel.Factory,
) : Overlay {
    override val key = Overlays.Bouncer

    private val actionsViewModel: BouncerUserActionsViewModel by lazy {
        actionsViewModelFactory.create()
    }

    override val userActions: Flow<Map<UserAction, UserActionResult>> = actionsViewModel.actions

    override val alwaysCompose: Boolean = false

    override suspend fun activate(): Nothing {
        actionsViewModel.activate()
    }

    @Composable
    override fun ContentScope.Content(modifier: Modifier) =
        BouncerOverlay(
            viewModel = rememberViewModel("BouncerOverlay") { contentViewModelFactory.create() },
            dialogFactory = dialogFactory,
            faceAuthRetryButtonViewModelFactory = faceAuthRetryButtonViewModelFactory,
            modifier = modifier.element(Bouncer.Elements.Root),
        )
}

@Composable
private fun ContentScope.BouncerOverlay(
    viewModel: BouncerOverlayContentViewModel,
    dialogFactory: SystemUIDialog.Factory,
    faceAuthRetryButtonViewModelFactory: FaceAuthRetryButtonViewModel.Factory,
    modifier: Modifier = Modifier,
) {
    val isBlurSupported = viewModel.isBlurCurrentlySupported
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val containerLayout = calculateContainerLayout()
    val isContainerized = containerLayout != null

    // Color used for the full-screen scrim behind the containerized bouncer.
    val fullscreenScrimColor = colorResource(com.android.internal.R.color.shade_panel_scrim)

    // Color used for the bouncer background for the full-screen bouncer and the container
    // background for the containerized bouncer.
    val backgroundColor =
        remember(isBlurSupported, config, isContainerized) {
            Color(
                if (isContainerized) {
                    context.bouncerContainerColor(isBlurSupported)
                } else {
                    context.surfaceColor(isBlurSupported)
                }
            )
        }

    DisposableEffect(Unit) { onDispose { viewModel.onUiDestroyed() } }
    val insets = WindowInsets.navigationBars.union(WindowInsets.ime)
    Box(
        modifier
            .fillMaxSize()
            // Block pointer events from reaching overlay framework and dismissing Bouncer
            .pointerInput(Unit) { detectTapGestures() }
            .onKeyEvent(viewModel::onKeyEvent)
            .thenIf(focusAnythingOnBouncer2()) {
                Modifier.onFocusChanged { viewModel.onBouncerContentFocusChanged(it.hasFocus) }
            }
    ) {
        if (isContainerized) {
            Box(
                Modifier.element(Bouncer.Elements.FullscreenScrim)
                    .fillMaxSize()
                    .background(fullscreenScrimColor)
            )
        }
        Box(
            Modifier.then(
                if (isContainerized) {
                    Modifier.containerize(containerConfig(), containerLayout, insets)
                } else {
                    Modifier.fillMaxSize()
                }
            )
        ) {

            // Background is defined in a separate Composable from BouncerContent to be able to
            // animate it differently.
            Background(
                Modifier.testTag(Bouncer.Elements.Background.testTag),
                color = backgroundColor,
                isContainerized = isContainerized,
                addShadow = viewModel.addShadow,
            )

            // Separate the bouncer content into a reusable composable that doesn't have any
            // ContentScope dependencies
            BouncerContent(
                viewModel,
                dialogFactory,
                Modifier
                    // TODO(b/393516240): Use the same sysuiResTag() as views instead.
                    .testTag(Bouncer.Elements.Content.testTag)
                    .overscroll(verticalOverscrollEffect)
                    .sysuiResTag(Bouncer.TestTags.ROOT)
                    .fillMaxSize()
                    // No-op if containerization is enabled as insets will be already consumed.
                    .windowInsetsPadding(insets),
            )
        }
        if (viewModel.isFaceAuthRetryButtonSupported) {
            FaceAuthRetryButton(
                viewModelFactory = faceAuthRetryButtonViewModelFactory,
                isOnWallpaperBackground = isContainerized,
                modifier =
                    Modifier.element(Bouncer.Elements.FaceAuthRetryButton)
                        .align(Alignment.TopCenter)
                        .padding(top = 36.dp),
            )
        }
    }
}

@Composable
private fun ContentScope.Background(
    modifier: Modifier,
    color: Color,
    isContainerized: Boolean,
    addShadow: Boolean,
) {
    val shape = if (isContainerized) MaterialTheme.shapes.extraLarge else RectangleShape
    val elementKey =
        if (isContainerized) Bouncer.Elements.ContainerBackground else Bouncer.Elements.Background
    Box(
        modifier
            .element(elementKey)
            .fillMaxSize()
            .thenIf(addShadow) { Modifier.shadow(elevation = 6.dp, shape = shape) }
            .background(color = color, shape = shape)
    )
}

@Composable
private fun containerConfig(): ContainerConfig {
    val sizeFraction =
        LocalContext.current.resources.getFloat(R.dimen.large_screen_container_size_fraction)
    val minLongEdge = dimensionResource(R.dimen.large_screen_container_min_long_edge)
    val minShortEdge = dimensionResource(R.dimen.large_screen_container_min_short_edge)
    val maxLongEdge = dimensionResource(R.dimen.large_screen_container_max_long_edge)
    val maxShortEdge = dimensionResource(R.dimen.large_screen_container_max_short_edge)
    return ContainerConfig(sizeFraction, minLongEdge, minShortEdge, maxLongEdge, maxShortEdge)
}
