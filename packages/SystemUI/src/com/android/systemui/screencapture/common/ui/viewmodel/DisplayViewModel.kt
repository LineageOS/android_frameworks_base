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

package com.android.systemui.screencapture.common.ui.viewmodel

import android.graphics.Bitmap
import android.view.Display
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import com.android.app.tracing.coroutines.traceCoroutine
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.screencapture.common.domain.interactor.ScreenCaptureThumbnailInteractor
import com.android.systemui.screencapture.common.domain.model.CaptureItem
import com.android.systemui.screencapture.common.domain.model.ScreenCaptureDisplay
import com.android.systemui.screencapture.common.ui.viewmodel.CaptureItemViewModel.CaptureIcon
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.collectLatest

/** Data for a UI to display a display. */
class DisplayViewModel
@AssistedInject
constructor(
    @Assisted initialCaptureItem: ScreenCaptureDisplay,
    private val thumbnailInteractor: ScreenCaptureThumbnailInteractor,
) : CaptureItemViewModel, HydratedActivatable() {

    private val captureItemState = mutableStateOf(initialCaptureItem)
    override val captureItem: ScreenCaptureDisplay by captureItemState

    override val icon: CaptureIcon by derivedStateOf {
        val imageVector =
            when (captureItem.type) {
                Display.TYPE_INTERNAL -> Icons.Default.Computer
                Display.TYPE_EXTERNAL -> Icons.Default.Monitor
                else -> Icons.Default.Devices
            }
        CaptureIcon.ImageVectorIcon(imageVector, CaptureIcon.IconStyle.Pictogram)
    }

    override val label: Result<CharSequence>? by derivedStateOf {
        Result.success(captureItem.label)
    }

    override var thumbnail by mutableStateOf<Result<Bitmap>?>(null)
        private set

    override val backgroundColorOpaque: Color = Color.Black

    override fun updateCaptureItem(newItem: CaptureItem) {
        captureItemState.value = newItem as ScreenCaptureDisplay
    }

    override suspend fun onActivated() {
        snapshotFlow { captureItem }
            .collectLatest { currentItem ->
                traceCoroutine("DisplayViewModel#thumbnail") {
                    thumbnail = thumbnailInteractor.loadThumbnail(currentItem)
                }
            }
    }

    @AssistedFactory
    interface Factory {
        fun create(captureItem: ScreenCaptureDisplay): DisplayViewModel
    }
}
