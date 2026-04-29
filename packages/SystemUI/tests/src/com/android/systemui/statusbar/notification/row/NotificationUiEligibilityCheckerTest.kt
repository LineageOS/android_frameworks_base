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

package com.android.systemui.statusbar.notification.row

import android.app.Flags
import android.app.Notification
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.service.notification.StatusBarNotification
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class NotificationUiEligibilityCheckerTest : SysuiTestCase() {

    private lateinit var checker: NotificationUiEligibilityCheckerImpl

    @Before
    fun setUp() {
        checker = NotificationUiEligibilityCheckerImpl()
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    fun eligibleForAnimatedBackgroundUi_flagDisabled_returnsFalse() {
        val sbn = createSbn(Notification.FLAG_COMPUTER_CONTROL)
        assertThat(checker.eligibleForAnimatedBackgroundUi(sbn)).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    fun eligibleForAnimatedBackgroundUi_missingComputerControlFlag_returnsFalse() {
        val sbn = createSbn(0)
        assertThat(checker.eligibleForAnimatedBackgroundUi(sbn)).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    fun eligibleForAnimatedBackgroundUi_hasComputerControlFlag_returnsTrue() {
        val sbn = createSbn(Notification.FLAG_COMPUTER_CONTROL)
        assertThat(checker.eligibleForAnimatedBackgroundUi(sbn)).isTrue()
    }

    private fun createSbn(flags: Int): StatusBarNotification {
        val notification = Notification().apply { this.flags = flags }
        return mock<StatusBarNotification> { on { this.notification } doReturn notification }
    }
}
