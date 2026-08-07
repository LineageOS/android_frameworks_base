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

@file:OptIn(ExperimentalMaterial3Api::class)

package com.android.systemui.scene.ui.composable

import android.annotation.SuppressLint
import androidx.annotation.RawRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R
import com.android.systemui.scene.ui.composable.DualShadeEducationalTooltip.Dimensions.DefaultPadding
import com.android.systemui.scene.ui.viewmodel.DualShadeEducationalTooltipsViewModel
import com.android.systemui.util.ui.compose.LottieColorUtils

@Composable
fun DualShadeEducationalTooltips(
    viewModelFactory: DualShadeEducationalTooltipsViewModel.Factory,
    onImportantForAccessibilityChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = rememberViewModel("DualShadeEducationalTooltips") { viewModelFactory.create() }

    val isImportant = viewModel.isImportantForAccessibility
    LaunchedEffect(isImportant) { onImportantForAccessibilityChange(isImportant) }

    val tooltipToShow = viewModel.visibleTooltip

    // Cache the last non-null tooltip state, so it remains visible during animations.
    var visibleTooltip by remember { mutableStateOf(tooltipToShow) }
    if (tooltipToShow != null) {
        visibleTooltip = tooltipToShow
    }

    val isSettingAvailable =
        booleanResource(com.android.settingslib.R.bool.config_useDualShadeSetting)
    val actionButtonText =
        if (isSettingAvailable) stringResource(id = R.string.qs_edit_settings) else null

    Layout(
        content = {
            AnchoredTooltip(
                isVisible = tooltipToShow != null,
                message = visibleTooltip?.message,
                illustrationId = visibleTooltip?.illustration,
                onShown = visibleTooltip?.onShown,
                onDismissed = visibleTooltip?.onDismissed,
                actionButtonText = actionButtonText,
                onActionButtonClick = visibleTooltip?.onActionButtonClick,
            )
        },
        modifier = modifier.fillMaxSize(),
    ) { measurables, constraints ->
        check(measurables.size == 1)
        val placeable =
            measurables[0].measure(
                Constraints.fixed(
                    width = visibleTooltip?.anchorBounds?.width ?: 0,
                    height = visibleTooltip?.anchorBounds?.height ?: 0,
                )
            )
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeable.place(
                x = visibleTooltip?.anchorBounds?.left ?: 0,
                y = visibleTooltip?.anchorBounds?.top ?: 0,
            )
        }
    }
}

@SuppressLint("ConfigurationScreenWidthHeight")
@Composable
private fun AnchoredTooltip(
    isVisible: Boolean,
    @StringRes message: Int?,
    @RawRes illustrationId: Int?,
    onShown: (() -> Unit)?,
    onDismissed: (() -> Unit)?,
    actionButtonText: String?,
    onActionButtonClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val layoutDirection = LocalLayoutDirection.current
    val tooltipState = rememberTooltipState(initialIsVisible = false, isPersistent = true)
    // Invalidates the illustration cache when relevant configuration changes.
    // The dynamic directories currently used:
    // res/raw (compact portrait),
    // res/raw-land (compact landscape),
    // res/raw-land-sw600dp (unfolded foldables in any orientation, or tablets in portrait),
    // res/raw-land-sw600dp-w1000dp (tablets in landscape).
    val cacheKey =
        with(LocalConfiguration.current) {
            "resId${illustrationId}_or${orientation}_sw${smallestScreenWidthDp}_w$screenWidthDp"
        }
    val lottieComposition =
        key(cacheKey) {
            illustrationId?.let { resId ->
                rememberLottieComposition(
                    spec = LottieCompositionSpec.RawRes(resId),
                    cacheKey = cacheKey,
                )
            }
        }

    LaunchedEffect(isVisible) {
        if (isVisible) {
            onShown?.invoke()
            tooltipState.show()
        } else {
            tooltipState.dismiss()
        }
    }

    val density = LocalDensity.current
    val caretHeight = with(density) { TooltipDefaults.caretSize.height.roundToPx() }
    val gapBetweenCaretAndAnchor = with(density) { 2.dp.roundToPx() }
    val displayCutoutTop = WindowInsets.displayCutout.getTop(density)

    TooltipBox(
        positionProvider =
            remember(caretHeight, gapBetweenCaretAndAnchor, displayCutoutTop) {
                object : PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize,
                    ): IntOffset {
                        return IntOffset(
                            x =
                                if (anchorBounds.left + popupContentSize.width < windowSize.width) {
                                    anchorBounds.left
                                } else {
                                    anchorBounds.left -
                                        (popupContentSize.width - anchorBounds.width)
                                },
                            y =
                                (anchorBounds.bottom + gapBetweenCaretAndAnchor + caretHeight)
                                    .coerceAtLeast(displayCutoutTop),
                        )
                    }
                }
            },
        tooltip = {
            RichTooltip(
                caretShape = TooltipDefaults.caretShape(),
                shape = RoundedCornerShape(size = DefaultPadding),
                shadowElevation = 2.dp,
                action = {
                    Row(modifier = Modifier.fillMaxWidth().padding(all = DefaultPadding)) {
                        if (actionButtonText != null) {
                            OutlinedButton(onClick = { onActionButtonClick?.invoke() }) {
                                Text(text = actionButtonText)
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Button(onClick = { onDismissed?.invoke() }) {
                            Text(text = stringResource(id = R.string.close_dialog_button))
                        }
                    }
                },
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.padding(horizontal = DefaultPadding).padding(top = 32.dp),
                ) {
                    Text(
                        text = message?.let { stringResource(it) } ?: "",
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    if (lottieComposition != null) {
                        LottieAnimation(
                            composition = lottieComposition.value,
                            iterations = LottieConstants.IterateForever,
                            dynamicProperties =
                                LottieColorUtils.getDynamicProperties(
                                    includeMaterialColorProperties = true
                                ),
                            modifier =
                                Modifier.fillMaxWidth().aspectRatio(2f).graphicsLayer {
                                    // Flips the animation horizontally in RTL layouts.
                                    scaleX = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
                                },
                        )
                    }
                }
            }
        },
        state = tooltipState,
        onDismissRequest = onDismissed,
        enableUserInput = false,
        modifier = modifier,
    ) {
        Spacer(modifier = Modifier.fillMaxSize())
    }
}

object DualShadeEducationalTooltip {
    object Dimensions {
        val DefaultPadding = 16.dp
    }
}
