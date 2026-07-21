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
import android.util.AttributeSet
import android.view.RemotableViewMethod
import android.widget.RemoteViews
import com.android.internal.widget.CachingIconView
import com.android.internal.widget.NotificationIconManager

@RemoteViews.RemoteView
class NotificationCachingIconView
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    defStyleRes: Int = 0,
) :
    CachingIconView(context, attrs, defStyleAttr, defStyleRes),
    CentralizedNotificationDrawableConsumer {

    private var iconManager: NotificationIconManager? = null

    override var imageLocation: ImageLocation = ImageLocation.DEFAULT

    override fun getIconManager(): NotificationIconManager? = iconManager

    override fun setIconManager(iconManager: NotificationIconManager?) {
        this.iconManager = iconManager
    }

    @RemotableViewMethod(asyncImpl = "setImageIconAsync")
    override fun setImageIcon(icon: Icon?) {
        if (!setImageIconHelper(this, icon)) {
            super.setImageIcon(icon)
        }
    }

    @RemotableViewMethod
    override fun setImageIconAsync(icon: Icon?): Runnable {
        return setImageIconAsyncHelper(this, icon) ?: super.setImageIconAsync(icon)
    }
}
