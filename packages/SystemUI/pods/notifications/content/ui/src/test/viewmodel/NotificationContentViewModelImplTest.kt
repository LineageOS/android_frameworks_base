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
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.content.applicationContext
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.widget.mockImageResolver
import com.android.systemui.SysuiTestCase
import com.android.systemui.notifications.content.icon.mockAppIconProvider
import com.android.systemui.notifications.content.icon.mockNotificationIconStyleProvider
import com.android.systemui.notifications.content.ui.shared.model.NotificationIconModel
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class NotificationContentViewModelImplTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val applicationContext: Context = kosmos.applicationContext

    @Test
    fun testTitleAndText_StandardStyle() {
        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Standard Title")
                .setContentText("Standard Text")
                // Even if we set the extras, they shouldn't be applied if they're not on a
                // BigTextStyle notification.
                .addExtras(
                    Bundle().apply {
                        putCharSequence(Notification.EXTRA_TITLE_BIG, "Big Title")
                        putCharSequence(Notification.EXTRA_BIG_TEXT, "Big Text")
                    }
                )
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.title(expanded = false)).isEqualTo("Standard Title")
        assertThat(viewModel.text(expanded = false)).isEqualTo("Standard Text")

        assertThat(viewModel.title(expanded = true)).isEqualTo("Standard Title")
        assertThat(viewModel.text(expanded = true)).isEqualTo("Standard Text")
    }

    @Test
    fun testExpandedTitleAndText_BigTextStyle() {
        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Collapsed Title")
                .setContentText("Collapsed Text")
                .setStyle(
                    Notification.BigTextStyle()
                        .setBigContentTitle("Expanded Title")
                        .bigText("Expanded Text")
                )
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.title(expanded = false)).isEqualTo("Collapsed Title")
        assertThat(viewModel.text(expanded = false)).isEqualTo("Collapsed Text")

        assertThat(viewModel.title(expanded = true)).isEqualTo("Expanded Title")
        assertThat(viewModel.text(expanded = true)).isEqualTo("Expanded Text")
    }

    @Test
    fun testLinesCount_StandardStyle() {
        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Standard Title")
                .setContentText("Standard Text")
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.maxContentLines(expanded = false)).isEqualTo(1)
        assertThat(viewModel.maxContentLines(expanded = true)).isEqualTo(2)
    }

    @Test
    fun testLinesCount_BigTextStyle() {
        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Collapsed Title")
                .setContentText("Collapsed Text")
                .setStyle(
                    Notification.BigTextStyle()
                        .setBigContentTitle("Expanded Title")
                        .bigText("Expanded Text")
                )
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.maxContentLines(expanded = false)).isEqualTo(1)
        assertThat(viewModel.maxContentLines(expanded = true)).isEqualTo(Int.MAX_VALUE)
    }

    @Test
    fun testIcon_SmallIcon() {
        whenever(
                kosmos.mockNotificationIconStyleProvider.shouldShowAppIcon(
                    any<StatusBarNotification>(),
                    any<Context>(),
                )
            )
            .thenReturn(false)
        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.icon).isInstanceOf(NotificationIconModel.SmallIcon::class.java)
    }

    @Test
    fun testIcon_AppIcon() {
        whenever(
                kosmos.mockNotificationIconStyleProvider.shouldShowAppIcon(
                    any<StatusBarNotification>(),
                    any<Context>(),
                )
            )
            .thenReturn(true)
        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.icon).isInstanceOf(NotificationIconModel.AppIcon::class.java)
    }

    @Test
    fun testVerificationElements_OnlyWithCallStyle() {
        val person = Person.Builder().setName("Alice").build()
        val icon = Icon.createWithResource(applicationContext, android.R.drawable.ic_dialog_info)
        val dummyIntent =
            PendingIntent.getActivity(applicationContext, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setStyle(Notification.CallStyle.forIncomingCall(person, dummyIntent, dummyIntent))
                .addExtras(
                    Bundle().apply {
                        putCharSequence(Notification.EXTRA_VERIFICATION_TEXT, "Verified")
                        putParcelable(Notification.EXTRA_VERIFICATION_ICON, icon)
                    }
                )
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.verificationText).isEqualTo("Verified")
        assertThat(viewModel.verificationIcon).isNotNull()
    }

    @Test
    fun testVerificationElements_HiddenWithoutCallStyle() {
        val icon = Icon.createWithResource(applicationContext, android.R.drawable.ic_dialog_info)
        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .addExtras(
                    Bundle().apply {
                        putCharSequence(Notification.EXTRA_VERIFICATION_TEXT, "Verified")
                        putParcelable(Notification.EXTRA_VERIFICATION_ICON, icon)
                    }
                )
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.verificationText).isNull()
        assertThat(viewModel.verificationIcon).isNull()
    }

    @Test
    fun testLargeIcon_CallStyle_Hidden() {
        val person = Person.Builder().setName("Alice").build()
        val dummyIntent =
            PendingIntent.getActivity(applicationContext, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setLargeIcon(
                    Icon.createWithResource(applicationContext, android.R.drawable.ic_dialog_alert)
                )
                .setStyle(Notification.CallStyle.forIncomingCall(person, dummyIntent, dummyIntent))
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.largeIcon).isNull()
    }

    @Test
    fun testLargeIcon_MetricStyle_Hidden() {
        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setLargeIcon(
                    Icon.createWithResource(applicationContext, android.R.drawable.ic_dialog_alert)
                )
                .setStyle(
                    Notification.MetricStyle()
                        .addMetric(
                            Notification.Metric(Notification.Metric.FixedInt(1979), "Steps")
                        )
                )
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.largeIcon).isNull()
    }

    @Test
    fun testLargeIcon_MessagingStyle_HiddenByDefault() {
        val person = Person.Builder().setName("Alice").build()
        val messagingStyle = Notification.MessagingStyle(person)

        val message1 = Notification.MessagingStyle.Message("Text with image", 0L, person)
        val uri = Uri.parse("content://com.android.systemui.test/image")
        message1.setData("image/png", uri)
        messagingStyle.addMessage(message1)

        val message2 = Notification.MessagingStyle.Message("Text without image", 0L, person)
        messagingStyle.addMessage(message2)

        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setLargeIcon(
                    Icon.createWithResource(applicationContext, android.R.drawable.ic_dialog_alert)
                )
                .setStyle(messagingStyle)
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.largeIcon).isNull()
    }

    @Test
    fun testLargeIcon_MessagingStyle_ShowsLastImageMessage() {
        val person = Person.Builder().setName("Alice").build()
        val messagingStyle = Notification.MessagingStyle(person)

        val message = Notification.MessagingStyle.Message("Text", 0L, person)
        val uri = Uri.parse("content://com.android.systemui.test/image")
        message.setData("image/png", uri)
        messagingStyle.addMessage(message)

        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setStyle(messagingStyle)
                .build()

        val mockDrawable = mock<Drawable>()
        whenever(kosmos.mockImageResolver.loadImage(uri)).thenReturn(mockDrawable)

        val viewModel = createViewModel(notification)

        assertThat(viewModel.largeIcon).isEqualTo(mockDrawable)
    }

    @Test
    fun testMaxLargeIconAspectRatio_MessagingStyle_IsSquare() {
        val person = Person.Builder().setName("Alice").build()
        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setStyle(Notification.MessagingStyle(person))
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.maxLargeIconAspectRatio).isEqualTo(1.0f)
    }

    @Test
    fun testLargeIcon_BigPictureStyle_ShowsBigPictureWhenCollapsed() {
        val picture =
            Icon.createWithResource(applicationContext, android.R.drawable.ic_dialog_alert)

        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setStyle(
                    Notification.BigPictureStyle()
                        .bigPicture(picture)
                        .showBigPictureWhenCollapsed(true)
                )
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.largeIcon).isNotNull()
    }

    @Test
    fun testLargeIcon_BigPictureStyle_HiddenByDefault() {
        val picture =
            Icon.createWithResource(applicationContext, android.R.drawable.ic_dialog_alert)

        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setStyle(Notification.BigPictureStyle().bigPicture(picture))
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.largeIcon).isNull()
    }

    private fun createViewModel(notification: Notification): NotificationContentViewModelImpl {
        val sbn =
            StatusBarNotification(
                "pkg",
                "opPkg",
                0,
                "tag",
                0,
                0,
                notification,
                UserHandle.ALL,
                null,
                0L,
            )
        return NotificationContentViewModelImpl(
            sbn,
            applicationContext,
            kosmos.mockAppIconProvider,
            kosmos.mockNotificationIconStyleProvider,
            kosmos.mockImageResolver,
        )
    }
}
