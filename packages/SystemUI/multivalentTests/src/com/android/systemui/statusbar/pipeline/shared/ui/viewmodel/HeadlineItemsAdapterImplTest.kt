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

package com.android.systemui.statusbar.pipeline.shared.ui.viewmodel

import android.app.Notification
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.InstanceId
import com.android.systemui.SysuiTestCase
import com.android.systemui.activity.data.repository.activityManagerRepository
import com.android.systemui.activity.data.repository.fake
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.headline.shared.HeadlineHunAnimation
import com.android.systemui.headline.shared.HeadlineUmo
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.mediaRepository
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.media.remedia.domain.interactor.mediaInteractor
import com.android.systemui.mediaprojection.data.model.MediaProjectionState
import com.android.systemui.mediaprojection.data.repository.fakeMediaProjectionRepository
import com.android.systemui.mediaprojection.taskswitcher.FakeActivityTaskManager.Companion.createTask
import com.android.systemui.mediarouter.data.repository.fakeMediaRouterRepository
import com.android.systemui.notifications.visualalerts.headsup.data.repository.HeadsUpRowRepository
import com.android.systemui.notifications.visualalerts.headsup.shared.UmoHeadsUp
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.scene.SceneHelper.setDeviceEntered
import com.android.systemui.screenrecord.data.model.ScreenRecordModel
import com.android.systemui.screenrecord.data.repository.screenRecordRepository
import com.android.systemui.statusbar.chips.mediaprojection.domain.interactor.MediaProjectionChipInteractorTest.Companion.CAST_TO_OTHER_DEVICES_PACKAGE
import com.android.systemui.statusbar.chips.mediaprojection.domain.interactor.MediaProjectionChipInteractorTest.Companion.NORMAL_PACKAGE
import com.android.systemui.statusbar.chips.notification.domain.interactor.statusBarNotificationChipsInteractor
import com.android.systemui.statusbar.chips.ui.model.ColorsModel
import com.android.systemui.statusbar.chips.ui.model.MultipleOngoingActivityChipsModel
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.ClickBehavior
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipsRefiner
import com.android.systemui.statusbar.chips.ui.viewmodel.chipsRefinerSet
import com.android.systemui.statusbar.notification.data.model.activeNotificationModel
import com.android.systemui.statusbar.notification.data.repository.activeNotificationListRepository
import com.android.systemui.statusbar.notification.data.repository.addNotif
import com.android.systemui.statusbar.notification.headsup.headsUpManager
import com.android.systemui.statusbar.notification.headsup.mockHeadsUpManager
import com.android.systemui.statusbar.notification.promoted.shared.model.PromotedNotificationContentBuilder
import com.android.systemui.statusbar.notification.stack.data.repository.FakeHeadsUpRowRepository
import com.android.systemui.statusbar.notification.stack.data.repository.headsUpNotificationRepository
import com.android.systemui.statusbar.notification.stack.domain.interactor.headsUpNotificationInteractor
import com.android.systemui.statusbar.phone.ongoingcall.shared.model.OngoingCallTestHelper.addOngoingCallState
import com.android.systemui.testKosmosNew
import com.google.common.truth.Correspondence
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
@EnableFlags(StatusBarHeadline.FLAG_NAME)
class HeadlineItemsAdapterImplTest : SysuiTestCase() {

    private val kosmos =
        testKosmosNew().apply {
            setDeviceEntered(true)
            headsUpManager = mockHeadsUpManager
        }

    private val Kosmos.underTest: HeadlineItemsAdapterImpl
        get() = headlineItemsAdapterImpl

    @Before
    fun setUp() {
        kosmos.setDeviceEntered(true)
        kosmos.statusBarNotificationChipsInteractor.start()
    }

    @Test
    fun chips_hasCallChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        addOngoingCallState(startTimeMs = 0, isAppVisible = false)

