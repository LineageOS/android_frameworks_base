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

package com.android.systemui.notifications.content.ui.viewmodel

import android.app.Notification
import android.app.Notification.BigPictureStyle
import android.app.Notification.BigTextStyle
import android.app.Notification.CallStyle
import android.app.Notification.MessagingStyle
import android.app.Notification.MetricStyle
import android.content.Context
import android.graphics.drawable.Drawable
import android.service.notification.StatusBarNotification
import com.android.internal.widget.ImageResolver
import com.android.systemui.notifications.content.icon.AppIconProvider
import com.android.systemui.notifications.content.icon.NotificationIconStyleProvider
import com.android.systemui.notifications.content.ui.shared.model.NotificationIconModel
import com.android.systemui.notifications.util.extensions.bigPictureIcon
import com.android.systemui.notifications.util.extensions.getImageUri
import com.android.systemui.notifications.util.extensions.messages
import com.android.systemui.notifications.util.extensions.showBigPictureWhenCollapsed
import com.android.systemui.notifications.util.extensions.subText
import com.android.systemui.notifications.util.extensions.text
import com.android.systemui.notifications.util.extensions.title
import com.android.systemui.notifications.util.extensions.verificationIcon
import com.android.systemui.notifications.util.extensions.verificationText
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

class NotificationContentViewModelImpl
@AssistedInject
constructor(
    @Assisted private val sbn: StatusBarNotification,
    private val context: Context,
    appIconProvider: AppIconProvider,
    iconStyleProvider: NotificationIconStyleProvider,
    private val imageResolver: ImageResolver,
) : NotificationContentViewModel {

    private val notification = sbn.notification
    private val style = notification.notificationStyle

    override val icon: NotificationIconModel =
        if (iconStyleProvider.shouldShowAppIcon(sbn, context)) {
            val appIconDrawable =
                appIconProvider.getOrFetchAppIcon(
                    packageName = sbn.packageName,
                    userHandle = sbn.user,
                    instanceKey = "COMPOSE",
                )
            NotificationIconModel.AppIcon(appIconDrawable)
        } else {
            NotificationIconModel.SmallIcon(
                // TODO: Load asynchronously.
                drawable = notification.smallIcon.loadDrawable(context),
                // TODO: b/498886209 - Refine the color choices.
                backgroundColor = notification.color.takeIf { it != Notification.COLOR_DEFAULT },
            )
        }

    // TODO: Load asynchronously and handle scaling.
    override val largeIcon: Drawable? =
        when (style) {
            CallStyle::class.java,
            MetricStyle::class.java -> null
            MessagingStyle::class.java -> {
                // If the last image is a message, display it as the large icon
                // TODO: The image should only be displayed here when collapsed.
                val lastMessage = notification?.messages()?.lastOrNull()
                lastMessage?.getImageUri()?.let { uri -> imageResolver.loadImage(uri) }
            }
            BigPictureStyle::class.java -> {
                // TODO: This currently only handles the collapsed behavior. For expanded behavior,
                //  we need to support bigLargeIcon override.
                if (notification.showBigPictureWhenCollapsed()) {
                    notification.bigPictureIcon()?.loadDrawable(context)
                } else {
                    notification.getLargeIcon()?.loadDrawable(context)
                }
            }
            else -> notification.getLargeIcon()?.loadDrawable(context)
        }

    // Note: Caching values to avoid repeated calls to notificationStyle.
    private val titleExpanded = notification.title(expanded = true)?.toString()
    private val titleCollapsed = notification.title(expanded = false)?.toString()

    override fun title(expanded: Boolean): String? = if (expanded) titleExpanded else titleCollapsed

    private val textExpanded = notification.text(expanded = true)?.toString()
    private val textCollapsed = notification.text(expanded = false)?.toString()

    override fun text(expanded: Boolean): String? = if (expanded) textExpanded else textCollapsed

    override fun appName(expanded: Boolean): String? {
        // When collapsed, app name is only shown when there is no title
        if (!expanded && titleCollapsed != null) {
            return null
        }
        return notification.loadHeaderAppName(context) ?: sbn.packageName
    }

    // TODO: Add support for secondary header text.
    override val headerTextSecondary: String? = null

    // TODO: Handle other edge cases for header text.
    override val headerText: String? = notification.subText()?.toString()

    // TODO: Load asynchronously.
    override val verificationIcon: Drawable? =
        notification.verificationIcon()?.loadDrawable(context)

    override val verificationText: String? = notification.verificationText()?.toString()

    override fun maxContentLines(expanded: Boolean): Int =
        if (style == BigTextStyle::class.java) {
            if (expanded) Int.MAX_VALUE else 1
        } else {
            if (expanded) 2 else 1
        }

    override val maxLargeIconAspectRatio: Float =
        when (style) {
            MessagingStyle::class.java -> 1.0f
            else -> 16f / 9f
        }

    @AssistedFactory
    interface Factory : NotificationContentViewModel.Factory {
        override fun create(sbn: StatusBarNotification): NotificationContentViewModelImpl
    }
}
