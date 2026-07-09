/*
 * Copyright (C) 2024 The Android Open Source Project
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

@file:Suppress("OverlyEagerCollectAsState")

package com.android.systemui.keyguard.ui.composable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.modifiers.height
import com.android.compose.modifiers.width
import com.android.systemui.Flags
import com.android.systemui.deviceentry.shared.model.BiometricMessage
import com.android.systemui.deviceentry.ui.binder.UdfpsAccessibilityOverlayBinder
import com.android.systemui.deviceentry.ui.view.UdfpsAccessibilityOverlay
import com.android.systemui.deviceentry.ui.viewmodel.AlternateBouncerUdfpsAccessibilityOverlayViewModel
import com.android.systemui.keyguard.ui.binder.AlternateBouncerUdfpsViewBinder
import com.android.systemui.keyguard.ui.view.DeviceEntryIconView
import com.android.systemui.keyguard.ui.viewmodel.AlternateBouncerDependencies
import com.android.systemui.keyguard.ui.viewmodel.AlternateBouncerMessageAreaViewModel
import com.android.systemui.keyguard.ui.viewmodel.AlternateBouncerUdfpsIconViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.log.TouchHandlingViewLogger
import com.android.systemui.res.R
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.Flow

@Composable
fun AlternateBouncer(
    alternateBouncerDependencies: AlternateBouncerDependencies,
    onHideAnimationFinished: () -> Unit,
    modifier: Modifier = Modifier,
    coroutineContext: CoroutineContext,
) {
    val alternateBouncerViewModel =
        rememberViewModel(
            traceName = "AlternateBouncerViewModel",
            coroutineContext = coroutineContext,
        ) {
            alternateBouncerDependencies.viewModelFactory.create()
        }
    val isVisible by
        alternateBouncerViewModel.isVisible.collectAsStateHelper(
            initial = true,
            context = coroutineContext,
        )
    val visibleState = remember { MutableTransitionState(false) }

    // Feeds the isVisible value to the MutableTransitionState used by AnimatedVisibility below.
    LaunchedEffect(isVisible) { visibleState.targetState = isVisible }

    // Watches the MutableTransitionState and calls onHideAnimationFinished when the fade out
    // animation is finished. This way the window view is removed from the view hierarchy only after
    // the fade out animation is complete.
    LaunchedEffect(visibleState.currentState, visibleState.isIdle, isVisible) {
        if (!visibleState.currentState && visibleState.isIdle && !isVisible) {
            onHideAnimationFinished()
        }
    }

    val udfpsIconLocation by
        alternateBouncerDependencies.udfpsIconViewModel.iconLocation.collectAsStateHelper(
            initial = null,
            context = coroutineContext,
        )
    // TODO(b/517111816): Currently, when the alternateBouncerHandlerThread flag is enabled,
    //   the alternate bouncer does not fade out. This is to avoid a flicker during the
    //   transition to the primary bouncer. b/517111816 tracks bringing the fade out animation back.
    AnimatedVisibility(
        visibleState = visibleState,
        enter = fadeIn(),
        exit = if (Flags.alternateBouncerHandlerThread()) ExitTransition.None else fadeOut(),
        modifier = modifier,
    ) {
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier =
                Modifier.background(color = Colors.AlternateBouncerBackgroundColor).pointerInput(
                    Unit
                ) {
                    detectTapGestures(onTap = { alternateBouncerViewModel.onTapped() })
                },
        ) {
            StatusMessage(
                viewModel = alternateBouncerDependencies.messageAreaViewModel,
                coroutineContext = coroutineContext,
            )
        }

        udfpsIconLocation?.let { udfpsLocation ->
            Box {
                DeviceEntryIcon(
                    viewModel = alternateBouncerDependencies.udfpsIconViewModel,
                    logger = alternateBouncerDependencies.logger,
                    modifier =
                        Modifier.width { udfpsLocation.width }
                            .height { udfpsLocation.height }
                            .fillMaxHeight()
                            .offset { IntOffset(x = udfpsLocation.left, y = udfpsLocation.top) },
                    coroutineContext = coroutineContext,
                )
            }

            UdfpsA11yOverlay(
                viewModel = alternateBouncerDependencies.udfpsAccessibilityOverlayViewModel.get(),
                modifier = Modifier.fillMaxHeight(),
                coroutineContext = coroutineContext,
            )
        }
    }
}

@Composable
private fun StatusMessage(
    viewModel: AlternateBouncerMessageAreaViewModel,
    modifier: Modifier = Modifier,
    coroutineContext: CoroutineContext,
) {
    val message: BiometricMessage? by
        viewModel.message.collectAsStateHelper(initial = null, context = coroutineContext)

    Crossfade(
        targetState = message,
        label = "Alternate Bouncer message",
        animationSpec = tween(),
        modifier = modifier,
    ) { biometricMessage ->
        biometricMessage?.let {
            Text(
                textAlign = TextAlign.Center,
                text = it.message ?: "",
                color = Colors.AlternateBouncerTextColor,
                fontSize = 18.sp,
                lineHeight = 24.sp,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 92.dp),
            )
        }
    }
}

@Composable
private fun DeviceEntryIcon(
    viewModel: AlternateBouncerUdfpsIconViewModel,
    logger: TouchHandlingViewLogger,
    modifier: Modifier = Modifier,
    coroutineContext: CoroutineContext,
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            val view =
                DeviceEntryIconView(context, null, logger = logger).apply {
                    id = R.id.alternate_bouncer_udfps_icon_view
                    contentDescription =
                        context.resources.getString(R.string.accessibility_fingerprint_label)
                }
            AlternateBouncerUdfpsViewBinder.bind(
                view = view,
                viewModel = viewModel,
                coroutineContext = coroutineContext,
            )
            view
        },
    )
}

/** TODO (b/353955910): Validate accessibility CUJs */
@Composable
private fun UdfpsA11yOverlay(
    viewModel: AlternateBouncerUdfpsAccessibilityOverlayViewModel,
    modifier: Modifier = Modifier,
    coroutineContext: CoroutineContext,
) {
    AndroidView(
        factory = { context ->
            val view =
                UdfpsAccessibilityOverlay(context).apply {
                    id = R.id.alternate_bouncer_udfps_accessibility_overlay
                }
            UdfpsAccessibilityOverlayBinder.bind(
                view = view,
                viewModel = viewModel,
                coroutineContext = coroutineContext,
            )
            view
        },
        modifier = modifier,
    )
}

private object Colors {
    val AlternateBouncerBackgroundColor: Color = Color.Black.copy(alpha = .66f)
    val AlternateBouncerTextColor: Color = Color.White
}

@Composable
private fun <T> Flow<T>.collectAsStateHelper(initial: T, context: CoroutineContext): State<T> {
    return if (Flags.alternateBouncerHandlerThread()) {
        this.collectAsState(initial = initial, context = context)
    } else {
        this.collectAsStateWithLifecycle(initialValue = initial, context = context)
    }
}