        assertThat(latest).hasSize(1)
        val actualModel = latest!![0]
        assertThat(actualModel.startContents).hasSize(1)
        assertThat(actualModel.expandable).isNotNull()
    }

    @Test
    fun chips_hasCastChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        fakeMediaRouterRepository.castDevices.value = emptyList()
        fakeMediaProjectionRepository.mediaProjectionState.value =
            MediaProjectionState.Projecting.NoScreen(hostPackage = CAST_TO_OTHER_DEVICES_PACKAGE)

        assertThat(latest).hasSize(1)
        var actualModel = latest!![0]
        assertThat(actualModel.startContents).hasSize(1)
        assertThat(actualModel.endContents).isEmpty()
        assertThat(actualModel.expandable).isNotNull()

        fakeMediaRouterRepository.castDevices.value = emptyList()
        fakeMediaProjectionRepository.mediaProjectionState.value =
            MediaProjectionState.Projecting.SingleTask(
                CAST_TO_OTHER_DEVICES_PACKAGE,
                hostDeviceName = null,
                createTask(taskId = 1),
            )

        assertThat(latest).hasSize(1)
        actualModel = latest!![0]
        assertThat(actualModel.startContents).hasSize(1)
        assertThat(actualModel.endContents).hasSize(1)
        assertThat(actualModel.expandable).isNotNull()
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME, UmoHeadsUp.FLAG_NAME)
    fun chips_mediaChipClicked_invokesHeadsUpRepository() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setFakeCurrentMediaData(listOf(fakeActiveMediaData))

        assertThat(latest).hasSize(1)
        val mediaChip = latest!![0]

        assertThat(headsUpNotificationRepository.removedAlerts)
            .doesNotContain(fakeActiveMediaData.instanceId.toString())

        // Trigger click
        val clickBehavior =
            mediaChip.clickBehavior as OngoingActivityChipModel.ClickBehavior.ExpandAction
        clickBehavior.onClick(null)

        assertThat(headsUpNotificationRepository.orderedHeadsUpRows.value).hasSize(1)

        val row =
            headsUpNotificationRepository.orderedHeadsUpRows.value.first()
                as FakeHeadsUpRowRepository
        row.pinnedStatus.value = PinnedStatus.PinnedByUser
        row.pinnedStatus.value = PinnedStatus.NotPinned

        assertWithMessage("Failed to show media alert with key=${fakeActiveMediaData.instanceId}")
            .that(headsUpNotificationRepository.orderedHeadsUpRows.value)
            .comparingElementsUsing<HeadsUpRowRepository, String>(
                Correspondence.transforming(
                    { row: HeadsUpRowRepository -> row.key },
                    "has a key of",
                )
            )
            .contains(fakeActiveMediaData.instanceId.toString())
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME)
    fun chips_hasMedia_hasChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setFakeCurrentMediaData(listOf(fakeActiveMediaData))

        assertThat(latest).hasSize(1)
        val actualModel = latest!![0]
        assertThat(actualModel.key.key).isEqualTo(fakeActiveMediaData.instanceId)
        assertThat(actualModel.startContents).hasSize(1)
        assertThat(actualModel.endContents).hasSize(1)
        assertThat(actualModel.expandable).isNotNull()
        assertThat(actualModel.clickBehavior).isNotInstanceOf(ClickBehavior.None::class.java)
        assertThat(actualModel.longClickBehavior).isNotInstanceOf(ClickBehavior.None::class.java)
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME)
    fun chips_mediaSessionRemoved_chipRemoved() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        // Add active session
        setFakeCurrentMediaData(listOf(fakeActiveMediaData))

        // Verify chip is present
        assertThat(latest).hasSize(1)
        val actualModel = latest!![0]
        assertThat(actualModel.key.key).isEqualTo(fakeActiveMediaData.instanceId)

        // Remove the session
        mediaRepository.clearCurrentUserMedia()

        // Verify chip is removed
        assertThat(latest).isEmpty()
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME, UmoHeadsUp.FLAG_NAME)
    fun chips_mediaSessionRemoved_cancelsOngoingHeadsUpAlert() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        // Add active session
        setFakeCurrentMediaData(listOf(fakeActiveMediaData))

        // Click chip to trigger HUN
        val mediaChip = latest!!.first()
        val clickBehavior =
            mediaChip.clickBehavior as OngoingActivityChipModel.ClickBehavior.ExpandAction
        clickBehavior.onClick(null)

        // Verify HUN is shown
        val row =
            headsUpNotificationRepository.orderedHeadsUpRows.value.first()
                as FakeHeadsUpRowRepository
        assertThat(row.key).isEqualTo(fakeActiveMediaData.instanceId.toString())

        // Remove the session
        mediaRepository.clearCurrentUserMedia()

        // Verify HUN is dismissed
        assertThat(headsUpNotificationRepository.removedAlerts)
            .contains(fakeActiveMediaData.instanceId.toString())
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME, UmoHeadsUp.FLAG_NAME)
    fun chips_mediaChipClicked_hunAlerting_chipHiddenAndRestored() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setFakeCurrentMediaData(listOf(fakeActiveMediaData))

        assertThat(latest).hasSize(1)
        val mediaChip = latest!![0]

        // Trigger click to show the heads-up alert
        val clickBehavior =
            mediaChip.clickBehavior as OngoingActivityChipModel.ClickBehavior.ExpandAction
        clickBehavior.onClick(null)

        // Find the heads-up row in repository
        val row =
            headsUpNotificationRepository.orderedHeadsUpRows.value.first()
                as FakeHeadsUpRowRepository

        // Set row pinned status to user pinned, it becomes hidden
        row.pinnedStatus.value = PinnedStatus.PinnedByUser
        assertWithMessage("Chip should not be visible while alert is pinned").that(latest).isEmpty()

        // Dismiss the alert (set to NotPinned)
        row.pinnedStatus.value = PinnedStatus.NotPinned

        // The chip should be restored and visible again
        assertThat(latest).hasSize(1)
        assertThat(latest!![0].key.key).isEqualTo(fakeActiveMediaData.instanceId)
    }

    @Test
    @DisableFlags(HeadlineUmo.FLAG_NAME)
    fun chips_hasMedia_flagDisabled_empty() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setFakeCurrentMediaData(listOf(fakeActiveMediaData))

        assertThat(latest).isEmpty()
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME)
    fun chips_hasMultipleChips() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        // Call
        addOngoingCallState(startTimeMs = 0, isAppVisible = false)

        // Cast
        fakeMediaRouterRepository.castDevices.value = emptyList()
        fakeMediaProjectionRepository.mediaProjectionState.value =
            MediaProjectionState.Projecting.NoScreen(hostPackage = CAST_TO_OTHER_DEVICES_PACKAGE)

        // Media
        setFakeCurrentMediaData(listOf(fakeActiveMediaData))

        // Screen record
        screenRecordRepository.screenRecordState.value = ScreenRecordModel.Recording

        assertThat(latest).hasSize(4)
    }

    @Test
    fun chips_hasNotifChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        val key = "test"
        activeNotificationListRepository.addNotif(
            activeNotificationModel(
                key = key,
                isScreenShareNotification = true,
                promotedContent =
                    PromotedNotificationContentBuilder("notif")
                        .applyToShared {
                            compactContent =
                                Notification.ResolvedBasicCompactContent(
                                    Notification.ResolvedCompactIcon(
                                        Notification.ResolvedCompactIcon.SOURCE_SMALL_ICON,
                                        null,
                                    ),
                                    null,
                                    Notification.SEMANTIC_STYLE_UNSPECIFIED,
                                )
                        }
                        .build(),
            )
        )

        assertThat(latest).hasSize(1)
        val actualModel = latest!![0]
        assertThat(actualModel.startContents).hasSize(1)
        assertThat(actualModel.endContents).isEmpty()
        assertThat(actualModel.expandable).isNotNull()
    }

    @Test
    fun chips_hasScreenRecordChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        screenRecordRepository.screenRecordState.value = ScreenRecordModel.Starting(2995)

        assertThat(latest).hasSize(1)
        var actualModel = latest!![0]
        assertThat(actualModel.endContents).hasSize(1)
        assertThat(actualModel.expandable).isNotNull()

        screenRecordRepository.screenRecordState.value = ScreenRecordModel.Recording

        assertThat(latest).hasSize(1)
        actualModel = latest!![0]
        assertThat(actualModel.startContents).hasSize(1)
        assertThat(actualModel.endContents).hasSize(1)
        assertThat(actualModel.expandable).isNotNull()
    }

    @Test
    fun chips_hasShareToAppChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        fakeMediaProjectionRepository.mediaProjectionState.value =
            MediaProjectionState.Projecting.NoScreen(NORMAL_PACKAGE, hostDeviceName = null)

        assertThat(latest).hasSize(1)
        var actualModel = latest!![0]
        assertThat(actualModel.startContents).hasSize(1)
        assertThat(actualModel.endContents).isEmpty()
        assertThat(actualModel.expandable).isNotNull()

        fakeMediaProjectionRepository.mediaProjectionState.value =
            MediaProjectionState.Projecting.SingleTask(
                NORMAL_PACKAGE,
                hostDeviceName = null,
                createTask(taskId = 1),
            )

        assertThat(latest).hasSize(1)
        actualModel = latest!![0]
        assertThat(actualModel.startContents).hasSize(1)
        assertThat(actualModel.endContents).hasSize(1)
        assertThat(actualModel.expandable).isNotNull()
    }

    @Test
    fun chips_filtersOutHiddenChips() = kosmos.runTest {
        val activeChips =
            listOf(
                OngoingActivityChipModel.Active(
                    key = "visible_key",
                    icon = null,
                    content = OngoingActivityChipModel.Content.Text("Visible"),
                    colors = ColorsModel.SystemThemed,
                    clickBehavior = OngoingActivityChipModel.ClickBehavior.None,
                    isHidden = false,
                ),
                OngoingActivityChipModel.Active(
                    key = "hidden_key",
                    icon = null,
                    content = OngoingActivityChipModel.Content.Text("Hidden"),
                    colors = ColorsModel.SystemThemed,
                    clickBehavior = OngoingActivityChipModel.ClickBehavior.None,
                    isHidden = true,
                ),
            )

        kosmos.chipsRefinerSet.add(
            object : OngoingActivityChipsRefiner {
                override fun transform(
                    input: MultipleOngoingActivityChipsModel
                ): MultipleOngoingActivityChipsModel {
                    return MultipleOngoingActivityChipsModel(active = activeChips)
                }
            }
        )

        val latest by collectLastValue(underTest.chips)

        assertThat(latest).hasSize(1)
        assertThat(latest!![0].key).isEqualTo(HeadlineItemKey.HeadlineChipItemKey("visible_key"))
    }

    @Test
    @EnableFlags(HeadlineHunAnimation.FLAG_NAME)
    fun hasVisibleHun_hasHun() = kosmos.runTest {
        val activeChips =
            listOf(
                OngoingActivityChipModel.Active(
                    key = "visible_chip_key",
                    icon = null,
                    content = OngoingActivityChipModel.Content.Text("Visible Chip"),
                    colors = ColorsModel.SystemThemed,
                    clickBehavior = OngoingActivityChipModel.ClickBehavior.None,
                    isHidden = false,
                ),
                OngoingActivityChipModel.Active(
                    key = "visible_chip_key",
                    notificationKey = "visible_hun_notification_key",
                    icon = null,
                    content = OngoingActivityChipModel.Content.Text("Visible HUN"),
                    colors = ColorsModel.SystemThemed,
                    clickBehavior = OngoingActivityChipModel.ClickBehavior.None,
                    isHidden = false,
                ),
            )

        kosmos.chipsRefinerSet.add(
            object : OngoingActivityChipsRefiner {
                override fun transform(
                    input: MultipleOngoingActivityChipsModel
                ): MultipleOngoingActivityChipsModel {
                    return MultipleOngoingActivityChipsModel(active = activeChips)
                }
            }
        )
        headsUpNotificationInteractor.addVisibleHun("visible_hun_notification_key")

        val latest by collectLastValue(underTest.hasVisibleHun)

        assertThat(latest).isTrue()
    }

    @Test
    @EnableFlags(HeadlineHunAnimation.FLAG_NAME)
    fun hasVisibleHun_doesNotHaveHun() = kosmos.runTest {
        val activeChips =
            listOf(
                OngoingActivityChipModel.Active(
                    key = "visible_chip_key",
                    icon = null,
                    content = OngoingActivityChipModel.Content.Text("Visible Chip"),
                    colors = ColorsModel.SystemThemed,
                    clickBehavior = OngoingActivityChipModel.ClickBehavior.None,
                    isHidden = false,
                ),
                OngoingActivityChipModel.Active(
                    key = "second_chip_key",
                    icon = null,
                    content = OngoingActivityChipModel.Content.Text("Second Chip"),
                    colors = ColorsModel.SystemThemed,
                    clickBehavior = OngoingActivityChipModel.ClickBehavior.None,
                    isHidden = false,
                ),
            )

        kosmos.chipsRefinerSet.add(
            object : OngoingActivityChipsRefiner {
                override fun transform(
                    input: MultipleOngoingActivityChipsModel
                ): MultipleOngoingActivityChipsModel {
                    return MultipleOngoingActivityChipsModel(active = activeChips)
                }
            }
        )

        val latest by collectLastValue(underTest.hasVisibleHun)

        assertThat(latest).isFalse()
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME)
    fun chips_mediaChipsOrder_matchesSessionOrder() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        val session1 =
            fakeActiveMediaData.copy(
                instanceId = InstanceId.fakeInstanceId(1),
                notificationKey = "key1",
            )
        val session2 =
            fakeActiveMediaData.copy(
                instanceId = InstanceId.fakeInstanceId(2),
                notificationKey = "key2",
            )

        setFakeCurrentMediaData(listOf(session1, session2))

        val expectedOrder = mediaInteractor.sessions.map { it.key }
        assertThat(expectedOrder).hasSize(2)

        assertThat(latest).hasSize(2)
        assertThat(latest!![0].key.key).isEqualTo(expectedOrder[0])
        assertThat(latest!![1].key.key).isEqualTo(expectedOrder[1])
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME)
    fun chips_mediaAppInForeground_chipHidden() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        // Add active session
        val session =
            fakeActiveMediaData.copy(instanceId = InstanceId.fakeInstanceId(1), appUid = 100)
        setFakeCurrentMediaData(listOf(session))

        // Initially app is not in foreground
        assertThat(latest).hasSize(1)
        assertThat(latest!![0].key.key).isEqualTo(session.instanceId)

        // Move app to foreground
        activityManagerRepository.fake.setIsAppVisible(100, true)

        // Verify chip is hidden
        assertThat(latest).isEmpty()

        // Move app to background
        activityManagerRepository.fake.setIsAppVisible(100, false)

        // Verify chip is restored
        assertThat(latest).hasSize(1)
        assertThat(latest!![0].key.key).isEqualTo(session.instanceId)
    }
}
