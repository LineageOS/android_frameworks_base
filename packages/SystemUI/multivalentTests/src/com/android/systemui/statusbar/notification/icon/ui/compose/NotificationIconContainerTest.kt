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

package com.android.systemui.statusbar.notification.icon.ui.compose

import android.content.testableContext
import android.graphics.drawable.Icon
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onParent
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.modifiers.width
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.ui.compose.OverflowingKey
import com.android.systemui.compose.modifiers.resIdToTestTag
import com.android.systemui.kosmos.runTest
import com.android.systemui.notifications.data.repository.ActiveNotificationsStoreImpl
import com.android.systemui.res.R
import com.android.systemui.statusbar.notification.data.model.activeNotificationModel
import com.android.systemui.statusbar.notification.data.repository.activeNotificationListRepository
import com.android.systemui.statusbar.notification.data.repository.addNotif
import com.android.systemui.statusbar.notification.icon.ui.viewmodel.notificationIconContainerStatusBarViewModel
import com.android.systemui.statusbar.pipeline.shared.ui.model.VisibilityModel
import com.android.systemui.testKosmosNew
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class NotificationIconContainerTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    @get:Rule val composeTestRule = createComposeRule()

    private val viewModel = kosmos.notificationIconContainerStatusBarViewModel
    private val activeNotificationsRepository = kosmos.activeNotificationListRepository

    @Before
    fun setUp() {
        // Set the icons limit
        kosmos.testableContext.orCreateTestableResources.addOverride(
            R.integer.max_notif_static_icons,
            4,
        )

        // Clear notifications before each test
        activeNotificationsRepository.activeNotifications.value = ActiveNotificationsStoreImpl()
    }

    private fun setContent(modifier: Modifier = Modifier) {
        composeTestRule.setContent {
            NotificationIconContainer(
                viewModel = viewModel,
                visibility = VisibilityModel(View.VISIBLE, shouldAnimateChange = false),
                tint = Color.Red,
                modifier = modifier,
            )
        }
    }

    @Test
    fun noIcons_nothingRendered() =
        kosmos.runTest {
            setContent()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(resIdToTestTag(CONTAINER_TAG)).assertDoesNotExist()
        }

    @Test
    fun iconsUnderLimit_allRendered() =
        kosmos.runTest {
            for (i in 3 downTo 1) {
                addNotification("key$i")
            }

            setContent()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(resIdToTestTag(CONTAINER_TAG)).assertExists()
            for (i in 1..3) {
                composeTestRule.onNotifIcon("key$i").assertIsDisplayed().assertOverflowState(false)
            }
        }

    @Test
    fun iconsOverLimit_limitedRendered() =
        kosmos.runTest {
            // Limit is 4. Add 6 icons.
            for (i in 6 downTo 1) {
                addNotification("key$i")
            }

            setContent()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(resIdToTestTag(CONTAINER_TAG)).assertExists()
            // Should show limit + 1 icons (4 icons + 1 overflow target)
            for (i in 1..4) {
                composeTestRule.onNotifIcon("key$i").assertIsDisplayed().assertOverflowState(false)
            }
            composeTestRule.onNotifIcon("key5").assertIsDisplayed().assertOverflowState(true)
            composeTestRule.onNotifIcon("key6").assertDoesNotExist()
        }

    @Test
    fun iconsOverAvailableSpace_overflows() =
        kosmos.runTest {
            for (i in 6 downTo 1) {
                addNotification("key$i")
            }

            val iconSize =
                context.resources.getDimensionPixelSize(R.dimen.status_bar_composable_icon_height)
            val spacing =
                context.resources.getDimensionPixelSize(R.dimen.status_bar_composable_icon_spacing)

            // Width for 2 icons + 1 overflow value (approximated as iconSize) + padding
            setContent(Modifier.width { iconSize * 3 + spacing * 2 + 2.dp.roundToPx() })
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(resIdToTestTag(CONTAINER_TAG)).assertExists()

            // Should show 2 icons + 1 overflow target
            for (i in 1..2) {
                composeTestRule.onNotifIcon("key$i").assertIsDisplayed().assertOverflowState(false)
            }
            composeTestRule.onNotifIcon("key3").assertIsDisplayed().assertOverflowState(true)

            for (i in 4..6) {
                composeTestRule.onNotifIcon("key$i").assertIsNotDisplayed()
            }
        }

    @Test
    fun visibility_properlyUpdates() =
        kosmos.runTest {
            composeTestRule.mainClock.autoAdvance = false

            // Start with GONE, without animation
            var visibility by
                mutableStateOf(VisibilityModel(visibility = View.GONE, shouldAnimateChange = false))

            addNotification("key")

            composeTestRule.setContent {
                NotificationIconContainer(
                    viewModel = viewModel,
                    visibility = visibility,
                    tint = Color.Red,
                )
            }

            // Settle initial state
            composeTestRule.mainClock.advanceTimeByFrame()
            composeTestRule.onNodeWithTag(resIdToTestTag(CONTAINER_TAG)).assertIsNotDisplayed()

            // Trigger VISIBLE without animation
            visibility = VisibilityModel(visibility = View.VISIBLE, shouldAnimateChange = false)

            // Advance a few frames. Container is visible.
            composeTestRule.mainClock.advanceTimeBy(80)
            composeTestRule.onNodeWithTag(resIdToTestTag(CONTAINER_TAG)).assertIsDisplayed()

            // Animate out
            visibility = VisibilityModel(visibility = View.GONE, shouldAnimateChange = true)

            // Advance a few frames. Container is still visible.
            composeTestRule.mainClock.advanceTimeBy(80)
            composeTestRule.onNodeWithTag(resIdToTestTag(CONTAINER_TAG)).assertIsDisplayed()

            // Complete animation. Container is no longer visible
            composeTestRule.mainClock.advanceTimeBy(500)
            composeTestRule.onNodeWithTag(resIdToTestTag(CONTAINER_TAG)).assertIsNotDisplayed()
        }

    private fun addNotification(key: String) {
        val icon = Icon.createWithResource(context, R.drawable.ic_android)
        activeNotificationsRepository.addNotif(
            activeNotificationModel(key = key, statusBarIcon = icon, groupKey = "group.$key")
        )
    }

    private fun ComposeContentTestRule.onNotifIcon(key: String) = onNodeWithTag(resIdToTestTag(key))

    private fun SemanticsNodeInteraction.assertOverflowState(
        isOverflowing: Boolean
    ): SemanticsNodeInteraction {
        // The overflow semantics property is applied to the parent box from the ellipsizing row
        return onParent().assert(hasOverflowState(isOverflowing))
    }

    private fun hasOverflowState(isOverflowing: Boolean): SemanticsMatcher =
        SemanticsMatcher.expectValue(OverflowingKey, isOverflowing)

    companion object {
        private const val CONTAINER_TAG = "notificationIcons"
    }
}
