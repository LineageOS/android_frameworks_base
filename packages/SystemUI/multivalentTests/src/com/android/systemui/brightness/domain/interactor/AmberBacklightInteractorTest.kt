/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.brightness.domain.interactor

import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.data.repository.userAwareSystemSettingsRepository
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AmberBacklightInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    @Test
    fun amberRate_defaultsToWhiteOnly() =
        kosmos.runTest {
            val amberRate by collectLastValue(amberBacklightInteractor.amberRate)

            assertThat(amberRate).isEqualTo(0)
        }

    @Test
    fun amberRate_followsStoredRate() =
        kosmos.runTest {
            val amberRate by collectLastValue(amberBacklightInteractor.amberRate)

            userAwareSystemSettingsRepository.setInt(AMBER_RATE, 55)

            assertThat(amberRate).isEqualTo(55)
        }

    @Test
    fun setAmberRate_storesRateWithinRange() =
        kosmos.runTest {
            amberBacklightInteractor.setAmberRate(-1)
            assertThat(userAwareSystemSettingsRepository.getInt(AMBER_RATE, 1)).isEqualTo(0)

            amberBacklightInteractor.setAmberRate(256)
            assertThat(userAwareSystemSettingsRepository.getInt(AMBER_RATE, 0)).isEqualTo(255)
        }

    @Test
    fun isAvailable_followsDeviceConfig() =
        kosmos.runTest {
            overrideResource(com.android.internal.R.bool.config_hasAmberBacklight, true)

            assertThat(amberBacklightInteractor.isAvailable).isTrue()
        }

    private companion object {
        const val AMBER_RATE = Settings.System.SCREEN_BRIGHTNESS_AMBER_RATE
    }
}
