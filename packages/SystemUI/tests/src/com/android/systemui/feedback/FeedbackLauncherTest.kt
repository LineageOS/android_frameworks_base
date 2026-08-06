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

package com.android.systemui.feedback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.hardware.display.DisplayManager
import android.os.UserHandle
import android.provider.Settings
import android.testing.TestableLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.broadcast.BroadcastSender
import com.android.systemui.screenshot.ImageCapture
import com.android.systemui.settings.UserTracker
import com.android.systemui.util.concurrency.FakeExecutor
import com.android.systemui.util.time.FakeSystemClock
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
class FeedbackLauncherTest : SysuiTestCase() {

    @Mock private lateinit var mockContext: Context
    @Mock private lateinit var packageManager: PackageManager
    @Mock private lateinit var displayManager: DisplayManager
    @Mock private lateinit var imageCapture: ImageCapture
    @Mock private lateinit var userTracker: UserTracker
    @Mock private lateinit var broadcastSender: BroadcastSender

    private lateinit var backgroundExecutor: FakeExecutor
    private lateinit var feedbackLauncher: FeedbackLauncher

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        backgroundExecutor = FakeExecutor(FakeSystemClock())
        whenever(mockContext.applicationContext).thenReturn(mockContext)
        whenever(mockContext.cacheDir).thenReturn(mContext.cacheDir)
        whenever(mockContext.contentResolver).thenReturn(mContext.contentResolver)
        whenever(mockContext.userId).thenReturn(mContext.userId)
        whenever(mockContext.display).thenReturn(mContext.display)
        whenever(mockContext.packageManager).thenReturn(mContext.packageManager)
        feedbackLauncher =
            FeedbackLauncher(
                mockContext,
                packageManager,
                displayManager,
                imageCapture,
                userTracker,
                broadcastSender,
                backgroundExecutor,
            )
    }

    @Test
    fun testGetFeedbackActivityComponent_systemApp_returnsComponentName() {
        val resolveInfo = ResolveInfo()
        resolveInfo.activityInfo = ActivityInfo()
        resolveInfo.activityInfo.packageName = "com.example.system"
        resolveInfo.activityInfo.name = "com.example.system.FeedbackActivity"
        resolveInfo.activityInfo.applicationInfo = ApplicationInfo()
        resolveInfo.activityInfo.applicationInfo.flags = ApplicationInfo.FLAG_SYSTEM

        whenever(packageManager.queryIntentActivitiesAsUser(any<Intent>(), any<Int>(), any<Int>()))
            .thenReturn(listOf(resolveInfo))

        val componentName = feedbackLauncher.getFeedbackActivityComponent()
        assertThat(componentName)
            .isEqualTo(ComponentName("com.example.system", "com.example.system.FeedbackActivity"))
    }

    @Test
    fun testGetFeedbackActivityComponent_nonSystemApp_returnsNull() {
        val resolveInfo = ResolveInfo()
        resolveInfo.activityInfo = ActivityInfo()
        resolveInfo.activityInfo.packageName = "com.example.thirdparty"
        resolveInfo.activityInfo.name = "com.example.thirdparty.FeedbackActivity"
        resolveInfo.activityInfo.applicationInfo = ApplicationInfo()

        whenever(packageManager.queryIntentActivitiesAsUser(any<Intent>(), any<Int>(), any<Int>()))
            .thenReturn(listOf(resolveInfo))

        val componentName = feedbackLauncher.getFeedbackActivityComponent()
        assertThat(componentName).isNull()
    }

    @Test
    fun testLaunchFeedback_launchesSystemActivityWithUriPermissions() {
        val testReceiver = ComponentName("com.example", "FeedbackReceiver")
        val resolveInfo = ResolveInfo()
        resolveInfo.activityInfo = ActivityInfo()
        resolveInfo.activityInfo.packageName = "com.example"
        resolveInfo.activityInfo.name = "com.example.FeedbackActivity"
        resolveInfo.activityInfo.applicationInfo = ApplicationInfo()
        resolveInfo.activityInfo.applicationInfo.flags = ApplicationInfo.FLAG_SYSTEM

        whenever(packageManager.queryIntentActivitiesAsUser(any<Intent>(), any<Int>(), any<Int>()))
            .thenReturn(listOf(resolveInfo))
        whenever(userTracker.userHandle).thenReturn(UserHandle.CURRENT)

        feedbackLauncher.launchFeedback(testReceiver)
        backgroundExecutor.runAllReady()

        val intentCaptor = argumentCaptor<Intent>()
        verify(mockContext).startActivityAsUser(intentCaptor.capture(), eq(UserHandle.CURRENT))
        val capturedIntent = intentCaptor.firstValue
        assertThat(capturedIntent.action).isEqualTo(Settings.ACTION_REQUEST_FEEDBACK)
        assertThat(capturedIntent.component?.packageName).isEqualTo("com.example")
        val hasUriFlag = (capturedIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
        assertThat(hasUriFlag).isTrue()
    }

    @Test
    fun testLaunchFeedback_noSystemActivity_fallsBackToBroadcast() {
        val testReceiver = ComponentName("com.example", "FeedbackReceiver")
        whenever(packageManager.queryIntentActivitiesAsUser(any<Intent>(), any<Int>(), any<Int>()))
            .thenReturn(emptyList())
        whenever(userTracker.userHandle).thenReturn(UserHandle.CURRENT)

        feedbackLauncher.launchFeedback(testReceiver)
        backgroundExecutor.runAllReady()

        val intentCaptor = argumentCaptor<Intent>()
        verify(broadcastSender).sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.CURRENT))
        val capturedIntent = intentCaptor.firstValue
        assertThat(capturedIntent.action).isEqualTo(Settings.ACTION_REQUEST_FEEDBACK)
        assertThat(capturedIntent.component).isEqualTo(testReceiver)
    }

    @Test
    fun testGetFeedbackReceiverComponent_systemApp_returnsComponentName() {
        val resolveInfo = ResolveInfo()
        resolveInfo.activityInfo = ActivityInfo()
        resolveInfo.activityInfo.packageName = "com.example.system"
        resolveInfo.activityInfo.name = "com.example.system.FeedbackReceiver"
        resolveInfo.activityInfo.applicationInfo = ApplicationInfo()
        resolveInfo.activityInfo.applicationInfo.flags = ApplicationInfo.FLAG_SYSTEM

        whenever(
                packageManager.queryBroadcastReceiversAsUser(any<Intent>(), any<Int>(), any<Int>())
            )
            .thenReturn(listOf(resolveInfo))

        val componentName = feedbackLauncher.getFeedbackReceiverComponent()
        assertThat(componentName)
            .isEqualTo(ComponentName("com.example.system", "com.example.system.FeedbackReceiver"))
    }

    @Test
    fun testGetFeedbackReceiverComponent_nonSystemApp_returnsNull() {
        val resolveInfo = ResolveInfo()
        resolveInfo.activityInfo = ActivityInfo()
        resolveInfo.activityInfo.packageName = "com.example.thirdparty"
        resolveInfo.activityInfo.name = "com.example.thirdparty.FeedbackReceiver"
        resolveInfo.activityInfo.applicationInfo = ApplicationInfo()

        whenever(
                packageManager.queryBroadcastReceiversAsUser(any<Intent>(), any<Int>(), any<Int>())
            )
            .thenReturn(listOf(resolveInfo))

        val componentName = feedbackLauncher.getFeedbackReceiverComponent()
        assertThat(componentName).isNull()
    }
}
