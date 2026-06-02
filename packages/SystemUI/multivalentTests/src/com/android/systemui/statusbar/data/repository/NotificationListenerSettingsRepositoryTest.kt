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

package com.android.systemui.statusbar.data.repository

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.testScope
import com.android.systemui.shared.settings.data.repository.secureSettingsRepository
import com.android.systemui.statusbar.data.model.NotificationClutterModel
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import java.io.PrintWriter
import java.io.StringWriter
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class NotificationListenerSettingsRepositoryTest : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val repository = kosmos.notificationListenerSettingsRepository
    private val secureSettingsRepository = kosmos.secureSettingsRepository

    @Test
    fun notificationIconsStatus_defaultsToHideSilent() =
        testScope.runTest {
            val status by collectLastValue(repository.notificationIconsStatus)
            assertThat(status).isEqualTo(NotificationClutterModel.HideSilent)
        }

    @Test
    fun notificationIconsStatus_updatesWhenSettingChanges() =
        testScope.runTest {
            val status by collectLastValue(repository.notificationIconsStatus)

            secureSettingsRepository.setInt(
                android.provider.Settings.Secure.NOTIFICATION_ICONS_STATUS,
                0,
            )
            assertThat(status).isEqualTo(NotificationClutterModel.ShowAll)

            secureSettingsRepository.setInt(
                android.provider.Settings.Secure.NOTIFICATION_ICONS_STATUS,
                2,
            )
            assertThat(status).isEqualTo(NotificationClutterModel.ShowNone)
        }

    @Test
    @DisableFlags(android.app.Flags.FLAG_STATUS_BAR_SETTINGS)
    fun dump_flagOff_doesNotDumpNotificationIconsStatus() {
        val stringWriter = StringWriter()
        val printWriter = PrintWriter(stringWriter)
        repository.dump(printWriter, arrayOf())
        val dumpOutput = stringWriter.toString()

        assertThat(dumpOutput).contains("showSilentStatusIcons")
        assertThat(dumpOutput).doesNotContain("notificationIconsStatus")
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_SETTINGS)
    fun dump_flagOn_dumpsNotificationIconsStatus() =
        testScope.runTest {
            val stringWriter = StringWriter()
            val printWriter = PrintWriter(stringWriter)
            repository.dump(printWriter, arrayOf())
            val dumpOutput = stringWriter.toString()

            assertThat(dumpOutput).contains("showSilentStatusIcons")
            assertThat(dumpOutput).contains("notificationIconsStatus")
        }
}
