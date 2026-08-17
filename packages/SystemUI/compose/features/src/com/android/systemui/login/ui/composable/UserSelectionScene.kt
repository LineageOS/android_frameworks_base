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

package com.android.systemui.login.ui.composable

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.compose.layout.calculateContainerLayout
import com.android.compose.layout.containerConfig
import com.android.compose.layout.containerize
import com.android.systemui.bouncer.ui.BouncerColors.bouncerContainerColor
import com.android.systemui.bouncer.ui.BouncerColors.surfaceColor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.login.ui.viewmodel.UserSelectionUserActionsViewModel
import com.android.systemui.login.ui.viewmodel.UserSelectionViewModel
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.ui.composable.Scene
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

/**
 * The user selection scene shows a list of OS level users available for logging into, as well as
 * buttons that can be used for creating a new user or starting a guest session.
 *
 * This scene is displayed by SystemUI when the device is running as the headless system user (HSU).
 * Considering that the HSU can never be in a locked state, this scene is not considered part of
 * keyguard.
 *
 * TODO(b/530817759): Complement this class with the basic UI logic for this scene.
 */
@SysUISingleton
class UserSelectionScene
@Inject
constructor(
    private val viewModelFactory: UserSelectionViewModel.Factory,
    private val actionsViewModelFactory: UserSelectionUserActionsViewModel.Factory,
) : ExclusiveActivatable(), Scene {
    override val key = Scenes.UserSelection

    private val actionsViewModel: UserSelectionUserActionsViewModel by lazy {
        actionsViewModelFactory.create()
    }

    override val userActions: Flow<Map<UserAction, UserActionResult>> = actionsViewModel.actions
    override val userActionsInitialized = actionsViewModel.actionsInitialized

    override val alwaysCompose: Boolean = false

    override suspend fun onActivated(): Nothing {
        actionsViewModel.activate()
    }

    @Composable
    override fun ContentScope.Content(modifier: Modifier) {
        val viewModel: UserSelectionViewModel =
            rememberViewModel("UserSelectionScene-viewModel") { viewModelFactory.create() }
        UserSelectionScene(viewModel = viewModel, modifier = modifier)
    }
}

@Composable
private fun UserSelectionScene(viewModel: UserSelectionViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val isBlurSupported = viewModel.isBlurCurrentlySupported

    val containerLayout = calculateContainerLayout()
    val isContainerized = containerLayout != null

    // Background color used for the container (for the containerized layout) or for the full-screen
    // (for the non-containerized case).
    val containerBackgroundColor =
        remember(config, isBlurSupported, isContainerized) {
            Color(
                if (isContainerized) {
                    context.bouncerContainerColor(isBlurSupported)
                } else {
                    context.surfaceColor(isBlurSupported)
                }
            )
        }

    val containerShape = if (isContainerized) MaterialTheme.shapes.extraLarge else RectangleShape

    Box(
        modifier
            .then(
                if (isContainerized) {
                    Modifier.containerize(containerConfig(), containerLayout)
                } else {
                    Modifier.fillMaxSize()
                }
            )
            .background(color = containerBackgroundColor, shape = containerShape)
    )
}
