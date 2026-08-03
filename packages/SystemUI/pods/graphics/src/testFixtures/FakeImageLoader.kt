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

package com.android.systemui.graphics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.util.Size

/** A minimal fake [ImageLoader] implementation for unit tests. */
class FakeImageLoader(var defaultDrawable: Drawable? = null) : ImageLoader {

    override suspend fun loadDrawable(
        icon: Icon,
        context: Context,
        maxWidth: Int,
        maxHeight: Int,
        allocator: Int,
    ): Drawable? = defaultDrawable ?: icon.loadDrawable(context)

    override fun loadDrawableSync(
        icon: Icon,
        context: Context,
        maxWidth: Int,
        maxHeight: Int,
        allocator: Int,
    ): Drawable? = defaultDrawable ?: icon.loadDrawable(context)

    override fun loadIconDrawable(icon: Icon, context: Context): Drawable? =
        defaultDrawable ?: icon.loadDrawable(context)

    override suspend fun loadDrawable(
        source: ImageLoader.Source,
        maxWidth: Int,
        maxHeight: Int,
        allocator: Int,
    ): Drawable? = defaultDrawable

    override fun loadDrawableSync(
        source: ImageLoader.Source,
        maxWidth: Int,
        maxHeight: Int,
        allocator: Int,
    ): Drawable? = defaultDrawable

    override fun loadDrawableSync(
        source: ImageDecoder.Source,
        maxWidth: Int,
        maxHeight: Int,
        allocator: Int,
    ): Drawable? = defaultDrawable

    override suspend fun loadBitmap(
        source: ImageLoader.Source,
        maxWidth: Int,
        maxHeight: Int,
        allocator: Int,
    ): Bitmap? = null

    override fun loadBitmapSync(
        source: ImageLoader.Source,
        maxWidth: Int,
        maxHeight: Int,
        allocator: Int,
    ): Bitmap? = null

    override fun loadBitmapSync(
        source: ImageDecoder.Source,
        maxWidth: Int,
        maxHeight: Int,
        allocator: Int,
    ): Bitmap? = null

    override suspend fun loadSize(icon: Icon, context: Context): Size? = null

    override fun loadSizeSync(icon: Icon, context: Context): Size? = null

    override fun loadSizeSync(source: ImageDecoder.Source): Size? = null
}
