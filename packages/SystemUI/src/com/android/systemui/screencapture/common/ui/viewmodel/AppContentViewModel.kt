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

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.drawable.toBitmap
import com.android.app.tracing.coroutines.traceCoroutine
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.screencapture.common.domain.model.CaptureItem
import com.android.systemui.screencapture.common.domain.model.ScreenCaptureAppContent
import com.android.systemui.screencapture.common.ui.viewmodel.CaptureItemViewModel.CaptureIcon
import com.android.systemui.util.kotlin.collectDirect
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/** Data for a UI to display app content. */
class AppContentViewModel
@AssistedInject
constructor(
    @Assisted initialCaptureItem: ScreenCaptureAppContent,
    @Assisted("iconSizePx") private val iconSizePx: Int,
    @param:Application private val context: Context,
) : CaptureItemViewModel, HydratedActivatable() {

    private val captureItemState = mutableStateOf(initialCaptureItem)
    override val captureItem: ScreenCaptureAppContent by captureItemState

    override var icon by mutableStateOf<CaptureIcon>(CaptureIcon.Loading)
        private set

    override val label: Result<CharSequence>? by derivedStateOf {
        Result.success(captureItem.label)
    }

    override val thumbnail: Result<Bitmap>? by derivedStateOf {
        captureItem.thumbnail?.let { Result.success(it) }
            ?: Result.failure(
                IllegalStateException(
                    "No thumbnail for content ${captureItem.packageName} ${captureItem.contentId}"
                )
            )
    }

    override val backgroundColorOpaque: Color = Color.Black

    override fun updateCaptureItem(newItem: CaptureItem) {
        captureItemState.value = newItem as ScreenCaptureAppContent
    }

    override suspend fun onActivated() {
        snapshotFlow { captureItem }
            .collectDirect { currentItem ->
                traceCoroutine("AppContentViewModel#icon") {
                    val bitmap =
                        currentItem.icon
                            ?: try {
                                context.packageManager
                                    .getApplicationIcon(currentItem.packageName)
                                    .toBitmap(iconSizePx, iconSizePx)
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                null
                            }

                    if (bitmap != null) {
                        val style =
                            if (currentItem.icon != null) {
                                CaptureIcon.IconStyle.Pictogram
                            } else {
                                CaptureIcon.IconStyle.Avatar
                            }
                        icon = CaptureIcon.BitmapIcon(bitmap, style)
                    }
                }
            }
    }

    @AssistedFactory
    interface Factory {
        fun create(
            captureItem: ScreenCaptureAppContent,
            @Assisted("iconSizePx") iconSizePx: Int,
        ): AppContentViewModel
    }
}
