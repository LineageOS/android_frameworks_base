/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.chips.casttootherdevice.ui.viewmodel

import android.content.Context
import android.content.DialogInterface
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper.RunWithLooper
import android.view.View
import android.view.ViewRootImpl
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.animation.Expandable
import com.android.systemui.animation.mockDialogTransitionAnimator
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testCase
import com.android.systemui.kosmos.testScope
import com.android.systemui.mediaprojection.data.model.MediaProjectionState
import com.android.systemui.mediaprojection.data.repository.fakeMediaProjectionRepository
import com.android.systemui.mediaprojection.taskswitcher.FakeActivityTaskManager.Companion.createTask
import com.android.systemui.mediarouter.data.repository.fakeMediaRouterRepository
import com.android.systemui.res.R
import com.android.systemui.statusbar.chips.casttootherdevice.ui.view.EndCastScreenToOtherDeviceDialogDelegate
import com.android.systemui.statusbar.chips.casttootherdevice.ui.view.EndGenericCastToOtherDeviceDialogDelegate
import com.android.systemui.statusbar.chips.mediaprojection.domain.interactor.MediaProjectionChipInteractorTest.Companion.CAST_TO_OTHER_DEVICES_PACKAGE
import com.android.systemui.statusbar.chips.mediaprojection.domain.interactor.MediaProjectionChipInteractorTest.Companion.NORMAL_PACKAGE
import com.android.systemui.statusbar.chips.mediaprojection.domain.interactor.MediaProjectionChipInteractorTest.Companion.setUpPackageManagerForMediaProjection
import com.android.systemui.statusbar.chips.ui.model.Chronometer
import com.android.systemui.statusbar.chips.ui.model.ColorsModel
import com.android.systemui.statusbar.chips.ui.model.EventTime
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import com.android.systemui.statusbar.chips.ui.view.ChipBackgroundContainer
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipsWithNotifsViewModelTest.Companion.getStopActionFromDialog
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.mockSystemUIDialogFactory
import com.android.systemui.statusbar.policy.CastDevice
import com.android.systemui.testKosmos
import com.android.systemui.util.time.fakeSystemClock
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper(setAsMainLooper = true)
class CastToOtherDeviceChipViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos().also { it.testCase = this }
    private val testScope = kosmos.testScope
    private val mediaProjectionRepo = kosmos.fakeMediaProjectionRepository
    private val mediaRouterRepo = kosmos.fakeMediaRouterRepository
    private val systemClock = kosmos.fakeSystemClock

    private val mockScreenCastDialog = mock<SystemUIDialog>()
    private val mockGenericCastDialog = mock<SystemUIDialog>()
    private val chipBackgroundView =
        mock<ChipBackgroundContainer> { on { context } doReturn context }
    private val chipView =
        mock<View> {
            on {
                requireViewById<ChipBackgroundContainer>(R.id.ongoing_activity_chip_background)
            } doReturn chipBackgroundView
            on { context } doReturn context
        }
    private val viewRootImpl = mock<ViewRootImpl> { on { view } doReturn chipView }
    private val dialogTransitionController =
        mock<DialogTransitionAnimator.Controller> { on { viewRoot } doReturn viewRootImpl }
    private val mockExpandable: Expandable =
        mock<Expandable> {
            on { dialogTransitionController(any()) } doReturn dialogTransitionController
        }

    private val underTest = kosmos.castToOtherDeviceChipViewModel

    @Before
    fun setUp() {
        setUpPackageManagerForMediaProjection(kosmos)

        whenever(
                kosmos.mockSystemUIDialogFactory.create(
                    any<EndCastScreenToOtherDeviceDialogDelegate>(),
                    any<Context>(),
                )
            )
            .thenReturn(mockScreenCastDialog)
        whenever(
                kosmos.mockSystemUIDialogFactory.create(
                    any<EndGenericCastToOtherDeviceDialogDelegate>(),
                    any<Context>(),
                )
            )
            .thenReturn(mockGenericCastDialog)
    }

    @Test
    fun chip_notProjectingState_isHidden() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)
            mediaRouterRepo.castDevices.value = emptyList()

            mediaProjectionRepo.mediaProjectionState.value = MediaProjectionState.NotProjecting

            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Inactive::class.java)
        }

    @Test
    fun chip_projectionIsSingleTaskState_otherDevicesPackage_isShownAsTimer_forScreen() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)
            mediaRouterRepo.castDevices.value = emptyList()

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.SingleTask(
                    CAST_TO_OTHER_DEVICES_PACKAGE,
                    hostDeviceName = null,
                    createTask(taskId = 1),
                )

            assertThat((latest as OngoingActivityChipModel.Active).content)
                .isInstanceOf(OngoingActivityChipModel.Content.Timer::class.java)
            assertThat((latest as OngoingActivityChipModel.Active).isImportantForPrivacy).isTrue()
            assertThat((latest as OngoingActivityChipModel.Active).instanceId).isNotNull()

            val icon =
                (((latest as OngoingActivityChipModel.Active).icon)
                        as OngoingActivityChipModel.ChipIcon.SingleColorIcon)
                    .impl as Icon.Resource
            assertThat(icon.resId).isEqualTo(R.drawable.ic_cast_connected)
            assertThat((icon.contentDescription as ContentDescription.Resource).res)
                .isEqualTo(R.string.cast_screen_to_other_device_chip_accessibility_label)
        }

    @Test
    fun chip_projectionIsAudioOnly_otherDevicePackage_isShownAsIconOnly() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)
            mediaRouterRepo.castDevices.value = emptyList()

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.NoScreen(
                    hostPackage = CAST_TO_OTHER_DEVICES_PACKAGE
                )

            assertThat((latest as OngoingActivityChipModel.Active).content)
                .isInstanceOf(OngoingActivityChipModel.Content.IconOnly::class.java)
            assertThat((latest as OngoingActivityChipModel.Active).isImportantForPrivacy).isTrue()
            assertThat((latest as OngoingActivityChipModel.Active).instanceId).isNotNull()

            val icon =
                (((latest as OngoingActivityChipModel.Active).icon)
                        as OngoingActivityChipModel.ChipIcon.SingleColorIcon)
                    .impl as Icon.Resource
            assertThat(icon.resId).isEqualTo(R.drawable.ic_cast_connected)
            // This content description is just generic "Casting", not "Casting screen"
            assertThat((icon.contentDescription as ContentDescription.Resource).res)
                .isEqualTo(R.string.accessibility_casting)
        }

    @Test
    fun chip_projectionIsEntireScreenState_otherDevicesPackage_isShownAsTimer_forScreen() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)
            mediaRouterRepo.castDevices.value = emptyList()

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(CAST_TO_OTHER_DEVICES_PACKAGE)

            assertThat((latest as OngoingActivityChipModel.Active).content)
                .isInstanceOf(OngoingActivityChipModel.Content.Timer::class.java)
            assertThat((latest as OngoingActivityChipModel.Active).isImportantForPrivacy).isTrue()
            assertThat((latest as OngoingActivityChipModel.Active).instanceId).isNotNull()

            val icon =
                (((latest as OngoingActivityChipModel.Active).icon)
                        as OngoingActivityChipModel.ChipIcon.SingleColorIcon)
                    .impl as Icon.Resource
            assertThat(icon.resId).isEqualTo(R.drawable.ic_cast_connected)
            assertThat((icon.contentDescription as ContentDescription.Resource).res)
                .isEqualTo(R.string.cast_screen_to_other_device_chip_accessibility_label)
        }

    @Test
    fun chip_singleTask_nullNotificationKey() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.SingleTask(
                    CAST_TO_OTHER_DEVICES_PACKAGE,
                    hostDeviceName = null,
                    createTask(taskId = 1),
                )

            assertThat((latest as OngoingActivityChipModel.Active).notificationKey).isNull()
        }

    @Test
    fun chip_entireScreen_nullNotificationKey() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(CAST_TO_OTHER_DEVICES_PACKAGE)

            assertThat((latest as OngoingActivityChipModel.Active).notificationKey).isNull()
        }

    @Test
    fun chip_routerStateDoingNothing_isHidden() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)
            mediaProjectionRepo.mediaProjectionState.value = MediaProjectionState.NotProjecting

            mediaRouterRepo.castDevices.value = emptyList()

            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Inactive::class.java)
        }

    @Test
    fun chip_routerStateCasting_isShownAsGenericIconOnly() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)
            mediaProjectionRepo.mediaProjectionState.value = MediaProjectionState.NotProjecting

            mediaRouterRepo.castDevices.value =
                listOf(
                    CastDevice(
                        state = CastDevice.CastState.Connected,
                        id = "id",
                        name = "name",
                        description = "desc",
                        origin = CastDevice.CastOrigin.MediaRouter,
                    )
                )

            assertThat((latest as OngoingActivityChipModel.Active).content)
                .isInstanceOf(OngoingActivityChipModel.Content.IconOnly::class.java)
            assertThat((latest as OngoingActivityChipModel.Active).isImportantForPrivacy).isTrue()
            assertThat((latest as OngoingActivityChipModel.Active).instanceId).isNotNull()

            val icon =
                (((latest as OngoingActivityChipModel.Active).icon)
                        as OngoingActivityChipModel.ChipIcon.SingleColorIcon)
                    .impl as Icon.Resource
            assertThat(icon.resId).isEqualTo(R.drawable.ic_cast_connected)
            // This content description is just generic "Casting", not "Casting screen"
            assertThat((icon.contentDescription as ContentDescription.Resource).res)
                .isEqualTo(R.string.accessibility_casting)
        }

    @Test
    fun chip_projectingAndRouterCasting_projectionInfoShown() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(CAST_TO_OTHER_DEVICES_PACKAGE)
            mediaRouterRepo.castDevices.value =
                listOf(
                    CastDevice(
                        state = CastDevice.CastState.Connected,
                        id = "id",
                        name = "name",
                        description = "desc",
                        origin = CastDevice.CastOrigin.MediaRouter,
                    )
                )

            // Only the projection info will show a timer
            assertThat((latest as OngoingActivityChipModel.Active).content)
                .isInstanceOf(OngoingActivityChipModel.Content.Timer::class.java)
            assertThat((latest as OngoingActivityChipModel.Active).isImportantForPrivacy).isTrue()
            assertThat((latest as OngoingActivityChipModel.Active).instanceId).isNotNull()

            val icon =
                (((latest as OngoingActivityChipModel.Active).icon)
                        as OngoingActivityChipModel.ChipIcon.SingleColorIcon)
                    .impl as Icon.Resource
            assertThat(icon.resId).isEqualTo(R.drawable.ic_cast_connected)
            // MediaProjection == screen casting, so this content description reflects that we're
            // using the MediaProjection information.
            assertThat((icon.contentDescription as ContentDescription.Resource).res)
                .isEqualTo(R.string.cast_screen_to_other_device_chip_accessibility_label)
        }

    @Test
    fun chip_projectionStoppedFromDialog_chipImmediatelyHidden() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(CAST_TO_OTHER_DEVICES_PACKAGE)

            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Active::class.java)

            // WHEN the stop action on the dialog is clicked
            val dialogStopAction =
                getStopActionFromDialog(
                    latest,
                    chipView,
                    mockExpandable,
                    mockScreenCastDialog,
                    kosmos,
                )
            dialogStopAction.onClick(mock<DialogInterface>(), 0)

            // THEN the chip is immediately hidden...
            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Inactive::class.java)
            // ...even though the repo still says it's projecting
            assertThat(mediaProjectionRepo.mediaProjectionState.value)
                .isInstanceOf(MediaProjectionState.Projecting::class.java)

            // AND we specify no animation
            assertThat((latest as OngoingActivityChipModel.Inactive).shouldAnimate).isFalse()
        }

    @Test
    fun chip_routeStoppedFromDialog_chipImmediatelyHidden() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaRouterRepo.castDevices.value =
                listOf(
                    CastDevice(
                        state = CastDevice.CastState.Connected,
                        id = "id",
                        name = "name",
                        description = "desc",
                        origin = CastDevice.CastOrigin.MediaRouter,
                    )
                )

            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Active::class.java)

            // WHEN the stop action on the dialog is clicked
            val dialogStopAction =
                getStopActionFromDialog(
                    latest,
                    chipView,
                    mockExpandable,
                    mockGenericCastDialog,
                    kosmos,
                )
            dialogStopAction.onClick(mock<DialogInterface>(), 0)

            // THEN the chip is immediately hidden...
            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Inactive::class.java)
            // ...even though the repo still says it's projecting
            assertThat(mediaRouterRepo.castDevices.value).isNotEmpty()

            // AND we specify no animation
            assertThat((latest as OngoingActivityChipModel.Inactive).shouldAnimate).isFalse()
        }

    @Test
    fun chip_colorsAreRed() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(CAST_TO_OTHER_DEVICES_PACKAGE)

            assertThat((latest as OngoingActivityChipModel.Active).colors)
                .isEqualTo(ColorsModel.Red)
        }

    @Test
    fun chip_projectionIsNoScreenState_normalPackage_isHidden() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.NoScreen(NORMAL_PACKAGE)

            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Inactive::class.java)
        }

    @Test
    fun chip_projectionIsSingleTaskState_normalPackage_isHidden() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.SingleTask(
                    NORMAL_PACKAGE,
                    hostDeviceName = null,
                    createTask(taskId = 1),
                )

            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Inactive::class.java)
        }

    @Test
    fun chip_projectionIsEntireScreenState_normalPackage_isHidden() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(NORMAL_PACKAGE)

            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Inactive::class.java)
        }

    @Test
    fun chip_projectionOnly_timeResetsOnEachNewShare() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            systemClock.setElapsedRealtime(1234)
            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(CAST_TO_OTHER_DEVICES_PACKAGE)

            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Active::class.java)
            assertThat(
                    ((latest as OngoingActivityChipModel.Active).content
                            as OngoingActivityChipModel.Content.Timer)
                        .value
                )
                .isEqualTo(Chronometer.Running(EventTime.ElapsedRealtime(1234)))

            mediaProjectionRepo.mediaProjectionState.value = MediaProjectionState.NotProjecting
            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Inactive::class.java)

            systemClock.setElapsedRealtime(5678)
            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.SingleTask(
                    CAST_TO_OTHER_DEVICES_PACKAGE,
                    hostDeviceName = null,
                    createTask(taskId = 1),
                )

            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Active::class.java)
            assertThat(
                    ((latest as OngoingActivityChipModel.Active).content
                            as OngoingActivityChipModel.Content.Timer)
                        .value
                )
                .isEqualTo(Chronometer.Running(EventTime.ElapsedRealtime(5678)))
        }

    @Test
    fun chip_routerInfoThenProjectionInfo_switchesToTimer() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            // First, set only MediaRouter to have information and verify we just show the icon
            systemClock.setElapsedRealtime(1234)
            mediaProjectionRepo.mediaProjectionState.value = MediaProjectionState.NotProjecting
            mediaRouterRepo.castDevices.value =
                listOf(
                    CastDevice(
                        state = CastDevice.CastState.Connected,
                        id = "id",
                        name = "name",
                        description = "desc",
                        origin = CastDevice.CastOrigin.MediaRouter,
                    )
                )

            assertThat((latest as OngoingActivityChipModel.Active).content)
                .isInstanceOf(OngoingActivityChipModel.Content.IconOnly::class.java)

            // Later, set MediaProjection to also have information
            systemClock.setElapsedRealtime(5678)
            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(CAST_TO_OTHER_DEVICES_PACKAGE)

            // Verify the new time is used
            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Active::class.java)
            assertThat(
                    ((latest as OngoingActivityChipModel.Active).content
                            as OngoingActivityChipModel.Content.Timer)
                        .value
                )
                .isEqualTo(Chronometer.Running(EventTime.ElapsedRealtime(5678)))
        }

    @Test
    fun chip_routerStateCasting_hasClickBehavior() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaRouterRepo.castDevices.value =
                listOf(
                    CastDevice(
                        state = CastDevice.CastState.Connected,
                        id = "id",
                        name = "name",
                        description = "desc",
                        origin = CastDevice.CastOrigin.MediaRouter,
                    )
                )

            assertThat((latest as OngoingActivityChipModel.Active).clickBehavior)
                .isInstanceOf(OngoingActivityChipModel.ClickBehavior.ExpandAction::class.java)
        }

    @Test
    fun chip_projectionStateCasting_hasClickBehavior() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(CAST_TO_OTHER_DEVICES_PACKAGE)

            assertThat((latest as OngoingActivityChipModel.Active).clickBehavior)
                .isInstanceOf(OngoingActivityChipModel.ClickBehavior.ExpandAction::class.java)
        }

    @Test
    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun chip_projectionStateEntireScreen_clickBehaviorShowsScreenCastDialog_withDynamicTargetResolution() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)
            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(CAST_TO_OTHER_DEVICES_PACKAGE)

            val expandAction =
                ((latest as OngoingActivityChipModel.Active).clickBehavior
                    as OngoingActivityChipModel.ClickBehavior.ExpandAction)
            expandAction.onClick(mockExpandable)

            verify(kosmos.mockDialogTransitionAnimator)
                .show(eq(mockScreenCastDialog), any(), anyOrNull(), anyBoolean())
        }

    @Test
    @DisableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun chip_projectionStateEntireScreen_clickBehaviorShowsScreenCastDialog_withoutDynamicTargetResolution() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)
            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(CAST_TO_OTHER_DEVICES_PACKAGE)

            val expandAction =
                ((latest as OngoingActivityChipModel.Active).clickBehavior
                    as OngoingActivityChipModel.ClickBehavior.ExpandAction)
            expandAction.onClick(mockExpandable)

            verify(kosmos.mockDialogTransitionAnimator)
                .show(eq(mockScreenCastDialog), any(), anyBoolean())
        }

    @Test
    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun chip_projectionStateSingleTask_clickBehaviorShowsScreenCastDialog_withDynamicTargetResolution() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.SingleTask(
                    CAST_TO_OTHER_DEVICES_PACKAGE,
                    hostDeviceName = null,
                    createTask(taskId = 1),
                )

            val expandAction =
                ((latest as OngoingActivityChipModel.Active).clickBehavior
                    as OngoingActivityChipModel.ClickBehavior.ExpandAction)
            expandAction.onClick(mockExpandable)

            verify(kosmos.mockDialogTransitionAnimator)
                .show(eq(mockScreenCastDialog), anyOrNull(), anyOrNull(), anyBoolean())
        }

    @Test
    @DisableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun chip_projectionStateSingleTask_clickBehaviorShowsScreenCastDialog_withoutDynamicTargetResolution() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.SingleTask(
                    CAST_TO_OTHER_DEVICES_PACKAGE,
                    hostDeviceName = null,
                    createTask(taskId = 1),
                )

            val expandAction =
                ((latest as OngoingActivityChipModel.Active).clickBehavior
                    as OngoingActivityChipModel.ClickBehavior.ExpandAction)
            expandAction.onClick(mockExpandable)

            verify(kosmos.mockDialogTransitionAnimator)
                .show(eq(mockScreenCastDialog), any(), anyBoolean())
        }

    @Test
    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun chip_routerStateCasting_clickBehaviorShowsGenericCastDialog_withDynamicTargetResolution() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaRouterRepo.castDevices.value =
                listOf(
                    CastDevice(
                        state = CastDevice.CastState.Connected,
                        id = "id",
                        name = "name",
                        description = "desc",
                        origin = CastDevice.CastOrigin.MediaRouter,
                    )
                )

            val expandAction =
                ((latest as OngoingActivityChipModel.Active).clickBehavior
                    as OngoingActivityChipModel.ClickBehavior.ExpandAction)
            expandAction.onClick(mockExpandable)

            verify(kosmos.mockDialogTransitionAnimator)
                .show(eq(mockGenericCastDialog), anyOrNull(), anyOrNull(), anyBoolean())
        }

    @Test
    @DisableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun chip_routerStateCasting_clickBehaviorShowsGenericCastDialog_withoutDynamicTargetResolution() =
        testScope.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaRouterRepo.castDevices.value =
                listOf(
                    CastDevice(
                        state = CastDevice.CastState.Connected,
                        id = "id",
                        name = "name",
                        description = "desc",
                        origin = CastDevice.CastOrigin.MediaRouter,
                    )
                )

            val expandAction =
                ((latest as OngoingActivityChipModel.Active).clickBehavior
                    as OngoingActivityChipModel.ClickBehavior.ExpandAction)
            expandAction.onClick(mockExpandable)

            verify(kosmos.mockDialogTransitionAnimator)
                .show(eq(mockGenericCastDialog), any(), anyBoolean())
        }

    @Test
    @EnableFlags(StatusBarHeadline.FLAG_NAME)
    fun chip_asTimer_hasExpandable() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaRouterRepo.castDevices.value = emptyList()
            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.SingleTask(
                    CAST_TO_OTHER_DEVICES_PACKAGE,
                    hostDeviceName = null,
                    createTask(taskId = 1),
                )

            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Active::class.java)
            val activeChip = latest as OngoingActivityChipModel.Active

            assertThat(activeChip.expandable).isNotNull()
        }

    @Test
    @DisableFlags(StatusBarHeadline.FLAG_NAME)
    fun chip_asTimer_hasNoExpandable() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaRouterRepo.castDevices.value = emptyList()
            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.SingleTask(
                    CAST_TO_OTHER_DEVICES_PACKAGE,
                    hostDeviceName = null,
                    createTask(taskId = 1),
                )

            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Active::class.java)
            val activeChip = latest as OngoingActivityChipModel.Active

            assertThat(activeChip.expandable).isNull()
        }

    @Test
    @EnableFlags(StatusBarHeadline.FLAG_NAME)
    fun chip_asIcon_hasExpandable() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaRouterRepo.castDevices.value = emptyList()
            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.NoScreen(
                    hostPackage = CAST_TO_OTHER_DEVICES_PACKAGE
                )

            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Active::class.java)
            val activeChip = latest as OngoingActivityChipModel.Active

            assertThat(activeChip.expandable).isNotNull()
        }

    @Test
    @DisableFlags(StatusBarHeadline.FLAG_NAME)
    fun chip_asIcon_hasNoExpandable() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.chip)

            mediaRouterRepo.castDevices.value = emptyList()
            mediaProjectionRepo.mediaProjectionState.value =
                MediaProjectionState.Projecting.NoScreen(
                    hostPackage = CAST_TO_OTHER_DEVICES_PACKAGE
                )

            assertThat(latest).isInstanceOf(OngoingActivityChipModel.Active::class.java)
            val activeChip = latest as OngoingActivityChipModel.Active

            assertThat(activeChip.expandable).isNull()
        }
}
