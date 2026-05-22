/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.wm.flicker.helpers

import android.Manifest
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.tools.device.apphelpers.StandardAppHelper
import android.tools.helpers.FIND_TIMEOUT
import android.tools.traces.component.ComponentNameMatcher
import android.tools.traces.parsers.WindowManagerStateHelper
import android.tools.traces.parsers.toFlickerComponent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.android.server.wm.flicker.testapp.ActivityOptions

class NotificationAppHelper
@JvmOverloads
constructor(
    instr: Instrumentation,
    launcherName: String = ActivityOptions.Notification.LABEL,
    component: ComponentNameMatcher = ActivityOptions.Notification.COMPONENT.toFlickerComponent(),
) : StandardAppHelper(instr, launcherName, component) {
    fun postNotification(wmHelper: WindowManagerStateHelper) {
        val button =
            uiDevice.wait(Until.findObject(By.res(packageName, "post_notification")), FIND_TIMEOUT)

        requireNotNull(button) {
            "Post notification button not found, this usually happens when the device " +
                "was left in an unknown state (e.g. in split screen)"
        }
        button.click()

        uiDevice.wait(Until.findObject(By.text(NOTIFICATION_TEXT)), FIND_TIMEOUT)
            ?: error("Flicker Notification not found")
        wmHelper.StateSyncBuilder().withAppTransitionIdle().waitForAndVerify()
    }

    /** Posts a notification directly using [NotificationManager]. */
    fun postNotificationViaNotificationManager() {
        val context = instrumentation.targetContext
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // 1. Grant POST_NOTIFICATIONS permission to the test package
        instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName,
            Manifest.permission.POST_NOTIFICATIONS,
        )

        // 2. Create the Notification Channel
        val channel =
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH)
                .apply { description = CHANNEL_DESCRIPTION }
        notificationManager.createNotificationChannel(channel)

        // 3. Create PendingIntent targeting the helper app's NotificationActivity
        val intent =
            Intent().apply {
                component = ActivityOptions.Notification.COMPONENT
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
        val pendingIntent =
            PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        // 4. Build and post the Notification
        val notification =
            Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setWhen(System.currentTimeMillis())
                .setContentTitle(NOTIFICATION_TEXT)
                .setContentText(NOTIFICATION_TEXT)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    /** Cancels the notification directly using [NotificationManager]. */
    fun cancelNotification() {
        val context = instrumentation.targetContext
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NOTIFICATION_ID)
    }

    companion object {
        const val NOTIFICATION_TEXT = "Flicker Test Notification"
        private const val CHANNEL_ID = "notification_channel"
        private const val CHANNEL_NAME = "channel_name"
        private const val CHANNEL_DESCRIPTION = "channel_description"
        private const val NOTIFICATION_ID = 1
    }
}
