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

package com.android.systemui.statusbar.notification.row

import android.content.ContentResolver
import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.Icon
import android.net.Uri
import android.util.AttributeSet
import android.view.RemotableViewMethod
import android.widget.ImageView
import android.widget.RemoteViews.RemoteView

/**
 * An [ImageView] subclass used when centralized image loading is disabled, ensuring that URI-backed
 * [Icon]s in notification RemoteViews are decoded directly to GPU memory.
 */
@RemoteView
class NotificationRowImageView
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    defStyleRes: Int = 0,
) : ImageView(context, attrs, defStyleAttr, defStyleRes) {

    @RemotableViewMethod(asyncImpl = "setImageURIAsync")
    override fun setImageURI(uri: Uri?) {
        if (uri != null && isSupportedUriScheme(uri)) {
            val icon = Icon.createWithContentUri(uri)
            icon.allocatorHint = ImageDecoder.ALLOCATOR_HARDWARE
            super.setImageIcon(icon)
            return
        }
        super.setImageURI(uri)
    }

    @RemotableViewMethod
    override fun setImageURIAsync(uri: Uri?): Runnable? {
        if (uri != null && isSupportedUriScheme(uri)) {
            val icon = Icon.createWithContentUri(uri)
            icon.allocatorHint = ImageDecoder.ALLOCATOR_HARDWARE
            return super.setImageIconAsync(icon)
        }
        return super.setImageURIAsync(uri)
    }

    @RemotableViewMethod(asyncImpl = "setImageIconAsync")
    override fun setImageIcon(icon: Icon?) {
        if (
            icon != null &&
                (icon.type == Icon.TYPE_URI || icon.type == Icon.TYPE_URI_ADAPTIVE_BITMAP)
        ) {
            icon.allocatorHint = ImageDecoder.ALLOCATOR_HARDWARE
        }
        super.setImageIcon(icon)
    }

    @RemotableViewMethod
    override fun setImageIconAsync(icon: Icon?): Runnable? {
        if (
            icon != null &&
                (icon.type == Icon.TYPE_URI || icon.type == Icon.TYPE_URI_ADAPTIVE_BITMAP)
        ) {
            icon.allocatorHint = ImageDecoder.ALLOCATOR_HARDWARE
        }
        return super.setImageIconAsync(icon)
    }

    private fun isSupportedUriScheme(uri: Uri): Boolean {
        val scheme = uri.scheme
        return scheme == ContentResolver.SCHEME_CONTENT || scheme == ContentResolver.SCHEME_FILE
    }
}
