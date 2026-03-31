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
import android.content.Context
import android.content.applicationContext
import android.os.Bundle
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.notifications.content.icon.mockAppIconProvider
import com.android.systemui.notifications.content.ui.shared.model.NotificationIconModel
import com.android.systemui.statusbar.notification.row.icon.mockNotificationIconStyleProvider
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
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
        whenever(kosmos.mockNotificationIconStyleProvider.shouldShowAppIcon(any(), any()))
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
        whenever(kosmos.mockNotificationIconStyleProvider.shouldShowAppIcon(any(), any()))
            .thenReturn(true)
        val notification =
            Notification.Builder(applicationContext, "channelId")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build()

        val viewModel = createViewModel(notification)

        assertThat(viewModel.icon).isInstanceOf(NotificationIconModel.AppIcon::class.java)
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
        )
    }
}
