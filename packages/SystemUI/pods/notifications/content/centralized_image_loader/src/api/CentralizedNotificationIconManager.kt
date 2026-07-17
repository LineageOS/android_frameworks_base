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
import android.graphics.drawable.Icon
import com.android.internal.widget.NotificationDrawableConsumer
import com.android.internal.widget.NotificationIconManager

class CentralizedNotificationIconManager(
    private val context: Context,
    val loader: CentralizedImageLoader,
) : NotificationIconManager {

    override fun updateIcon(drawableConsumer: NotificationDrawableConsumer, icon: Icon?): Runnable {
        if (icon == null) {
            return Runnable { drawableConsumer.setImageDrawable(null) }
        }
        val centralizedConsumer = drawableConsumer as? CentralizedNotificationDrawableConsumer

        val drawable =
            if (centralizedConsumer != null) {
                loader.loadDrawable(context, icon, centralizedConsumer.imageLocation)
            } else {
                icon.loadDrawable(context)
            }
        return Runnable { drawableConsumer.setImageDrawable(drawable) }
    }
}
