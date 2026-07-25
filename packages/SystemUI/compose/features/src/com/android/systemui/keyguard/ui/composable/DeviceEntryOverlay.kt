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

package com.android.systemui.keyguard.ui.composable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.Flags
import com.android.systemui.keyguard.ui.viewmodel.DeviceEntryOverlayRequest
import com.android.systemui.keyguard.ui.viewmodel.DeviceEntryOverlayViewModel
import com.android.systemui.lifecycle.rememberViewModel
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.flow.Flow

/**
 * Represents a full screen device entry overlay that can be added by DeviceEntryWindowViewBinder.
 */
interface DeviceEntryOverlay {
    /** See [OverlayWindowState]. */
    val windowState: Flow<OverlayWindowState>

    /**
     * Priority order for stacking inside the window container. Overlays with lower values are
     * rendered underneath overlays with higher values.
     */
    val order: Int
        get() = 0

    /**
     * Optional enter transition for the entire [Overlay] when
     * [DeviceEntryOverlayViewModel.visibilityRequest] is [DeviceEntryOverlayRequest.SHOW].
     */
    val enter: EnterTransition
        get() = EnterTransition.None

    /**
     * Optional exit transition for the entire [Overlay] when
     * [DeviceEntryOverlayViewModel.visibilityRequest] is [DeviceEntryOverlayRequest.DISMISS].
     */
    val exit: ExitTransition
        get() = ExitTransition.None

    /** View-model that drives the UI [Content]. */
    val viewModelFactory: DeviceEntryOverlayViewModel.Factory

    /** Content rendered inside the overlay's animated container (see [Overlay]). */
    @Composable
    fun Content(
        modifier: Modifier,
        viewModel: DeviceEntryOverlayViewModel,
        coroutineContext: CoroutineContext,
    )
}

/**
 * Renders the overlay inside an [AnimatedVisibility] container. Automatically manages the
 * visibility transition state based on [DeviceEntryOverlayViewModel.visibilityRequest], animating
 * in when requested and invoking [onHideOverlayFinished] once the exit animation completes and the
 * overlay is completely hidden.
 *
 * @param onHideOverlayFinished Callback invoked when this overlay completes its exit transition and
 *   is completely hidden.
 * @param coroutineContext Coroutine context used for flow collection inside Compose.
 * @param modifier Modifier applied to the outer [AnimatedVisibility] container.
 */
@Composable
fun DeviceEntryOverlay.Overlay(
    modifier: Modifier = Modifier,
    onHideOverlayFinished: () -> Unit,
    coroutineContext: CoroutineContext = EmptyCoroutineContext,
) {
    val viewModel =
        rememberViewModel(
            traceName = "DeviceEntryOverlayViewModel",
            coroutineContext = coroutineContext,
        ) {
            viewModelFactory.create()
        }

    val currentRequest = viewModel.visibilityRequest
    val showOverlay = (currentRequest == DeviceEntryOverlayRequest.SHOW)

    // Initialize visibility transition state to hidden (false).
    // Setting targetState = showOverlay triggers the enter and exit animations.
    val visibilityTransitionState = remember { MutableTransitionState(initialState = false) }
    visibilityTransitionState.targetState = showOverlay

    // Invoke onHideOverlayFinished once the exit transition reaches idle at hidden (0 alpha).
    LaunchedEffect(
        visibilityTransitionState.isIdle,
        visibilityTransitionState.currentState,
        showOverlay,
    ) {
        if (
            visibilityTransitionState.isIdle &&
                !visibilityTransitionState.currentState &&
                !showOverlay
        ) {
            onHideOverlayFinished()
        }
    }

    AnimatedVisibility(
        visibleState = visibilityTransitionState,
        enter = enter,
        exit = exit,
        modifier = modifier,
        content = {
            Content(viewModel = viewModel, coroutineContext = coroutineContext, modifier = modifier)
        },
    )
}

/** Helper to collect flow on the appropriate thread depending on flag configuration. */
@Composable
fun <T> Flow<T>.collectAsStateHelper(
    initial: T,
    context: CoroutineContext,
): androidx.compose.runtime.State<T> {
    return if (Flags.alternateBouncerHandlerThread()) {
        collectAsStateWithLifecycle(initialValue = initial, context = context)
    } else {
        collectAsStateWithLifecycle(initialValue = initial)
    }
}

/** Window requirements and configuration for a specific [DeviceEntryOverlay]. */
data class OverlayWindowState(
    /**
     * Whether the window should be added for this overlay. When true, the window should show
     * immediately. When false, the window should only be removed after all overlay exit animations
     * have finished.
     */
    val shouldAddWindow: Boolean = false,
    /**
     * Whether this overlay requires touch interception. When true, the window will intercept
     * touches. When false, the window will allow touches to pass through to underlying windows.
     * Should only be used if [shouldAddWindow] is true.
     */
    val shouldConsumeTouches: Boolean = false,
)
