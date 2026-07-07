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

package com.android.systemui.notifications.ui.composable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.android.compose.animation.scene.ContentScope
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationsPlaceholderViewModel

/**
 * Renders the empty shade UI with enter/exit fade animations. This is shown when there are no
 * notifications in the shade.
 *
 * @param @param isMediaShownInShade Whether the Media object is shown in the scrollable shade.
 */
@Composable
internal fun ContentScope.AnimatedEmptyNotificationShade(
    viewModel: NotificationsPlaceholderViewModel,
    modifier: Modifier = Modifier,
    isMediaShownInShade: Boolean = false,
) {
    val isEmptyShadeVisible: Boolean =
        viewModel.shouldShowEmptyShade(isMediaShownInShade = isMediaShownInShade)
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        AnimatedVisibility(visible = isEmptyShadeVisible, enter = fadeIn(), exit = fadeOut()) {
            EmptyNotificationShade(viewModel)
        }
    }
}

@Composable
private fun ContentScope.EmptyNotificationShade(
    viewModel: NotificationsPlaceholderViewModel,
    modifier: Modifier = Modifier,
) {
    viewModel.emptyShadeComposer.Content(
        viewModelFactory = viewModel.emptyShadeViewModelFactory,
        modifier =
            modifier
                .element(Notifications.Elements.EmptyShadeContent)
                .sysuiResTag("empty_shade_content"),
    )
}
