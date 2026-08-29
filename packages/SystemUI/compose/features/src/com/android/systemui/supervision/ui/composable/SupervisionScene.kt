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
package com.android.systemui.supervision.ui.composable

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.SimpleColorFilter
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.ui.composable.Scene
import com.android.systemui.supervision.ui.viewmodel.SupervisionUserActionsViewModel
import com.android.systemui.supervision.ui.viewmodel.SupervisionViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

@SysUISingleton
class SupervisionScene
@Inject
constructor(
    private val viewModelFactory: SupervisionViewModel.Factory,
    private val actionsViewModelFactory: SupervisionUserActionsViewModel.Factory,
) : ExclusiveActivatable(), Scene {
    override val key = Scenes.Supervision

    private val actionsViewModel: SupervisionUserActionsViewModel = actionsViewModelFactory.create()

    override val userActions: Flow<Map<UserAction, UserActionResult>> = actionsViewModel.actions
    override val userActionsInitialized = actionsViewModel.actionsInitialized

    override val alwaysCompose: Boolean = false

    override suspend fun onActivated() {
        actionsViewModel.activate()
    }

    @Composable
    override fun ContentScope.Content(modifier: Modifier) {
        val viewModel = rememberViewModel("SupervisionScene") { viewModelFactory.create() }

        Box(
            modifier =
                modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier.padding(top = 160.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Render Lottie Icon
                viewModel.lottieResId?.let { resId ->
                    val composition by
                        rememberLottieComposition(LottieCompositionSpec.RawRes(resId))
                    val progress by
                        animateLottieCompositionAsState(composition = composition, iterations = 1)
                    val dynamicProperties =
                        rememberLottieDynamicProperties(
                            rememberLottieDynamicProperty(
                                property = LottieProperty.COLOR_FILTER,
                                value =
                                    SimpleColorFilter(MaterialTheme.colorScheme.onSurface.toArgb()),
                                keyPath = arrayOf("**"),
                            )
                        )

                    LottieAnimation(
                        composition = composition,
                        progress = { progress },
                        dynamicProperties = dynamicProperties,
                        modifier = Modifier.height(200.dp),
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                Button(onClick = { viewModel.onUnlockClicked() }) {
                    Text(stringResource(R.string.supervision_bonus_time_button))
                }
            }
        }
    }
}
