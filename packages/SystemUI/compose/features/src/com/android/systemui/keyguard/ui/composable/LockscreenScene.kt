/*
 * Copyright (C) 2023 The Android Open Source Project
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

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.compose.animation.scene.animateContentDpAsState
import com.android.compose.animation.scene.animateContentFloatAsState
import com.android.systemui.common.ui.compose.RecompositionScope
import com.android.systemui.common.ui.compose.windowinsets.LocalScreenCornerRadius
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.keyguard.ui.viewmodel.LockscreenUserActionsViewModel
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.notifications.ui.composable.Notifications
import com.android.systemui.qs.shared.ui.QuickSettings
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.TransitionKeys.ToAlwaysOnDisplay
import com.android.systemui.scene.ui.composable.Scene
import dagger.Lazy
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

/** The lock screen scene shows when the device is locked. */
@SysUISingleton
class LockscreenScene
@Inject
constructor(
    actionsViewModelFactory: LockscreenUserActionsViewModel.Factory,
    private val lockscreenContent: Lazy<LockscreenContent>,
) : ExclusiveActivatable(), Scene {
    override val key = Scenes.Lockscreen

    private val actionsViewModel: LockscreenUserActionsViewModel by lazy {
        actionsViewModelFactory.create()
    }

    override val userActions: Flow<Map<UserAction, UserActionResult>> = actionsViewModel.actions
    override val userActionsInitialized = actionsViewModel.actionsInitialized

    override val alwaysCompose: Boolean = false

    override suspend fun onActivated() {
        actionsViewModel.activate()
    }

    @Composable
    override fun ContentScope.Content(modifier: Modifier) {
        LockscreenScene(
            lockscreenContent = lockscreenContent,
            // TODO(b/393516240): Use the same sysuiResTag() as views instead.
            modifier = modifier.testTag(key.rootElementKey.testTag),
        )
    }
}

@Composable
private fun ContentScope.LockscreenScene(
    lockscreenContent: Lazy<LockscreenContent>,
    modifier: Modifier = Modifier,
) {
    RecompositionScope {
        // Reading layoutState.currentTransition will cause the code in this lambda to recompose
        // every time that a transition starts or ends. To avoid causing a recomposition for the
        // rest of the parent composable, we isolate it inside a RecomposeScope.
        val targetTilesSquishiness =
            if (layoutState.currentTransition?.key == ToAlwaysOnDisplay) {
                // When transitioning to AOD, avoid squishing the tiles. They should remain in place
                // and fade out.
                1f
            } else {
                QuickSettings.SharedValues.SquishinessValues.LockscreenSceneStarting
            }
        animateContentFloatAsState(
            value = targetTilesSquishiness,
            key = QuickSettings.SharedValues.TilesSquishiness,
        )
    }

    RecompositionScope {
        animateContentDpAsState(
            value = LocalScreenCornerRadius.current,
            key = Notifications.SharedValues.NotificationScrimCornerRadius,
            canOverflow = false,
        )
    }

    with(lockscreenContent.get()) { Content(modifier = modifier.fillMaxSize()) }
}
