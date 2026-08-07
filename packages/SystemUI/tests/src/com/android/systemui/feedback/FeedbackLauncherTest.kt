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
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.provider.Settings
import android.testing.TestableLooper
import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.broadcast.BroadcastSender
import com.android.systemui.display.data.repository.FocusedDisplayRepository
import com.android.systemui.screenshot.ImageCapture
import com.android.systemui.settings.UserTracker
import com.android.systemui.util.concurrency.FakeExecutor
import com.android.systemui.util.time.FakeSystemClock
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.spy
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
class FeedbackLauncherTest : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()

    @Mock private lateinit var mockContext: Context
    @Mock private lateinit var packageManager: PackageManager
    @Mock private lateinit var displayManager: DisplayManager
    @Mock private lateinit var imageCapture: ImageCapture
    @Mock private lateinit var userTracker: UserTracker
    @Mock private lateinit var broadcastSender: BroadcastSender
    @Mock private lateinit var focusedDisplayRepository: FocusedDisplayRepository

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
        whenever(mockContext.packageName).thenReturn(mContext.packageName)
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
                focusedDisplayRepository,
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
    @EnableFlags(Flags.FLAG_GLOBAL_ACTIONS_FEEDBACK_ACTIVITY_SCREENSHOT)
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
    @EnableFlags(Flags.FLAG_GLOBAL_ACTIONS_FEEDBACK_ACTIVITY_SCREENSHOT)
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

    @Test
    @DisableFlags(Flags.FLAG_GLOBAL_ACTIONS_FEEDBACK_ACTIVITY_SCREENSHOT)
    fun testLaunchFeedback_flagDisabled_fallsBackToBroadcast() {
        val testReceiver = ComponentName("com.example", "FeedbackReceiver")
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
    fun testGetFeedbackReceiverComponent_skipsSystemUIFeedbackReceiver() {
        val resolveInfo = ResolveInfo()
        resolveInfo.activityInfo = ActivityInfo()
        resolveInfo.activityInfo.packageName = mContext.packageName
        resolveInfo.activityInfo.name = FeedbackReceiver::class.java.name
        resolveInfo.activityInfo.applicationInfo = ApplicationInfo()
        resolveInfo.activityInfo.applicationInfo.flags = ApplicationInfo.FLAG_SYSTEM

        whenever(
                packageManager.queryBroadcastReceiversAsUser(any<Intent>(), any<Int>(), any<Int>())
            )
            .thenReturn(listOf(resolveInfo))

        val componentName = feedbackLauncher.getFeedbackReceiverComponent()
        assertThat(componentName).isNull()
    }

    @Test
    fun testSendLegacyFeedbackBroadcast_feedbackReceiver_doesNotSendBroadcast() {
        val feedbackReceiverComponent =
            ComponentName(mContext.packageName, FeedbackReceiver::class.java.name)

        feedbackLauncher.sendLegacyFeedbackBroadcast(feedbackReceiverComponent)

        verifyNoInteractions(broadcastSender)
    }

    @Test
    fun testCaptureScreenshots_usesFocusedDisplayRepository_whenAvailable() {
        val display1 = mock<Display>()
        whenever(display1.displayId).thenReturn(1)
        whenever(display1.state).thenReturn(Display.STATE_ON)

        val display2 = mock<Display>()
        whenever(display2.displayId).thenReturn(2)
        whenever(display2.state).thenReturn(Display.STATE_ON)

        whenever(displayManager.displays).thenReturn(arrayOf(display1, display2))
        whenever(focusedDisplayRepository.globallyFocusedTask).thenReturn(MutableStateFlow(null))
        whenever(focusedDisplayRepository.focusedDisplayId).thenReturn(MutableStateFlow(2))

        whenever(imageCapture.captureDisplay(any<Int>(), anyOrNull(), any<Int>())).thenAnswer {
            Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        }

        val launcher =
            spy(
                FeedbackLauncher(
                    mockContext,
                    packageManager,
                    displayManager,
                    imageCapture,
                    userTracker,
                    broadcastSender,
                    backgroundExecutor,
                    focusedDisplayRepository,
                )
            )
        doReturn(2).whenever(launcher).resolveActiveDisplayId()

        val feedbackDir = File(mContext.cacheDir, FeedbackLauncher.FEEDBACK_SCREENSHOTS_DIR)
        val uris = launcher.captureScreenshots(feedbackDir)
        assertThat(uris).hasSize(2)
        assertThat(uris[0].toString()).contains("feedback_screenshot_2_")
        assertThat(uris[1].toString()).contains("feedback_screenshot_1_")
    }
}
