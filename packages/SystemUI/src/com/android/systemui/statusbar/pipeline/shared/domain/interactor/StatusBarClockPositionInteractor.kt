/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.shared.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.statusbar.pipeline.shared.domain.model.ClockPosition
import com.android.systemui.util.settings.repository.LineageSystemSettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import lineageos.providers.LineageSettings

/** Provides where the user wants the home status bar clock to be shown. */
@SysUISingleton
class StatusBarClockPositionInteractor
@Inject
constructor(lineageSystemSettingsRepository: LineageSystemSettingsRepository) {

    /** [LineageSettings.System.STATUS_BAR_CLOCK] of the current user. */
    val clockPosition: Flow<ClockPosition> =
        lineageSystemSettingsRepository
            .intSetting(LineageSettings.System.STATUS_BAR_CLOCK, POSITION_LEFT)
            .map { position ->
                when (position) {
                    POSITION_RIGHT -> ClockPosition.End
                    POSITION_CENTER -> ClockPosition.Center
                    else -> ClockPosition.Start
                }
            }

    companion object {
        const val POSITION_RIGHT = 0
        const val POSITION_CENTER = 1
        const val POSITION_LEFT = 2
    }
}
