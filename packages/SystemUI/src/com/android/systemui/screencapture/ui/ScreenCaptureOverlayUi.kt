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

@file:OptIn(ExperimentalFoundationApi::class)

package com.android.systemui.screencapture.ui

import android.graphics.Region
import android.view.Display
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.AndroidEmbeddedExternalSurface
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeGestures
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.android.compose.modifiers.thenIf
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.screencapture.record.camera.domain.model.CameraTooltip as CameraTooltipModel
import com.android.systemui.screencapture.record.camera.ui.viewmodel.ScreenCaptureCameraTransformationViewModel
import com.android.systemui.screencapture.record.camera.ui.viewmodel.ScreenCaptureCameraViewModel
import com.android.systemui.screencapture.record.smallscreen.ui.compose.CameraTooltip
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.sample

/**
 * Sample duration for the [android.view.ViewTreeObserver.OnComputeInternalInsetsListener] region
 * changes. Updating it every time causes an underlying binder to overflow the cache and cause a
 * crash.
 */
private val outsideRegionUpdateSampleDuration = 200.milliseconds

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenCaptureOverlayUi(
    cameraViewModelFactory: ScreenCaptureCameraViewModel.Factory,
    cameraTransformationViewModelFactory: ScreenCaptureCameraTransformationViewModel.Factory,
    cameraTouchableRegion: Region,
    tooltip: CameraTooltipModel,
    onDismissTooltip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        Camera(
            outTouchableRegion = cameraTouchableRegion,
            cameraViewModelFactory = cameraViewModelFactory,
            cameraTransformationViewModelFactory = cameraTransformationViewModelFactory,
            tooltip = tooltip,
            onDismissTooltip = onDismissTooltip,
            modifier = Modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Camera(
    outTouchableRegion: Region,
    cameraViewModelFactory: ScreenCaptureCameraViewModel.Factory,
    cameraTransformationViewModelFactory: ScreenCaptureCameraTransformationViewModel.Factory,
    tooltip: CameraTooltipModel,
    onDismissTooltip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val display: Display? = getDisplay()
    val viewModel =
        rememberViewModel("ScreenCaptureCameraViewModel") { cameraViewModelFactory.create() }
    LightLaunchedEffect(display, viewModel) {
        if (display != null) viewModel.onDisplayReady(display)
    }
    val surfaceSize = viewModel.surfaceSize?.let { IntSize(width = it.width, height = it.height) }
    val shouldShowCamera = viewModel.shouldShowCamera
    val shouldEmptyOutTouchableRegion = shouldShowCamera != true || surfaceSize == null
    ConditionalLaunchedEffect(shouldEmptyOutTouchableRegion) { outTouchableRegion.setEmpty() }
    if (shouldShowCamera != null && surfaceSize != null) {
        val transformationViewModel =
            rememberViewModel("ScreenCaptureCameraTransformationViewModel") {
                cameraTransformationViewModelFactory.create()
            }
        var windowBounds: Rect by remember { mutableStateOf(Rect.Zero) }
        transformationViewModel.OnUiBoundsChangedWithInsets(windowBounds)
        transformationViewModel.FillTouchableRegionInto(outTouchableRegion)
        ConditionalLaunchedEffect(!shouldEmptyOutTouchableRegion) {
            outTouchableRegion.set(transformationViewModel.touchableRegion)
        }

        Box(
            contentAlignment = Alignment.BottomEnd,
            modifier =
                modifier
                    .fillMaxSize()
                    .onGloballyPositioned { layoutCoordinates ->
                        windowBounds = layoutCoordinates.boundsInWindow()
                    }
                    .selfieTransformableModifier(
                        viewModel = transformationViewModel,
                        isEverywhere = true,
                    )
                    .showDebugIfNeeded(transformationViewModel),
        ) {
            val surfaceAlpha by
                animateFloatAsState(
                    targetValue = if (shouldShowCamera) 1f else 0f,
                    animationSpec = spring(stiffness = Spring.StiffnessHigh),
                )
            val sizeModifier =
                Modifier.fillMaxSmallDimension(windowBounds)
                    .aspectRatio(viewModel.outputStreamSize?.run { width.toFloat() / height } ?: 1f)
            AndroidEmbeddedExternalSurface(
                surfaceSize = surfaceSize,
                isOpaque = false,
                transform = transformationViewModel.surfaceTransformation,
                modifier = sizeModifier.graphicsLayer { alpha = surfaceAlpha },
            ) {
                onSurface { surface, width, height ->
                    viewModel.onSurfaceReady(surface = surface, width = width, height = height)
                    surface.onChanged { newWidth, newHeight ->
                        viewModel.onSurfaceReady(
                            surface = surface,
                            width = newWidth,
                            height = newHeight,
                        )
                    }
                    surface.onDestroyed { viewModel.onSurfaceDestroyed() }
                }
            }
            Spacer(
                modifier =
                    sizeModifier
                        .onGloballyPositioned { layoutCoordinates ->
                            val boundsInWindow = layoutCoordinates.boundsInWindow(false)
                            transformationViewModel.onSurfaceScreenBoundsUpdated(boundsInWindow)
                        }
                        .graphicsLayer {
                            translationX = transformationViewModel.offsetX
                            translationY = transformationViewModel.offsetY
                            rotationZ = transformationViewModel.rotation
                            scaleX = transformationViewModel.scale
                            scaleY = transformationViewModel.scale
                        }
                        .selfieTransformableModifier(
                            viewModel = transformationViewModel,
                            isEverywhere = false,
                        )
                        .thenIf(viewModel.areTapsSupported) {
                            Modifier.clickable(
                                interactionSource = null,
                                indication = null,
                                onClick = { viewModel.onSurfaceClicked() },
                            )
                        }
                        .thenIf(transformationViewModel.shouldShowTouchBounds) {
                            Modifier.background(Color.Green.copy(alpha = 0.5f))
                        }
            )
            Crossfade(targetState = tooltip, modifier = Modifier.fillMaxSize()) { currentTooltip ->
                if (currentTooltip is CameraTooltipModel.Visible) {
                    val paddingPx = with(LocalDensity.current) { 16.dp.roundToPx() }
                    CameraTooltip(
                        icon = currentTooltip.icon,
                        title = currentTooltip.title,
                        message = currentTooltip.message,
                        onDismiss = { onDismissTooltip() },
                        modifier =
                            Modifier.widthIn(max = 348.dp).graphicsLayer {
                                val position =
                                    transformationViewModel.calculateTooltipPosition(
                                        size.width.toInt(),
                                        size.height.toInt(),
                                        paddingPx,
                                    )
                                translationX = position.x
                                translationY = position.y
                            },
                    )
                }
            }
        }
    }
}

private fun Modifier.fillMaxSmallDimension(bounds: Rect): Modifier {
    return widthIn(max = 414.dp)
        .then(
            if (bounds.width > bounds.height) Modifier.fillMaxHeight() else Modifier.fillMaxWidth()
        )
}

private fun Modifier.selfieTransformableModifier(
    viewModel: ScreenCaptureCameraTransformationViewModel,
    isEverywhere: Boolean,
): Modifier {
    return if (isEverywhere == viewModel.transformableByTouchAnywhere) {
        transformable(viewModel.transformableState)
    } else {
        this
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun ScreenCaptureCameraTransformationViewModel.FillTouchableRegionInto(outRegion: Region) {
    LaunchedEffect(this, outRegion) {
        snapshotFlow { touchableRegion }
            .sample(outsideRegionUpdateSampleDuration)
            .onEach { outRegion.set(it) }
            .launchIn(this)
    }
}

@Composable
private fun ScreenCaptureCameraTransformationViewModel.OnUiBoundsChangedWithInsets(
    windowBounds: Rect
) {
    val insets: WindowInsets = WindowInsets.safeGestures
    val rotation: Int = LocalContext.current.display.rotation
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    SideEffect(this, windowBounds) { onUiBoundsChanged(uiBounds = windowBounds) }
    SideEffect(this, density, layoutDirection, windowBounds, insets, rotation) {
        onSafeGestureBoundsChanged(
            safeGestureBounds =
                Rect(
                    left = windowBounds.left + insets.getLeft(density, layoutDirection),
                    top = windowBounds.top + insets.getTop(density),
                    right = windowBounds.right - insets.getRight(density, layoutDirection),
                    bottom = windowBounds.bottom - insets.getBottom(density),
                ),
            safeGestureBoundsRotation = rotation,
        )
    }
}

private fun Modifier.showDebugIfNeeded(vm: ScreenCaptureCameraTransformationViewModel): Modifier {
    return if (vm.shouldShowTouchBounds) {
        drawWithContent {
            drawContent()
            val path = vm.touchableRegion.boundaryPath.asComposePath()
            drawPath(path = path, color = Color.Red, alpha = 0.2f)
        }
    } else {
        this
    }
}

@Composable
@ReadOnlyComposable
private fun getDisplay(): Display? =
    LocalContext.current.run {
        if (associatedDisplayId == Display.INVALID_DISPLAY) {
            null
        } else {
            display
        }
    }

/** Runs [action] if the [condition] is met. */
@Composable
private fun ConditionalLaunchedEffect(condition: Boolean, action: suspend () -> Unit) {
    LaunchedEffect(condition) {
        if (condition) {
            action()
        }
    }
}

@Composable
private fun LightLaunchedEffect(key1: Any?, key2: Any?, action: () -> Unit) {
    DisposableEffect(key1, key2) {
        action()
        onDispose {}
    }
}
