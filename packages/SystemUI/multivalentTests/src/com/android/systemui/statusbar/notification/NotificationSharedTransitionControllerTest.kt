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

package com.android.systemui.statusbar.notification

import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper.RunWithLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.headline.shared.HeadlineHunAnimation
import com.android.systemui.kosmos.runTest
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.buildNotificationEntry
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.notification.row.createRowWithEntry
import com.android.systemui.statusbar.notification.stack.NotificationListContainer
import com.android.systemui.testKosmos
import junit.framework.Assert.assertTrue
import kotlin.test.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnit

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper
class NotificationSharedTransitionControllerTest : SysuiTestCase() {
    @Mock lateinit var notificationListContainer: NotificationListContainer
    private lateinit var entry: NotificationEntry
    private lateinit var notification: ExpandableNotificationRow
    private lateinit var controller: NotificationSharedTransitionController

    private val kosmos = testKosmos()

    @get:Rule val rule = MockitoJUnit.rule()

    @Before
    fun setUp() {
        allowTestableLooperAsMainThread()
        entry = kosmos.buildNotificationEntry()
        notification = kosmos.createRowWithEntry(entry)
    }

    @Test
    @EnableFlags(HeadlineHunAnimation.FLAG_NAME)
    fun testNotificationIsAnimating_duringLaunch_thenStops() {
        kosmos.runTest {
            controller =
                NotificationSharedTransitionController(
                    notificationListContainer,
                    notification,
                    isLaunching = true,
                )

            controller.onTransitionAnimationStart(isExpandingFullyAbove = false)

            assertTrue(notification.isSharedContainerAnimationRunning)

            controller.onTransitionAnimationEnd(isExpandingFullyAbove = false)

            assertFalse(notification.isSharedContainerAnimationRunning)
        }
    }

    @Test
    @EnableFlags(HeadlineHunAnimation.FLAG_NAME)
    fun testNotificationIsAnimating_duringReturn_thenStops() {
        kosmos.runTest {
            controller =
                NotificationSharedTransitionController(
                    notificationListContainer,
                    notification,
                    isLaunching = false,
                )

            controller.onTransitionAnimationStart(isExpandingFullyAbove = false)

            assertTrue(notification.isSharedContainerAnimationRunning)

            controller.onTransitionAnimationEnd(isExpandingFullyAbove = false)

            assertFalse(notification.isSharedContainerAnimationRunning)
        }
    }
}
