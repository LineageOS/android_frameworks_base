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

package com.android.systemui.integration.compose.headline

import android.content.applicationContext
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.TestContentScope
import com.android.systemui.Flags.FLAG_HEADLINE_UMO
import com.android.systemui.Flags.FLAG_UMO_HEADS_UP
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.Text
import com.android.systemui.compose.modifiers.resIdToTestTag
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.headline.ui.composable.headlineComposer
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.IconBasedContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.TextBasedContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey.HeadlineChipItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.integration.compose.IntegrationTestBase
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.notifications.data.model.CallType
import com.android.systemui.notifications.ui.composable.SnoozableHeadsUpPlaceholder
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.res.R
import com.android.systemui.scene.SceneHelper.setDeviceEntered
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.chips.notification.domain.interactor.statusBarNotificationChipsInteractor
import com.android.systemui.statusbar.notification.data.model.activeNotificationModel
import com.android.systemui.statusbar.notification.data.repository.activeNotificationListRepository
import com.android.systemui.statusbar.notification.data.repository.addNotif
import com.android.systemui.statusbar.notification.headsup.AlertingMediaEntryImpl
import com.android.systemui.statusbar.notification.stack.data.repository.FakeHeadsUpRowRepository
import com.android.systemui.statusbar.notification.stack.data.repository.headsUpNotificationRepository
import com.android.systemui.statusbar.notification.stack.domain.interactor.headsUpNotificationInteractor
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.notificationsPlaceholderViewModel
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.windowRootViewVisibilityInteractor
import com.android.systemui.statusbar.pipeline.shared.ui.composable.StatusBarRoot
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.fakeHeadlineItemsAdapter
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.headlineItemsAdapter
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.robolectric.annotation.LooperMode

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
@EnableSceneContainer
@EnableFlags(StatusBarHeadline.FLAG_NAME, FLAG_HEADLINE_UMO, FLAG_UMO_HEADS_UP)
@SystemUiIntegrationTest
class StatusBarHeadlineTest : IntegrationTestBase() {

    @Before
    fun setUp() {
        kosmos.applicationContext = composeTestRule.activity
    }

    @Test
    fun swipeBetweenChips() = kosmos.runTest {
        headlineItemsAdapter = fakeHeadlineItemsAdapter

        val chipKey1 = "headline_chip_1"
        val chipKey2 = "headline_chip_2"
        val chip1 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(chipKey1),
                listOf(
                    IconBasedContent.IconItem(
                        icon = Icon.Resource(resId = R.drawable.ic_info, contentDescription = null)
                    )
                ),
                listOf(TextBasedContent.TextItem(Text.Loaded("chip 1"))),
                Expandable.empty(),
            )
        val chip2 =
            HeadlineChipItemViewModel(
                HeadlineChipItemKey(chipKey2),
                listOf(
                    IconBasedContent.IconItem(
                        icon = Icon.Resource(resId = R.drawable.ic_cake, contentDescription = null)
                    )
                ),
                listOf(TextBasedContent.TextItem(Text.Loaded("chip 2"))),
                Expandable.empty(),
            )
        fakeHeadlineItemsAdapter.chips.value = listOf(chip1, chip2)

        composeTestRule.setContent {
            Box(Modifier.height(48.dp)) { StatusBarRoot(headlineComposer = headlineComposer) }
        }
        runCurrentAndIdle()

