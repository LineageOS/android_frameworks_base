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

package com.android.systemui.keyguard.domain.interactor

import android.hardware.display.ambientDisplayConfiguration
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.collectValues
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.statusbar.policy.batteryController
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.fakeSettings
import kotlin.test.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class DozeInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val underTest = kosmos.dozeInteractor

    @Test
    fun aodEnabled_emitsWhenSettingChanges() = kosmos.runTest {
        val values by collectValues(underTest.aodEnabled)

        batteryController.setPowerSaveMode(false)
        runCurrent()

        ambientDisplayConfiguration.alwaysOnEnabled = true
        fakeSettings.putInt(Settings.Secure.DOZE_ALWAYS_ON, 1)
        runCurrent()

        // False until the setting emits true.
        assertEquals(listOf(false, true), values)

        batteryController.setPowerSaveMode(true)
        runCurrent()

        // False again if power save is enabled.
        assertEquals(listOf(false, true, false), values)
    }
}
