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

package com.android.systemui.notifications.content.centralizedimageloader

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import com.android.systemui.graphics.ImageLoader
import javax.inject.Inject

class CentralizedImageLoaderImpl
@Inject
constructor(private val sizeCalculator: ImageSizeCalculator, private val imageLoader: ImageLoader) :
    CentralizedImageLoader {

    override fun loadDrawable(
        context: Context,
        icon: Icon,
        imageLocation: ImageLocation,
    ): Drawable? {
        // 1. Determine size bounds
        val size = sizeCalculator.getPixelSize(imageLocation.templateSlot, imageLocation.cellState)

        // 2. Resolve synchronously using ImageLoader
        val drawable = imageLoader.loadDrawableSync(icon, context, size.width, size.height)
        if (drawable != null) {
            return drawable
        }

        // 3. Fallback to basic loadDrawable
        return icon.loadDrawable(context)
    }
}
