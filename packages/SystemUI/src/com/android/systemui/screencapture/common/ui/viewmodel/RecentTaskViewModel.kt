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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import com.android.app.tracing.coroutines.launchTraced
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.screencapture.common.domain.interactor.ScreenCaptureIconInteractor
import com.android.systemui.screencapture.common.domain.interactor.ScreenCaptureLabelInteractor
import com.android.systemui.screencapture.common.domain.interactor.ScreenCaptureThumbnailInteractor
import com.android.systemui.screencapture.common.domain.model.CaptureItem
import com.android.systemui.screencapture.common.domain.model.ScreenCaptureRecentTask
import com.android.systemui.screencapture.common.ui.viewmodel.CaptureItemViewModel.CaptureIcon
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest

/** Data for a UI to display a recent task. */
class RecentTaskViewModel
@AssistedInject
constructor(
    @Assisted initialCaptureItem: ScreenCaptureRecentTask,
    private val iconInteractor: ScreenCaptureIconInteractor,
    private val labelInteractor: ScreenCaptureLabelInteractor,
    private val thumbnailInteractor: ScreenCaptureThumbnailInteractor,
) : CaptureItemViewModel, HydratedActivatable() {

    private val captureItemState = mutableStateOf(initialCaptureItem)
    override val captureItem: ScreenCaptureRecentTask by captureItemState

    override var icon by mutableStateOf<CaptureIcon>(CaptureIcon.Loading)
        private set

    override var label by mutableStateOf<Result<CharSequence>?>(null)
        private set

    override var thumbnail by mutableStateOf<Result<Bitmap>?>(null)
        private set

    override val backgroundColorOpaque: Color by derivedStateOf {
        captureItem.backgroundColor.opaque()
    }

    override fun updateCaptureItem(newItem: CaptureItem) {
        captureItemState.value = newItem as ScreenCaptureRecentTask
    }

    override suspend fun onActivated() {
        snapshotFlow { captureItem }
            .collectLatest { currentItem ->
                coroutineScope {
                    launchTraced("RecentTaskViewModel#icon") {
                        iconInteractor.loadIcon(currentItem).getOrNull()?.let {
                            icon = CaptureIcon.BitmapIcon(it, CaptureIcon.IconStyle.Avatar)
                        }
                    }
                    launchTraced("RecentTaskViewModel#label") {
                        label = labelInteractor.loadLabel(currentItem)
                    }
                    launchTraced("RecentTaskViewModel#thumbnail") {
                        thumbnail = thumbnailInteractor.loadThumbnail(currentItem)
                    }
                }
            }
    }

    private fun Int?.opaque(): Color = this?.let { Color(it).copy(alpha = 1f) } ?: Color.Black

    @AssistedFactory
    interface Factory {
        fun create(captureItem: ScreenCaptureRecentTask): RecentTaskViewModel
    }
}
