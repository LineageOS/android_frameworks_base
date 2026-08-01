/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.screencapture.sharescreen.ui.viewmodel

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.packageManager
import android.content.pm.PackageManager
import android.content.testableContext
import android.media.projection.MediaProjectionAppContent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionConfig.PROJECTION_SOURCE_APP_CONTENT
import android.media.projection.MediaProjectionConfig.PROJECTION_SOURCE_DISPLAY
import android.media.projection.ReviewGrantedConsentResult
import android.os.Bundle
import android.os.UserHandle
import android.view.Display
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.uiEventLoggerFake
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.display.data.repository.displayRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.mediaprojection.appselector.data.RecentTask
import com.android.systemui.mediaprojection.data.model.MediaProjectionState
import com.android.systemui.mediaprojection.data.repository.fakeMediaProjectionRepository
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.data.repository.fakeScreenCaptureAppContentRepository
import com.android.systemui.screencapture.common.data.repository.fakeScreenCaptureRecentTaskRepository
import com.android.systemui.screencapture.common.data.repository.screenCaptureAppContentRepository
import com.android.systemui.screencapture.common.domain.model.ScreenCaptureRecentTask
import com.android.systemui.screencapture.common.repository.FakeAppContentProjectionCallback
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureTarget
import com.android.systemui.screencapture.common.ui.viewmodel.AppContentsViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.DisplaysViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.RecentTasksViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.appContentsViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.displayViewModelFactory
import com.android.systemui.screencapture.common.ui.viewmodel.displaysViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.recentTaskViewModelFactory
import com.android.systemui.screencapture.common.ui.viewmodel.recentTasksViewModel
import com.android.systemui.screencapture.sharescreen.domain.interactor.ShareScreenUiInteractor
import com.android.systemui.screencapture.sharescreen.domain.interactor.fakeMediaProjectionServiceHelperWrapper
import com.android.systemui.screencapture.sharescreen.domain.interactor.mockAsyncActivityLauncher
import com.android.systemui.screencapture.sharescreen.domain.interactor.shareScreenUiInteractor
import com.android.systemui.screencapture.sharescreen.shared.model.ShareScreenEvent
import com.android.systemui.statusbar.quickactions.sharescreen.domain.interactor.shareScreenPrivacyIndicatorInteractor
import com.android.systemui.testKosmosNew
import com.android.users.UserType
import com.google.common.truth.Truth.assertThat
import java.lang.ref.WeakReference
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenCaptureShareScreenViewModelTest : SysuiTestCase() {

    private val kosmos =
        testKosmosNew().apply {
            testableContext.orCreateTestableResources.addOverride(
                R.bool.config_largeScreenPrivacyIndicator,
                true,
            )
            screenCaptureAppContentRepository = fakeScreenCaptureAppContentRepository
        }

    private val Kosmos.fakeRecentTask by Kosmos.Fixture {
        RecentTask(
            taskId = 1,
            displayId = 2,
            userId = 3,
            topActivityComponent = ComponentName("FakeTopPackage", "FakeTopClass"),
            baseIntentComponent = ComponentName("FakeBasePackage", "FakeClass"),
            baseIntent = Intent(),
            colorBackground = 0x12345699,
            isForegroundTask = true,
            userType = UserType.MAIN,
            splitBounds = null,
        )
    }

    private val viewModel: ScreenCaptureShareScreenViewModel by lazy {
        kosmos.screenCaptureShareScreenViewModel
    }

    @Before
    fun setUp() {
        whenever(kosmos.packageManager.checkPermission(any<String>(), any<String>()))
            .thenReturn(PackageManager.PERMISSION_DENIED)

        kosmos.uiEventLoggerFake.logs.clear()

        runBlocking {
            kosmos.displayRepository.emit(
                setOf(
                    mock<Display> {
                        on { displayId } doReturn 0
                        on { name } doReturn "default display"
                    }
                )
            )
        }
    }

    private fun createConfig(
        initialSource: Int = PROJECTION_SOURCE_APP_CONTENT,
        appEnabled: Boolean = true,
        appContentEnabled: Boolean = true,
        displayEnabled: Boolean = true,
    ): MediaProjectionConfig =
        mock<MediaProjectionConfig> {
            on { initiallySelectedSource } doReturn initialSource
            on { isSourceEnabled(PROJECTION_SOURCE_APP_CONTENT) } doReturn appContentEnabled
            on { isSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_APP) } doReturn appEnabled
            on { isSourceEnabled(PROJECTION_SOURCE_DISPLAY) } doReturn displayEnabled
        }

    private fun setupViewModel(config: MediaProjectionConfig, hostTaskId: Int = -1) {
        kosmos.shareScreenUiInteractor.initialize(
            projection = null,
            reviewGrantedConsentRequired = true,
            hostUserHandle = UserHandle.CURRENT,
            uid = 100,
            packageName = context.packageName,
            hostTaskId = hostTaskId,
            initialDisplayId = 0,
            config = config,
        )
        viewModel.activateIn(kosmos.testScope)

        kosmos.fakeMediaProjectionRepository.mediaProjectionState.value =
            MediaProjectionState.NotProjecting
    }

    @Test
    fun label_isSanitized() {
        kosmos.runTest {
            val testCases =
                listOf(
                    "Normal Label" to "Normal Label",
                    "Label with\nNewline" to "Label with Newline",
                    "Label with\r\nNewline" to "Label with Newline",
                    "Label with  Multiple  Spaces" to "Label with Multiple Spaces",
                    "Label with \u0000 Control Char" to "Label with Control Char",
                    "A".repeat(120) to "A".repeat(97) + "…",
                )

            // Activate once at the start
            viewModel.activateIn(kosmos.testScope)

            for ((input, expected) in testCases) {
                val config =
                    mock<MediaProjectionConfig> {
                        on { requesterHint } doReturn input
                        on { initiallySelectedSource } doReturn PROJECTION_SOURCE_APP_CONTENT
                        on { isSourceEnabled(any()) } doReturn true
                    }

                // Update the interactor directly without calling setupViewModel (which
                // re-activates)
                kosmos.shareScreenUiInteractor.initialize(
                    projection = null,
                    reviewGrantedConsentRequired = true,
                    hostUserHandle = UserHandle.CURRENT,
                    uid = 100,
                    packageName = context.packageName,
                    hostTaskId = -1,
                    initialDisplayId = 0,
                    config = config,
                )

                // Note: BidiFormatter might add directional marks (\u200E or \u200F)
                // depending on locale, so we check if it contains the expected sanitized text.
                assertThat(viewModel.requesterHint).contains(expected)
            }
        }
    }

    @Test
    fun initialState_initialSourceIsAppContent_showsAppContentsViewModel() {
        kosmos.runTest {
            setupViewModel(config = createConfig(initialSource = PROJECTION_SOURCE_APP_CONTENT))

            // Assert that the initial values are as expected upon creation and activation.
            assertThat(viewModel.currentCategoryViewModel)
                .isInstanceOf(AppContentsViewModel::class.java)

            assertThat(viewModel.isUiVisible).isTrue()
        }
    }

    @Test
    fun initialState_initialSourceIsEntireScreen_showsDisplaysViewModel() {
        kosmos.runTest {
            // Setup the interactor for this specific test case.
            setupViewModel(config = createConfig(initialSource = PROJECTION_SOURCE_DISPLAY))

            // Assert that the initial values are as expected upon creation and activation.
            assertThat(viewModel.currentCategoryViewModel)
                .isInstanceOf(DisplaysViewModel::class.java)
            assertThat(viewModel.isUiVisible).isTrue()
        }
    }

    @Test
    fun initialState_appContentSharingDisabled_showsAppSharing() {
        kosmos.runTest {
            // Setup the interactor for this specific test case.
            setupViewModel(config = createConfig(appContentEnabled = false))

            assertThat(viewModel.isAppContentSharingEnabled).isFalse()
            assertThat(viewModel.currentCategoryViewModel)
                .isInstanceOf(RecentTasksViewModel::class.java)
        }
    }

    @Test
    fun initialState_appAndAppContentSharingDisabled_showsDisplaySharing() {
        kosmos.runTest {
            // Setup the interactor for this specific test case.
            setupViewModel(config = createConfig(appEnabled = false, appContentEnabled = false))

            assertThat(viewModel.isAppContentSharingEnabled).isFalse()
            assertThat(viewModel.isAppSharingEnabled).isFalse()
            assertThat(viewModel.currentCategoryViewModel)
                .isInstanceOf(DisplaysViewModel::class.java)
        }
    }

    @Test
    fun initialState_appContentSharingEnabledInConfigButServiceMissing_hidesAppContentSharing() {
        kosmos.runTest {
            // AppContent service is missing for the host package.
            kosmos.fakeScreenCaptureAppContentRepository.setServicePresent(
                context.packageName,
                UserHandle.CURRENT,
                isPresent = false,
            )

            setupViewModel(config = createConfig(appContentEnabled = true))

            // Result: Disabled because service is missing
            assertThat(viewModel.isAppContentSharingEnabled).isFalse()
            // Should fallback to RecentTasks instead of AppContents
            assertThat(viewModel.currentCategoryViewModel)
                .isInstanceOf(RecentTasksViewModel::class.java)
        }
    }

    @Test
    fun initialState_appContentServiceMissingAndAppSharingDisabled_showsDisplaySharing() {
        kosmos.runTest {
            // AppContent service is missing for the host package.
            kosmos.fakeScreenCaptureAppContentRepository.setServicePresent(
                context.packageName,
                UserHandle.CURRENT,
                isPresent = false,
            )

            setupViewModel(config = createConfig(appEnabled = false))

            assertThat(viewModel.isAppContentSharingEnabled).isFalse()
            assertThat(viewModel.isAppSharingEnabled).isFalse()
            // Both AppContent (no service) and App (config disabled) are out, so show Display
            assertThat(viewModel.currentCategoryViewModel)
                .isInstanceOf(DisplaysViewModel::class.java)
        }
    }

    @Test
    fun initialState_appContentServiceMissing_startsInRecentTasks() {
        kosmos.runTest {
            // AppContent service is missing for the host package.
            kosmos.fakeScreenCaptureAppContentRepository.setServicePresent(
                context.packageName,
                UserHandle.CURRENT,
                isPresent = false,
            )

            // Setup the interactor.
            kosmos.shareScreenUiInteractor.initialize(
                projection = null,
                reviewGrantedConsentRequired = true,
                hostUserHandle = UserHandle.CURRENT,
                uid = 100,
                packageName = context.packageName,
                hostTaskId = 123,
                initialDisplayId = 0,
                config = createConfig(initialSource = PROJECTION_SOURCE_APP_CONTENT),
            )

            // Result: Should already be RecentTasksViewModel upon construction.
            assertThat(viewModel.isAppContentSharingEnabled).isFalse()
            assertThat(viewModel.currentCategoryViewModel)
                .isInstanceOf(RecentTasksViewModel::class.java)
        }
    }

    @Test
    fun onShareClicked_appTarget_sharingApproved() {
        kosmos.runTest {
            setupViewModel(config = createConfig())
            val isChipVisible by
                collectLastValue(kosmos.shareScreenPrivacyIndicatorInteractor.isChipVisible)
            val sharingState by collectLastValue(kosmos.shareScreenUiInteractor.sharingState)
            assertThat(isChipVisible).isFalse()
            val target = ScreenCaptureTarget.App(displayId = 1, taskId = 42)
            val fakeRecentTaskViewModel =
                kosmos.recentTaskViewModelFactory.create(
                    ScreenCaptureRecentTask(kosmos.fakeRecentTask)
                )

            // Setup the interactor's dependencies for this specific test.
            kosmos.fakeScreenCaptureRecentTaskRepository.setRecentTasks(kosmos.fakeRecentTask)
            doAnswer {
                    // Immediately invoke the callback to simulate activity start.
                    it.getArgument<(Int) -> Unit>(2).invoke(ActivityManager.START_SUCCESS)

                    kosmos.fakeMediaProjectionRepository.mediaProjectionState.value =
                        MediaProjectionState.Projecting.SingleTask(
                            hostPackage = "FakeBasePackage",
                            hostDeviceName = null,
                            task = mock(),
                        )
                    true
                }
                .whenever(kosmos.mockAsyncActivityLauncher)
                .startActivityFromRecents(any(), any(), any())
            kosmos.fakeMediaProjectionServiceHelperWrapper // Ensure the fake is initialized.

            viewModel.setCaptureCategoryViewModel(target)
            kosmos.recentTasksViewModel.setSelectedItemViewModel(fakeRecentTaskViewModel)

            kosmos.uiEventLoggerFake.logs.clear()
            viewModel.onShareClicked()

            // Verify UI is hidden
            assertThat(viewModel.isUiVisible).isFalse()
            // Verify chip is shown
            assertThat(isChipVisible).isEqualTo(!Flags.shareScreenPrivacyIndicator())
            // Verify the sharing state is updated to [Approved].
            assertThat(sharingState)
                .isInstanceOf(ShareScreenUiInteractor.SharingState.Approved::class.java)

            with(kosmos.fakeMediaProjectionServiceHelperWrapper) {
                assertThat(setReviewedConsentIfNeededCallCount).isEqualTo(1)
                assertThat(lastSetReviewedConsentResult)
                    .isEqualTo(ReviewGrantedConsentResult.RECORD_CONTENT_TASK)
            }
            val log = kosmos.uiEventLoggerFake.get(0)
            assertThat(log.eventId)
                .isEqualTo(ShareScreenEvent.LARGE_SCREEN_SHARING_APP_SHARING_APPROVED.id)
            assertThat(log.uid).isEqualTo(100)
            assertThat(log.packageName).isEqualTo(context.packageName)
        }
    }

    @Test
    fun onShareClicked_foregroundHostAppTarget_sharingApprovedWithoutLaunch() {
        kosmos.runTest {
            val projection = mock<android.media.projection.IMediaProjection>()
            val hostTaskId = 42
            // Matching hostTaskId and taskId=42 ensures we skip launch.
            setupViewModel(config = createConfig(), hostTaskId = hostTaskId)

            // Re-initialize to provide the mock projection
            kosmos.shareScreenUiInteractor.initialize(
                projection = projection,
                reviewGrantedConsentRequired = true,
                hostUserHandle = UserHandle.of(100),
                uid = 100,
                packageName = context.packageName,
                hostTaskId = hostTaskId,
                initialDisplayId = 0,
                config = createConfig(),
            )

            val sharingState by collectLastValue(kosmos.shareScreenUiInteractor.sharingState)
            val target = ScreenCaptureTarget.App(displayId = 0, taskId = hostTaskId)

            // Task matches host package, host ID, and is foreground
            val hostRecentTask =
                RecentTask(
                    taskId = hostTaskId,
                    displayId = 0,
                    userId = 100,
                    topActivityComponent = ComponentName(context.packageName, "HostClass"),
                    baseIntentComponent = ComponentName(context.packageName, "HostClass"),
                    baseIntent = Intent(),
                    colorBackground = 0,
                    isForegroundTask = true,
                    userType = UserType.MAIN,
                    splitBounds = null,
                )
            val fakeRecentTaskViewModel =
                kosmos.recentTaskViewModelFactory.create(ScreenCaptureRecentTask(hostRecentTask))

            kosmos.fakeScreenCaptureRecentTaskRepository.setRecentTasks(hostRecentTask)
            kosmos.fakeMediaProjectionServiceHelperWrapper // Ensure the fake is initialized.

            viewModel.setCaptureCategoryViewModel(target)
            kosmos.recentTasksViewModel.setSelectedItemViewModel(fakeRecentTaskViewModel)

            kosmos.uiEventLoggerFake.logs.clear()

            viewModel.onShareClicked()

            // Verify the sharing state is updated to [Approved].
            assertThat(sharingState)
                .isInstanceOf(ShareScreenUiInteractor.SharingState.Approved::class.java)

            // Verify setLaunchCookie and taskId were set on the projection binder
            org.mockito.kotlin.verify(projection).setLaunchCookie(any())
            org.mockito.kotlin.verify(projection).setTaskId(hostTaskId)

            // Verify AsyncActivityLauncher was NEVER called
            org.mockito.kotlin
                .verify(kosmos.mockAsyncActivityLauncher, org.mockito.kotlin.never())
                .startActivityFromRecents(any(), any(), any())

            val log = kosmos.uiEventLoggerFake.get(0)
            assertThat(log.eventId)
                .isEqualTo(ShareScreenEvent.LARGE_SCREEN_SHARING_APP_SHARING_APPROVED.id)
            assertThat(log.uid).isEqualTo(100)
            assertThat(log.packageName).isEqualTo(context.packageName)
        }
    }

    @Test
    fun onShareClicked_pwaHostAppTargetInForeground_sharingApprovedWithoutLaunch() {
        kosmos.runTest {
            val projection = mock<android.media.projection.IMediaProjection>()
            val hostTaskId = 123
            val pwaPackageName = "com.google.android.apps.tachyon"
            val chromePackageName = "com.android.chrome"

            // Initialize the interactor with Chrome as the host package,
            // but Task 123 as the host task.
            kosmos.shareScreenUiInteractor.initialize(
                projection = projection,
                reviewGrantedConsentRequired = true,
                hostUserHandle = UserHandle.of(100),
                uid = 100,
                packageName = chromePackageName,
                initialDisplayId = 0,
                config = mock(),
                hostTaskId = hostTaskId,
            )
            viewModel.activateIn(kosmos.testScope)

            val sharingState by collectLastValue(kosmos.shareScreenUiInteractor.sharingState)
            val target = ScreenCaptureTarget.App(displayId = 0, taskId = hostTaskId)

            // Mock the task: It has the PWA package name (tachyon),
            // but the same Task ID (123) and is in the foreground.
            val pwaTask =
                RecentTask(
                    taskId = hostTaskId,
                    displayId = 0,
                    userId = 100,
                    topActivityComponent = ComponentName(pwaPackageName, "MeetingActivity"),
                    baseIntentComponent = ComponentName(pwaPackageName, "MeetingActivity"),
                    baseIntent = Intent(),
                    colorBackground = 0,
                    isForegroundTask = true,
                    userType = UserType.MAIN,
                    splitBounds = null,
                )
            val fakeRecentTaskViewModel =
                kosmos.recentTaskViewModelFactory.create(ScreenCaptureRecentTask(pwaTask))
            kosmos.fakeScreenCaptureRecentTaskRepository.setRecentTasks(pwaTask)

            viewModel.setCaptureCategoryViewModel(target)
            kosmos.recentTasksViewModel.setSelectedItemViewModel(fakeRecentTaskViewModel)
            kosmos.fakeMediaProjectionServiceHelperWrapper

            viewModel.onShareClicked()

            assertThat(sharingState)
                .isInstanceOf(ShareScreenUiInteractor.SharingState.Approved::class.java)
            org.mockito.kotlin
                .verify(kosmos.mockAsyncActivityLauncher, org.mockito.kotlin.never())
                .startActivityFromRecents(any(), any(), any())
            org.mockito.kotlin.verify(projection).setTaskId(hostTaskId)
        }
    }

    @Test
    fun onShareClicked_foregroundOtherAppTarget_sharingApprovedWithLaunch() {
        kosmos.runTest {
            setupViewModel(config = createConfig())
            val sharingState by collectLastValue(kosmos.shareScreenUiInteractor.sharingState)
            val target = ScreenCaptureTarget.App(displayId = 0, taskId = 42)

            // Task does NOT match host package but is foreground
            val otherRecentTask =
                RecentTask(
                    taskId = 42,
                    displayId = 0,
                    userId = 100,
                    topActivityComponent = ComponentName("OtherPackage", "OtherClass"),
                    baseIntentComponent = ComponentName("OtherPackage", "OtherClass"),
                    baseIntent = Intent(),
                    colorBackground = 0,
                    isForegroundTask = true,
                    userType = UserType.MAIN,
                    splitBounds = null,
                )
            val fakeRecentTaskViewModel =
                kosmos.recentTaskViewModelFactory.create(ScreenCaptureRecentTask(otherRecentTask))

            kosmos.fakeScreenCaptureRecentTaskRepository.setRecentTasks(otherRecentTask)
            doAnswer {
                    // Immediately invoke the callback to simulate activity start.
                    it.getArgument<(Int) -> Unit>(2).invoke(ActivityManager.START_SUCCESS)
                    true
                }
                .whenever(kosmos.mockAsyncActivityLauncher)
                .startActivityFromRecents(any(), any(), any())
            kosmos.fakeMediaProjectionServiceHelperWrapper // Ensure the fake is initialized.

            viewModel.setCaptureCategoryViewModel(target)
            kosmos.recentTasksViewModel.setSelectedItemViewModel(fakeRecentTaskViewModel)

            kosmos.uiEventLoggerFake.logs.clear()
            viewModel.onShareClicked()

            // Verify the sharing state is updated to [Approved].
            assertThat(sharingState)
                .isInstanceOf(ShareScreenUiInteractor.SharingState.Approved::class.java)

            // Verify AsyncActivityLauncher WAS called
            org.mockito.kotlin
                .verify(kosmos.mockAsyncActivityLauncher, org.mockito.kotlin.atLeastOnce())
                .startActivityFromRecents(any(), any(), any())

            val log = kosmos.uiEventLoggerFake.get(0)
            assertThat(log.eventId)
                .isEqualTo(ShareScreenEvent.LARGE_SCREEN_SHARING_APP_SHARING_APPROVED.id)
            assertThat(log.uid).isEqualTo(100)
            assertThat(log.packageName).isEqualTo(context.packageName)
        }
    }

    @Test
    fun onShareClicked_samePackageDifferentTaskId_sharingApprovedWithLaunch() {
        kosmos.runTest {
            val hostTaskId = 1000
            val targetTaskId = 2000
            setupViewModel(config = createConfig(), hostTaskId = hostTaskId)

            val sharingState by collectLastValue(kosmos.shareScreenUiInteractor.sharingState)
            val target = ScreenCaptureTarget.App(displayId = 0, taskId = targetTaskId)

            // Same package as host, but DIFFERENT taskId.
            val otherWindowTask =
                RecentTask(
                    taskId = targetTaskId,
                    displayId = 0,
                    userId = UserHandle.CURRENT.identifier,
                    topActivityComponent = ComponentName(context.packageName, "OtherWindow"),
                    baseIntentComponent = ComponentName(context.packageName, "OtherWindow"),
                    baseIntent = Intent(),
                    colorBackground = 0,
                    isForegroundTask = true,
                    userType = UserType.MAIN,
                    splitBounds = null,
                )
            val fakeRecentTaskViewModel =
                kosmos.recentTaskViewModelFactory.create(ScreenCaptureRecentTask(otherWindowTask))

            kosmos.fakeScreenCaptureRecentTaskRepository.setRecentTasks(otherWindowTask)

            val mockUserPackageManager = mock<PackageManager>()
            whenever(mockUserPackageManager.getLaunchIntentForPackage(any<String>()))
                .thenReturn(Intent())
            val mockUserContext = mock<Context>()
            whenever(mockUserContext.packageManager).thenReturn(mockUserPackageManager)
            context.prepareCreateContextAsUser(UserHandle.CURRENT, mockUserContext)

            val bundleCaptor = ArgumentCaptor.forClass(Bundle::class.java)
            doAnswer {
                    it.getArgument<(Int) -> Unit>(2).invoke(ActivityManager.START_SUCCESS)
                    true
                }
                .whenever(kosmos.mockAsyncActivityLauncher)
                .startActivityFromRecents(any(), bundleCaptor.capture(), any())
            kosmos.fakeMediaProjectionServiceHelperWrapper

            viewModel.setCaptureCategoryViewModel(target)
            kosmos.recentTasksViewModel.setSelectedItemViewModel(fakeRecentTaskViewModel)

            viewModel.onShareClicked()

            // Verify launch WAS triggered.
            org.mockito.kotlin
                .verify(kosmos.mockAsyncActivityLauncher, org.mockito.kotlin.atLeastOnce())
                .startActivityFromRecents(any(), any(), any())

            // Verify that the launch targeted the correct Task ID.
            // "android.activity.launchTaskId" is the internal key used by ActivityOptions.
            assertThat(bundleCaptor.value.getInt("android.activity.launchTaskId"))
                .isEqualTo(targetTaskId)
        }
    }

    @Test
    fun onShareClicked_nonForegroundHostAppTarget_sharingApprovedWithLaunch() {
        kosmos.runTest {
            val hostTaskId = 42
            setupViewModel(config = createConfig(), hostTaskId = hostTaskId)
            val sharingState by collectLastValue(kosmos.shareScreenUiInteractor.sharingState)
            val target = ScreenCaptureTarget.App(displayId = 0, taskId = hostTaskId)

            // Task matches host ID, but is NOT foreground. Optimization should NOT trigger.
            val hostRecentTask =
                RecentTask(
                    taskId = hostTaskId,
                    displayId = 0,
                    userId = UserHandle.CURRENT.identifier,
                    topActivityComponent = ComponentName(context.packageName, "HostClass"),
                    baseIntentComponent = ComponentName(context.packageName, "HostClass"),
                    baseIntent = Intent(),
                    colorBackground = 0,
                    isForegroundTask = false,
                    userType = UserType.MAIN,
                    splitBounds = null,
                )
            val fakeRecentTaskViewModel =
                kosmos.recentTaskViewModelFactory.create(ScreenCaptureRecentTask(hostRecentTask))

            kosmos.fakeScreenCaptureRecentTaskRepository.setRecentTasks(hostRecentTask)

            val mockUserPackageManager = mock<PackageManager>()
            whenever(mockUserPackageManager.getLaunchIntentForPackage(any<String>()))
                .thenReturn(Intent())
            val mockUserContext = mock<Context>()
            whenever(mockUserContext.packageManager).thenReturn(mockUserPackageManager)
            context.prepareCreateContextAsUser(UserHandle.CURRENT, mockUserContext)

            doAnswer {
                    // Immediately invoke the callback to simulate activity start.
                    it.getArgument<(Int) -> Unit>(2).invoke(ActivityManager.START_SUCCESS)
                    true
                }
                .whenever(kosmos.mockAsyncActivityLauncher)
                .startActivityFromRecents(any(), any(), any())
            kosmos.fakeMediaProjectionServiceHelperWrapper // Ensure the fake is initialized.

            viewModel.setCaptureCategoryViewModel(target)
            kosmos.recentTasksViewModel.setSelectedItemViewModel(fakeRecentTaskViewModel)

            kosmos.uiEventLoggerFake.logs.clear()
            viewModel.onShareClicked()

            // Verify the sharing state is updated to [Approved].
            assertThat(sharingState)
                .isInstanceOf(ShareScreenUiInteractor.SharingState.Approved::class.java)

            // Verify AsyncActivityLauncher WAS called despite being matching IDs
            org.mockito.kotlin
                .verify(kosmos.mockAsyncActivityLauncher, org.mockito.kotlin.atLeastOnce())
                .startActivityFromRecents(any(), any(), any())

            val log = kosmos.uiEventLoggerFake.get(0)
            assertThat(log.eventId)
                .isEqualTo(ShareScreenEvent.LARGE_SCREEN_SHARING_APP_SHARING_APPROVED.id)
            assertThat(log.uid).isEqualTo(100)
            assertThat(log.packageName).isEqualTo(context.packageName)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun onShareClicked_displayTarget_sharingApproved() {
        kosmos.runTest {
            setupViewModel(config = createConfig())
            val target = ScreenCaptureTarget.Fullscreen(displayId = 42)
            val fakeAndroidDisplay =
                mock<Display> {
                    on { displayId } doReturn 42
                    on { name } doReturn "test display"
                }
            kosmos.displayRepository.emit(setOf(fakeAndroidDisplay))
            viewModel.setCaptureCategoryViewModel(target)

            val display = kosmos.displaysViewModel.items.value!!.first()
            val fakeDisplayViewModel = displayViewModelFactory.create(display)
            kosmos.displaysViewModel.setSelectedItemViewModel(fakeDisplayViewModel)
            kosmos.fakeMediaProjectionServiceHelperWrapper // Ensure the fake is initialized.

            kosmos.uiEventLoggerFake.logs.clear()
            viewModel.onShareClicked()

            kosmos.fakeMediaProjectionRepository.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(
                    hostPackage = "test",
                    hostDeviceName = null,
                )

            val sharingState by collectLastValue(kosmos.shareScreenUiInteractor.sharingState)
            assertThat(sharingState)
                .isInstanceOf(ShareScreenUiInteractor.SharingState.Approved::class.java)

            with(kosmos.fakeMediaProjectionServiceHelperWrapper) {
                assertThat(setReviewedConsentIfNeededCallCount).isEqualTo(1)
                assertThat(lastSetReviewedConsentResult)
                    .isEqualTo(ReviewGrantedConsentResult.RECORD_CONTENT_DISPLAY)
            }
            val log = kosmos.uiEventLoggerFake.get(0)
            assertThat(log.eventId)
                .isEqualTo(ShareScreenEvent.LARGE_SCREEN_SHARING_DISPLAY_SHARING_APPROVED.id)
            assertThat(log.uid).isEqualTo(100)
            assertThat(log.packageName).isEqualTo(context.packageName)
        }
    }

    @Test
    fun onCloseClicked_sharingDenied() {
        kosmos.runTest {
            setupViewModel(config = createConfig())
            val sharingState by collectLastValue(kosmos.shareScreenUiInteractor.sharingState)
            viewModel.onCloseClicked()
            assertThat(sharingState).isEqualTo(ShareScreenUiInteractor.SharingState.Denied)
        }
    }

    @Test
    fun onCloseClicked_logsCloseEvent() {
        kosmos.runTest {
            setupViewModel(config = createConfig())
            kosmos.uiEventLoggerFake.logs.clear()

            viewModel.onCloseClicked()

            assertThat(kosmos.uiEventLoggerFake.numLogs()).isEqualTo(1)
            assertThat(kosmos.uiEventLoggerFake.eventId(0))
                .isEqualTo(ShareScreenEvent.LARGE_SCREEN_SHARING_CANCEL_BY_CLOSE_BUTTON.id)
        }
    }

    @Test
    fun onClose_backGesture_logsCloseEvent() {
        kosmos.runTest {
            kosmos.shareScreenUiInteractor.initialize(
                projection = null,
                reviewGrantedConsentRequired = true,
                hostUserHandle = UserHandle.CURRENT,
                uid = 100,
                packageName = context.packageName,
                hostTaskId = -1,
                initialDisplayId = 0,
                config = createConfig(),
            )
            kosmos.uiEventLoggerFake.logs.clear()

            kosmos.shareScreenUiInteractor.onClose(
                ShareScreenEvent.LARGE_SCREEN_SHARING_CANCEL_BY_BACK_NAVIGATION
            )

            assertThat(kosmos.uiEventLoggerFake.numLogs()).isEqualTo(1)
            assertThat(kosmos.uiEventLoggerFake.eventId(0))
                .isEqualTo(ShareScreenEvent.LARGE_SCREEN_SHARING_CANCEL_BY_BACK_NAVIGATION.id)
        }
    }

    @Test
    fun onClose_activityFinish_logsCloseEvent() {
        kosmos.runTest {
            kosmos.shareScreenUiInteractor.initialize(
                projection = null,
                reviewGrantedConsentRequired = true,
                hostUserHandle = UserHandle.CURRENT,
                uid = 100,
                packageName = context.packageName,
                hostTaskId = -1,
                initialDisplayId = 0,
                config = createConfig(),
            )
            kosmos.uiEventLoggerFake.logs.clear()

            kosmos.shareScreenUiInteractor.onClose(
                ShareScreenEvent.LARGE_SCREEN_SHARING_CANCEL_BY_ACTIVITY_FINISH
            )

            assertThat(kosmos.uiEventLoggerFake.numLogs()).isEqualTo(1)
            assertThat(kosmos.uiEventLoggerFake.eventId(0))
                .isEqualTo(ShareScreenEvent.LARGE_SCREEN_SHARING_CANCEL_BY_ACTIVITY_FINISH.id)
        }
    }

    @Test
    fun onShareClicked_appContentTarget_sharingApprovedWithoutAudio() =
        verifyAppContentTargetSharingApproved(
            captureAudio = false,
            expectedEvent =
                ShareScreenEvent.LARGE_SCREEN_SHARING_APP_CONTENT_SHARING_APPROVED_WITHOUT_AUDIO,
        )

    @Test
    fun onShareClicked_appContentTarget_sharingApprovedWithAudio() =
        verifyAppContentTargetSharingApproved(
            captureAudio = true,
            expectedEvent =
                ShareScreenEvent.LARGE_SCREEN_SHARING_APP_CONTENT_SHARING_APPROVED_WITH_AUDIO,
        )

    @Test
    fun setCaptureCategoryViewModel_appTarget_logsAppSelected() {
        kosmos.runTest {
            setupViewModel(config = createConfig())
            val target = ScreenCaptureTarget.App(displayId = 1, taskId = 42)

            viewModel.setCaptureCategoryViewModel(target)

            assertThat(kosmos.uiEventLoggerFake.numLogs()).isEqualTo(1)
            assertThat(kosmos.uiEventLoggerFake.eventId(0))
                .isEqualTo(ShareScreenEvent.LARGE_SCREEN_SHARING_APP_SELECTED.id)
        }
    }

    @Test
    fun setCaptureCategoryViewModel_appContentTarget_logsAppContentSelected() {
        kosmos.runTest {
            setupViewModel(config = createConfig())
            val target = ScreenCaptureTarget.AppContent(contentId = 123)

            viewModel.setCaptureCategoryViewModel(target)

            assertThat(kosmos.uiEventLoggerFake.numLogs()).isEqualTo(1)
            assertThat(kosmos.uiEventLoggerFake.eventId(0))
                .isEqualTo(ShareScreenEvent.LARGE_SCREEN_SHARING_APP_CONTENT_SELECTED.id)
        }
    }

    @Test
    fun setCaptureCategoryViewModel_displayTarget_logsDisplaySelected() {
        kosmos.runTest {
            setupViewModel(config = createConfig())
            val target = ScreenCaptureTarget.Fullscreen(displayId = 42)

            viewModel.setCaptureCategoryViewModel(target)

            assertThat(kosmos.uiEventLoggerFake.numLogs()).isEqualTo(1)
            assertThat(kosmos.uiEventLoggerFake.eventId(0))
                .isEqualTo(ShareScreenEvent.LARGE_SCREEN_SHARING_DISPLAY_SELECTED.id)
        }
    }

    private fun verifyAppContentTargetSharingApproved(
        captureAudio: Boolean,
        expectedEvent: ShareScreenEvent,
    ) {
        kosmos.runTest {
            setupViewModel(config = createConfig())
            val isChipVisible by
                collectLastValue(kosmos.shareScreenPrivacyIndicatorInteractor.isChipVisible)
            val sharingState by collectLastValue(kosmos.shareScreenUiInteractor.sharingState)
            assertThat(isChipVisible).isFalse()

            // The view model starts in the App Contents tab.
            val target = ScreenCaptureTarget.AppContent(contentId = 123)
            val appContentsViewModel = viewModel.currentCategoryViewModel as AppContentsViewModel

            // Create a fake app content target and its view model.
            val fakeMediaProjectionAppContent =
                MediaProjectionAppContent.Builder(123)
                    .setThumbnail(createBitmap(200, 100))
                    .setTitle("FakeLabel")
                    .build()
            val fakeCallback = FakeAppContentProjectionCallback(context)

            // Populate the view model with the fake target.
            kosmos.fakeScreenCaptureRecentTaskRepository.setRecentTasks(kosmos.fakeRecentTask)
            kosmos.fakeScreenCaptureAppContentRepository.setAppContentSuccess(
                packageName = context.packageName,
                user = UserHandle.CURRENT,
                listOf(fakeMediaProjectionAppContent),
                WeakReference(fakeCallback),
            )

            // Select the fake item.
            val appContentItem = appContentsViewModel.items.value?.first()
            val appContentItemViewModel = appContentItem?.let {
                appContentsViewModel.createViewModelFor(it)
            }
            viewModel.setCaptureCategoryViewModel(target)
            appContentsViewModel.setSelectedItemViewModel(appContentItemViewModel)

            appContentsViewModel.setCaptureAudio(captureAudio)
            kosmos.fakeMediaProjectionServiceHelperWrapper // Ensure the fake is initialized.

            // Act
            kosmos.uiEventLoggerFake.logs.clear()
            viewModel.onShareClicked()

            kosmos.fakeMediaProjectionRepository.mediaProjectionState.value =
                MediaProjectionState.Projecting.SingleTask(
                    hostPackage = "FakeBasePackage",
                    hostDeviceName = null,
                    task = mock(),
                )

            // Assert
            assertThat(viewModel.isUiVisible).isFalse()
            assertThat(isChipVisible).isEqualTo(!Flags.shareScreenPrivacyIndicator())
            assertThat(sharingState)
                .isInstanceOf(ShareScreenUiInteractor.SharingState.Approved::class.java)

            with(kosmos.fakeMediaProjectionServiceHelperWrapper) {
                assertThat(setReviewedConsentIfNeededCallCount).isEqualTo(1)
                assertThat(lastSetReviewedConsentResult)
                    .isEqualTo(ReviewGrantedConsentResult.RECORD_CONTENT_APP_CONTENT)
            }
            val log = kosmos.uiEventLoggerFake.get(0)
            assertThat(log.eventId).isEqualTo(expectedEvent.id)
            assertThat(log.uid).isEqualTo(100)
            assertThat(log.packageName).isEqualTo(context.packageName)
        }
    }

    @Test
    fun setCaptureCategoryViewModel_clearsSelectionOnAllCategories() {
        kosmos.runTest {
            setupViewModel(config = createConfig())

            // Retrieve the actual appContentsViewModel instance from the production ViewModel
            val appContentsViewModel =
                viewModel.currentCategoryViewModel
                    as com.android.systemui.screencapture.common.ui.viewmodel.AppContentsViewModel

            // Set selections on all view models
            val fakeRecentTaskViewModel =
                kosmos.recentTaskViewModelFactory.create(
                    ScreenCaptureRecentTask(kosmos.fakeRecentTask)
                )
            kosmos.recentTasksViewModel.setSelectedItemViewModel(fakeRecentTaskViewModel)
            kosmos.displaysViewModel.setSelectedItemViewModel(
                mock<com.android.systemui.screencapture.common.ui.viewmodel.DisplayViewModel>()
            )
            appContentsViewModel.setSelectedItemViewModel(
                mock<com.android.systemui.screencapture.common.ui.viewmodel.AppContentViewModel>()
            )

            // Verify they were set
            assertThat(kosmos.recentTasksViewModel.selectedItemViewModel.value).isNotNull()
            assertThat(kosmos.displaysViewModel.selectedItemViewModel.value).isNotNull()
            assertThat(appContentsViewModel.selectedItemViewModel.value).isNotNull()

            // Act: Switch category
            viewModel.setCaptureCategoryViewModel(ScreenCaptureTarget.Fullscreen(displayId = 0))

            // Assert: Verify all selection states are cleared/reset to null
            assertThat(kosmos.recentTasksViewModel.selectedItemViewModel.value).isNull()
            assertThat(kosmos.displaysViewModel.selectedItemViewModel.value).isNull()
            assertThat(appContentsViewModel.selectedItemViewModel.value).isNull()
        }
    }
}
