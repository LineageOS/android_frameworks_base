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

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.screencapture.common.ui.compose.ScreenCaptureContent
import com.android.systemui.screencapture.sharescreen.ui.viewmodel.ScreenCaptureShareScreenViewModel
import javax.inject.Inject

// Dimensions for system bitmap capture.
// Must match PREVIEW_WIDTH/PREVIEW_MAX_HEIGHT in ShareContentSelector.kt and ITEM_ICON_SIZE in
// ShareContentList.kt.
private val PREVIEW_WIDTH = 230.dp
private val PREVIEW_MAX_HEIGHT = 224.dp
private val ICON_SIZE = 24.dp

class LargeScreenCaptureShareScreenContent
@Inject
constructor(
    private val screenCaptureShareScreenViewModelFactory: ScreenCaptureShareScreenViewModel.Factory
) : ScreenCaptureContent {

    @Composable
    override fun Content() {
        val density = LocalDensity.current
        val thumbnailWidthPx = with(density) { PREVIEW_WIDTH.toPx().toInt() }
        val thumbnailHeightPx = with(density) { PREVIEW_MAX_HEIGHT.toPx().toInt() }
        val iconSizePx = with(density) { ICON_SIZE.toPx().toInt() }

        val screenCaptureShareScreenViewModel: ScreenCaptureShareScreenViewModel =
            rememberViewModel("ScreenCaptureShareScreenViewModel") {
                screenCaptureShareScreenViewModelFactory.create(
                    thumbnailWidthPx,
                    thumbnailHeightPx,
                    iconSizePx,
                )
            }

        if (!screenCaptureShareScreenViewModel.isUiVisible) {
            // Render nothing, the activity will finish itself when the async work is done.
            return
        }

        PreShareUI(shareScreenViewModel = screenCaptureShareScreenViewModel)
    }
}
