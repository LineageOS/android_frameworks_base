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

import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.android.compose.modifiers.height
import com.android.compose.modifiers.width
import com.android.systemui.Flags
import com.android.systemui.bouncer.domain.interactor.AlternateBouncerInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.deviceentry.shared.model.BiometricMessage
import com.android.systemui.deviceentry.ui.binder.UdfpsAccessibilityOverlayBinder
import com.android.systemui.deviceentry.ui.view.UdfpsAccessibilityOverlay
import com.android.systemui.deviceentry.ui.viewmodel.AlternateBouncerUdfpsAccessibilityOverlayViewModel
import com.android.systemui.keyguard.ui.binder.AlternateBouncerUdfpsViewBinder
import com.android.systemui.keyguard.ui.view.DeviceEntryIconView
import com.android.systemui.keyguard.ui.viewmodel.AlternateBouncerDependencies
import com.android.systemui.keyguard.ui.viewmodel.AlternateBouncerMessageAreaViewModel
import com.android.systemui.keyguard.ui.viewmodel.AlternateBouncerUdfpsIconViewModel
import com.android.systemui.keyguard.ui.viewmodel.DeviceEntryOverlayViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.log.TouchHandlingViewLogger
import com.android.systemui.res.R
import dagger.Lazy
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@SysUISingleton
class AlternateBouncerOverlay
@Inject
constructor(
    private val alternateBouncerDependencies: AlternateBouncerDependencies,
    alternateBouncerInteractor: Lazy<AlternateBouncerInteractor>,
) : DeviceEntryOverlay {

    override val windowState: Flow<OverlayWindowState> =
        alternateBouncerInteractor.get().isVisible.map { isVisible ->
            OverlayWindowState(shouldAddWindow = isVisible, shouldConsumeTouches = true)
        }
    override val order: Int = Int.MIN_VALUE
    override val enter: EnterTransition = fadeIn()
    // TODO(b/517111816): Currently, when the alternateBouncerHandlerThread flag is enabled,
    //   the alternate bouncer does not fade out. This is to avoid a flicker during the
    //   transition to the primary bouncer. b/517111816 tracks bringing the fade out animation back.
    override val exit: ExitTransition
        get() = if (Flags.alternateBouncerHandlerThread()) ExitTransition.None else fadeOut()

    override val viewModelFactory: DeviceEntryOverlayViewModel.Factory
        get() = alternateBouncerDependencies.viewModelFactory

    @Composable
    override fun Content(
        modifier: Modifier,
        viewModel: DeviceEntryOverlayViewModel,
        coroutineContext: CoroutineContext,
    ) {
        AlternateBouncerContent(
            alternateBouncerDependencies = alternateBouncerDependencies,
            modifier = modifier,
            coroutineContext = coroutineContext,
        )
    }
}

@Composable
fun AlternateBouncerContent(
    alternateBouncerDependencies: AlternateBouncerDependencies,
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

    val udfpsIconLocation by
        alternateBouncerDependencies.udfpsIconViewModel.iconLocation.collectAsStateHelper(
            initial = null,
            context = coroutineContext,
        )

    Box(
        contentAlignment = Alignment.TopCenter,
        modifier =
            modifier
                .fillMaxSize()
                .background(color = Colors.AlternateBouncerBackgroundColor)
                .pointerInput(Unit) {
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

@Composable
private fun StatusMessage(
    modifier: Modifier = Modifier,
    viewModel: AlternateBouncerMessageAreaViewModel,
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
    modifier: Modifier = Modifier,
    viewModel: AlternateBouncerUdfpsIconViewModel,
    logger: TouchHandlingViewLogger,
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
    modifier: Modifier = Modifier,
    viewModel: AlternateBouncerUdfpsAccessibilityOverlayViewModel,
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
