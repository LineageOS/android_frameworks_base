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

package com.android.systemui.bouncer.ui.composable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.android.systemui.bouncer.ui.viewmodel.FaceAuthRetryButtonViewModel
import com.android.systemui.bouncer.ui.viewmodel.FaceAuthRetryButtonViewModel.VisualState
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R

@Composable
fun FaceAuthRetryButton(
    viewModelFactory: FaceAuthRetryButtonViewModel.Factory,
    isOnWallpaperBackground: Boolean,
    modifier: Modifier = Modifier,
) {
    val viewModel = rememberViewModel("FaceAuthRetryButton#viewModel") { viewModelFactory.create() }
    AnimatedVisibility(
        visible = viewModel.isVisible,
        modifier = modifier,
        enter = EnterTransition.None,
        exit = fadeOut(),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            RetryButton(
                onClick = viewModel::onClicked,
                isEnabled = viewModel.isEnabled,
                visualState = viewModel.visualState,
                modifier = Modifier.size(40.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))
            RetryHintText(
                // The hint should be shown only if the button is enabled.
                isVisible = viewModel.isEnabled,
                isOnWallpaperBackground = isOnWallpaperBackground,
            )
        }
    }
}

@Composable
private fun RetryButton(
    onClick: () -> Unit,
    isEnabled: Boolean,
    visualState: VisualState,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        FilledTonalIconButton(
            onClick = onClick,
            modifier = Modifier.fillMaxSize(),
            enabled = isEnabled,
            colors =
                IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    disabledContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
        ) {
            Icon(
                imageVector = ImageVector.vectorResource(id = R.drawable.ic_face_filled),
                contentDescription = stringResource(R.string.retry_unlock_with_face_button),
            )
            if (visualState == VisualState.FACE_AUTH_RUNNING) {
                CircularProgressIndicator(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 3.dp,
                )
            }
        }
    }
}

@Composable
private fun RetryHintText(
    isVisible: Boolean,
    isOnWallpaperBackground: Boolean,
    modifier: Modifier = Modifier,
) {
    val color =
        if (isOnWallpaperBackground) {
            Color.White
        } else {
            MaterialTheme.colorScheme.onSurface
        }
    val density = LocalDensity.current
    val shadow =
        if (isOnWallpaperBackground) {
            val blurPx = with(density) { 2.dp.toPx() }
            val offsetPx = with(density) { 0.6.dp.toPx() }
            Shadow(
                color = Color.Black.copy(alpha = 0.75f),
                offset = Offset(offsetPx, offsetPx),
                blurRadius = blurPx,
            )
        } else {
            null
        }
    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.retry_unlock_with_face_button),
            style =
                MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    shadow = shadow,
                ),
            color = color,
        )
    }
}
