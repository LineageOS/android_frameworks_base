/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.brightness.domain.interactor

import android.content.res.Resources
import android.provider.Settings
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.shared.settings.data.repository.SystemSettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@SysUISingleton
class AmberBacklightInteractor
@Inject
constructor(
    @Main resources: Resources,
    private val systemSettingsRepository: SystemSettingsRepository,
) {
    val isAvailable: Boolean =
        resources.getBoolean(com.android.internal.R.bool.config_hasAmberBacklight)

    val amberRate: Flow<Int> =
        systemSettingsRepository
            .intSetting(Settings.System.SCREEN_BRIGHTNESS_AMBER_RATE, defaultValue = 0)
            .map { it.coerceIn(0, MAX_RATE) }

    suspend fun setAmberRate(amberRate: Int) {
        systemSettingsRepository.setInt(
            Settings.System.SCREEN_BRIGHTNESS_AMBER_RATE,
            amberRate.coerceIn(0, MAX_RATE),
        )
    }

    companion object {
        const val MAX_RATE = Settings.System.SCREEN_BRIGHTNESS_AMBER_RATE_MAX
    }
}
