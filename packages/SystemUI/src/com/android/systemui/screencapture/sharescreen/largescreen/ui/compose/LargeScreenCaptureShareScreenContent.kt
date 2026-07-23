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

package com.android.systemui.screencapture.sharescreen.largescreen.ui.compose

import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.screencapture.common.ScreenCaptureUi
import com.android.systemui.screencapture.common.ui.compose.ScreenCaptureContent
import com.android.systemui.screencapture.sharescreen.ui.viewmodel.ScreenCaptureShareScreenViewModel
import com.android.systemui.screencapture.ui.LocalShareScreenActivity
import com.android.systemui.screencapture.ui.ShareScreenActivity
import com.android.systemui.screencapture.ui.viewmodel.ScreenCaptureUiDialogVisibilityState
import javax.inject.Inject

// Dimensions for system bitmap capture.
// Must match PREVIEW_WIDTH_352 in PreShareUI.kt, PREVIEW_MAX_HEIGHT in ShareContentSelector.kt
// and ICON_CONTAINER_SIZE in ShareContentList.kt.
private val PREVIEW_WIDTH = 352.dp
private val PREVIEW_MAX_HEIGHT = 224.dp
// The bounding box for item icons.
private val ICON_CONTAINER_SIZE = 24.dp

private val EMPHASIZED_DECELERATE = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
private val STANDARD_EASING = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
private val STANDARD_ACCELERATE = CubicBezierEasing(0.3f, 0.0f, 1.0f, 1.0f)

class LargeScreenCaptureShareScreenContent
@Inject
constructor(
    @param:ScreenCaptureUi
    private val visibilityTransition: Transition<ScreenCaptureUiDialogVisibilityState>,
    private val screenCaptureShareScreenViewModelFactory: ScreenCaptureShareScreenViewModel.Factory,
) : ScreenCaptureContent {

    @Composable
    override fun Content() {
        val density = LocalDensity.current
        val thumbnailWidthPx = with(density) { PREVIEW_WIDTH.toPx().toInt() }
        val thumbnailHeightPx = with(density) { PREVIEW_MAX_HEIGHT.toPx().toInt() }
        val iconSizePx = with(density) { ICON_CONTAINER_SIZE.toPx().toInt() }

        val screenCaptureShareScreenViewModel: ScreenCaptureShareScreenViewModel =
            rememberViewModel("ScreenCaptureShareScreenViewModel") {
                screenCaptureShareScreenViewModelFactory.create(
                    thumbnailWidthPx,
                    thumbnailHeightPx,
                    iconSizePx,
                )
            }

        val activity = LocalShareScreenActivity.current
        val inputModeManager = LocalInputModeManager.current

        // Enable keyboard events to start sharing, when a share item is selected (by
        // mouse/touch/keyboard). By default, compose handles keyboard and mouse/touch
        // focus separately, hence we need to explicitly handle keyboard events here.
        //
        // Also we use a DisposableEffect to manage the lifecycle of the global key listener.
        // It registers the key listener once when this screen is composed, and cleans it up
        // when this screen leaves the composition. Otherwise this will run on every compose (e.g.
        // visibility changes, orientation changes).
        DisposableEffect(screenCaptureShareScreenViewModel) {
            activity?.setKeyListener(
                object : ShareScreenActivity.ActivityKeyListener {
                    override fun onKeyEvent(event: KeyEvent): Boolean {
                        // Only intercept hardware ENTER key events globally if we are in Touch Mode
                        // (when keyboard focus is not active on other elements like the Close
                        // button).
                        // This covers the UX where user selects an item by mouse or touch and then
                        // presses the hardware ENTER key.
                        if (inputModeManager.inputMode != InputMode.Touch) {
                            return false
                        }
                        val isEnter =
                            event.keyCode == KeyEvent.KEYCODE_ENTER ||
                                event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                                event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                        if (event.action == KeyEvent.ACTION_UP && isEnter && !event.isCanceled) {
                            val categoryViewModel =
                                screenCaptureShareScreenViewModel.currentCategoryViewModel
                            if (categoryViewModel.selectedItemViewModel.value != null) {
                                screenCaptureShareScreenViewModel.onShareClicked()
                                return true
                            }
                        }
                        return false
                    }
                }
            )
            onDispose { activity?.setKeyListener(null) }
        }

        val initialOffsetPx = with(density) { 40.dp.roundToPx() }
        val targetOffsetPx = with(density) { 20.dp.roundToPx() }

        visibilityTransition.AnimatedVisibility(
            visible = { it.shouldShowToolbar },
            enter =
                slideInVertically(
                    animationSpec = tween(durationMillis = 300, easing = EMPHASIZED_DECELERATE),
                    initialOffsetY = { initialOffsetPx },
                ) + fadeIn(animationSpec = tween(durationMillis = 300, easing = STANDARD_EASING)),
            exit =
                slideOutVertically(
                    animationSpec = tween(durationMillis = 150, easing = STANDARD_ACCELERATE),
                    targetOffsetY = { targetOffsetPx },
                ) +
                    fadeOut(
                        animationSpec = tween(durationMillis = 150, easing = STANDARD_ACCELERATE)
                    ),
        ) {
            PreShareUI(shareScreenViewModel = screenCaptureShareScreenViewModel)
        }
    }
}