        // Initially chip 1 is displayed, chip 2 is not
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey1)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey2)).assertIsNotDisplayed()

        // Swipe left on chip 1 to switch to chip 2
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey1)).performTouchInput { swipeLeft() }
        runCurrentAndIdle()

        // Now chip 2 is displayed, chip 1 is not
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey2)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey1)).assertIsNotDisplayed()

        // Swipe right on chip 2 to switch back to chip 1
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey2)).performTouchInput { swipeRight() }
        runCurrentAndIdle()

        // Chip 1 is displayed again
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey1)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(resIdToTestTag(chipKey2)).assertIsNotDisplayed()
    }

    @Test
    fun mediaChipOnTap() = kosmos.runTest {
        setDeviceEntered(true)
        statusBarNotificationChipsInteractor.start()
        val placeholderVm = notificationsPlaceholderViewModel.also { it.activateIn(this.testScope) }

        setFakeCurrentMediaData(listOf(fakeActiveMediaData))

        val latestChips by collectLastValue(headlineItemsAdapter.chips)
        runCurrentAndIdle()
        assertThat(latestChips).isNotEmpty()
        val mediaChip = latestChips!!.first()

        composeTestRule.setContent {
            TestContentScope(modifier = Modifier.fillMaxSize(), currentScene = Scenes.Gone) {
                Box(Modifier.height(48.dp)) { StatusBarRoot(headlineComposer = headlineComposer) }

                SnoozableHeadsUpPlaceholder(
                    tag = "Test",
                    stackScrollView = mock(),
                    viewModel = placeholderVm,
                )
            }
        }

        // Verify media chip is displayed, HUN is not displayed
        composeTestRule
            .onNodeWithTag(resIdToTestTag(mediaChip.key.key.toString()))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(MEDIA_HUN_TEST_TAG).assertIsNotDisplayed()

        // Click the media chip
        composeTestRule.onNodeWithTag(resIdToTestTag(mediaChip.key.key.toString())).performClick()
        composeTestRule.waitForIdle()

        // Reset the visibility override on the expandable container so the card renders
        val alertingMediaEntry =
            headsUpNotificationRepository.orderedHeadsUpRows.value.firstOrNull()?.elementKey
                as? AlertingMediaEntryImpl
        alertingMediaEntry?.expandable?.resetVisibilityOverrides()

        // Verify media HUN is displayed
        composeTestRule.onNodeWithTag(MEDIA_HUN_TEST_TAG).assertIsDisplayed()

        // Verify media chip is not displayed
        composeTestRule
            .onNodeWithTag(resIdToTestTag(mediaChip.key.key.toString()))
            .assertIsNotDisplayed()
    }

    @Test
    fun normalChipOnTap() = kosmos.runTest {
        setDeviceEntered(true)
        statusBarNotificationChipsInteractor.start()

        val notifKey = "fake_notifi"
        val notif =
            activeNotificationModel(
                key = notifKey,
                packageName = "com.google.fake.dialer",
                appName = "Phone",
                callType = CallType.Ongoing,
            )
        activeNotificationListRepository.addNotif(notif)

        val latestChips by collectLastValue(headlineItemsAdapter.chips)
        val tappedKey by
            collectLastValue(statusBarNotificationChipsInteractor.promotedNotificationChipTapEvent)
        val hasPinnedRows by collectLastValue(headsUpNotificationInteractor.hasPinnedRows)
        val isWindowVisible by
            collectLastValue(windowRootViewVisibilityInteractor.isShadeOrHunVisible)
        runCurrentAndIdle()

        assertThat(latestChips).isNotEmpty()
        val callChip = latestChips!!.first()

        composeTestRule.setContent {
            TestContentScope(modifier = Modifier.fillMaxSize(), currentScene = Scenes.Gone) {
                Box(Modifier.height(48.dp)) { StatusBarRoot(headlineComposer = headlineComposer) }
            }
        }
        runCurrentAndIdle()

        // Verify call chip is displayed, HUN is not pinned, window is not forced visible
        composeTestRule
            .onNodeWithTag(resIdToTestTag(callChip.key.key.toString()))
            .assertIsDisplayed()
        assertThat(hasPinnedRows).isFalse()
        assertThat(isWindowVisible).isFalse()

        // Click the call chip in the Status Bar
        composeTestRule.onNodeWithTag(resIdToTestTag(callChip.key.key.toString())).performClick()
        runCurrentAndIdle()

        // Verify chip click triggered the tap event for this notification
        assertThat(tappedKey).isEqualTo(notifKey)

        // Simulate the HeadsUpCoordinator promoting this notification to HUN
        headsUpNotificationRepository.setNotifications(
            listOf(
                FakeHeadsUpRowRepository(
                    key = notifKey,
                    pinnedStatus = MutableStateFlow(PinnedStatus.PinnedByUser),
                )
            )
        )
        headsUpNotificationInteractor.addVisibleHun(notifKey)
        runCurrentAndIdle()

        // Verify Domain Alert state is pinned
        assertThat(hasPinnedRows).isTrue()

        // Verify window visibility is active for NSSL
        assertThat(isWindowVisible).isTrue()

        // Verify the Status Bar chip is dismissed/collapsed!
        composeTestRule
            .onNodeWithTag(resIdToTestTag(callChip.key.key.toString()))
            .assertIsNotDisplayed()
    }

    private companion object {
        const val MEDIA_HUN_TEST_TAG = "com.android.systemui:id/media_carousel"
    }
}
