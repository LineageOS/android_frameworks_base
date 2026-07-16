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
import android.util.Log
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.android.systemui.lifecycle.Activatable
import com.android.systemui.screencapture.common.domain.model.CaptureItem

/** A view model for capture items. */
@Stable
interface CaptureItemViewModel : Activatable {
    /** The capture item associated with the view model. */
    val captureItem: CaptureItem

    /** The current state of the icon for this item. */
    val icon: CaptureIcon

    /** The label associated with the item, if any. */
    val label: Result<CharSequence>?

    /** The thumbnail associated with the item, if any. */
    val thumbnail: Result<Bitmap>?

    /** The background color associated with the item. Alpha channel removed. */
    val backgroundColorOpaque: Color

    /** Updates the capture item to update the state without recreating the view model. */
    fun updateCaptureItem(newItem: CaptureItem) {
        Log.w(
            "CaptureItemViewModel",
            "updateCaptureItem called but not implemented for ${this::class.simpleName}",
        )
    }

    /** Represents the state and type of an icon for a capture item. */
    sealed interface CaptureIcon {
        /** The icon is currently being loaded. */
        data object Loading : CaptureIcon

        /** A high-quality, theme-aware Compose-native icon. */
        data class ImageVectorIcon(
            val imageVector: ImageVector,
            val style: IconStyle = IconStyle.Pictogram,
        ) : CaptureIcon

        /**
         * A traditional [Bitmap] icon, provided by an application or its content (e.g. favicons).
         */
        data class BitmapIcon(val bitmap: Bitmap, val style: IconStyle) : CaptureIcon

        /** The visual style of an icon. */
        enum class IconStyle {
            /**
             * An avatar icon that provides its own circular frame or fills the entire container
             * (e.g. App icons).
             */
            Avatar,

            /**
             * A raw pictogram icon that should be centered and scaled within a standard frame (e.g.
             * Favicons, System icons).
             */
            Pictogram,
        }
    }
}
