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

package com.android.systemui.media.remedia.ui.compose

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.android.compose.animation.scene.ContentScope
import com.android.internal.logging.InstanceId
import com.android.systemui.media.remedia.ui.viewmodel.MediaCarouselVisibility
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel

/**
 * A wrapper around the [Media] composable for presenting as a single card instead of a carousel
 * that can be scrolled horizontally.
 */
@Composable
fun ContentScope.MediaCard(
    viewModelFactory: MediaViewModel.Factory,
    sessionId: InstanceId,
    location: Media.Location,
    modifier: Modifier = Modifier,
) {
    val behavior = remember {
        MediaUiBehavior(isCarouselDismissible = false, isCarouselScrollingEnabled = false)
    }

    this.Media(
        viewModelFactory =
            object : MediaViewModel.Factory {
                override fun create(
                    context: Context,
                    carouselVisibility: MediaCarouselVisibility,
                    showOnlySession: InstanceId?,
                ): MediaViewModel =
                    viewModelFactory.create(
                        context,
                        carouselVisibility,
                        showOnlySession ?: sessionId,
                    )
            },
        presentationStyle = MediaPresentationStyle.Default,
        behavior = behavior,
        onDismissed = { /* TODO(449675584): Support dismissal */ },
        location = location,
        expansion = { 1f },
        modifier = modifier,
    )
}
