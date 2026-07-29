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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LocalRippleThemeConfiguration
import androidx.compose.material3.RippleDefaults.InsetFocusRingRippleThemeConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.systemui.screencapture.sharescreen.ui.viewmodel.ScreenCaptureShareScreenViewModel

/** Constants for layout constraints (system and component levels). */
private val SIDE_PADDING_32 = 32.dp
private val SIDE_PADDING_72 = 72.dp

private val INTERNAL_PADDING_16 = 16.dp
private val INTERNAL_GAP_16 = 16.dp

private val MODAL_MAX_WIDTH_456 = 456.dp
private val MODAL_MAX_WIDTH_600 = 600.dp

private val LIST_WIDTH_48 = 48.dp
private val LIST_WIDTH_112 = 112.dp
private val LIST_WIDTH_200 = 200.dp

private val PREVIEW_WIDTH_296 = 296.dp
internal val PREVIEW_WIDTH_352 = 352.dp

private val BREAKPOINT_520 = 520.dp
private val BREAKPOINT_600 = 600.dp
private val BREAKPOINT_744 = 744.dp

/** Main component for the screen share UI. */
@Composable
fun PreShareUI(shareScreenViewModel: ScreenCaptureShareScreenViewModel) {
    // TODO(b/507561771): The M3 focus ring config will be removed after the flag is enabled
    CompositionLocalProvider(
        LocalRippleThemeConfiguration provides InsetFocusRingRippleThemeConfiguration
    ) {
        BoxWithConstraints(
            contentAlignment = Alignment.TopCenter,
            modifier =
                Modifier.fillMaxSize().padding(top = 16.dp).semantics {
                    testTagsAsResourceId = true
                },
        ) {
            val responsiveSpec = calculateResponsiveSpec(maxWidth)

            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier =
                    Modifier.padding(horizontal = responsiveSpec.horizontalPadding)
                        .widthIn(min = 322.dp, max = responsiveSpec.modalMaxWidth)
                        .fillMaxWidth()
                        .semantics { isTraversalGroup = true },
            ) {
                val categoryViewModel = shareScreenViewModel.currentCategoryViewModel

                PreShareToolbar(
                    shareScreenViewModel = shareScreenViewModel,
                    expanded = true,
                    onCloseClick = { shareScreenViewModel.onCloseClicked() },
                    shareButtonEnabled = categoryViewModel.selectedItemViewModel.value != null,
                    modifier = Modifier.semantics { traversalIndex = -1f },
                )
                ShareContentSelector(
                    shareScreenViewModel = shareScreenViewModel,
                    listWidth = responsiveSpec.listWidth,
                    previewWidth = responsiveSpec.previewWidth,
                    showLabels = responsiveSpec.showLabels,
                )
            }
        }
    }
}

private data class ResponsiveSpec(
    val horizontalPadding: Dp,
    val modalMaxWidth: Dp,
    val listWidth: Dp,
    val previewWidth: Dp,
    val showLabels: Boolean,
)

@Composable
private fun calculateResponsiveSpec(windowWidth: Dp): ResponsiveSpec {
    return when {
        windowWidth <= BREAKPOINT_520 -> {
            // Tier 1: Smallest range. Fluid preview.
            ResponsiveSpec(
                horizontalPadding = SIDE_PADDING_32,
                modalMaxWidth = Dp.Unspecified,
                listWidth = LIST_WIDTH_48,
                previewWidth =
                    windowWidth -
                        (SIDE_PADDING_32 * 2) -
                        (INTERNAL_PADDING_16 * 2) -
                        LIST_WIDTH_48 -
                        INTERNAL_GAP_16,
                showLabels = false,
            )
        }
        windowWidth < BREAKPOINT_600 -> {
            // Tier 2: Mid-compact range. Locked modal width.
            ResponsiveSpec(
                horizontalPadding = (windowWidth - MODAL_MAX_WIDTH_456) / 2,
                modalMaxWidth = MODAL_MAX_WIDTH_456,
                listWidth = LIST_WIDTH_112,
                previewWidth = PREVIEW_WIDTH_296,
                showLabels = true,
            )
        }
        windowWidth < BREAKPOINT_744 -> {
            // Tier 3: Transition growth range. Linear interpolation.
            val growthProgress = (windowWidth - BREAKPOINT_600) / (BREAKPOINT_744 - BREAKPOINT_600)
            ResponsiveSpec(
                horizontalPadding = SIDE_PADDING_72,
                modalMaxWidth = Dp.Unspecified,
                listWidth = LIST_WIDTH_112 + ((LIST_WIDTH_200 - LIST_WIDTH_112) * growthProgress),
                previewWidth =
                    PREVIEW_WIDTH_296 + ((PREVIEW_WIDTH_352 - PREVIEW_WIDTH_296) * growthProgress),
                showLabels = true,
            )
        }
        else -> {
            // Tier 4: Large Screen range. Locked modal width.
            ResponsiveSpec(
                horizontalPadding = (windowWidth - MODAL_MAX_WIDTH_600) / 2,
                modalMaxWidth = MODAL_MAX_WIDTH_600,
                listWidth = LIST_WIDTH_200,
                previewWidth = PREVIEW_WIDTH_352,
                showLabels = true,
            )
        }
    }
}
