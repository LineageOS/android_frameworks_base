/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.shared.domain.interactor

import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.shared.system.activityManagerWrapper
import com.android.systemui.shared.system.taskStackChangeListeners
import com.android.systemui.util.settings.repository.lineageSystemSettingsRepository

val Kosmos.statusBarClockAutoHideInteractor by
    Kosmos.Fixture {
        StatusBarClockAutoHideInteractor(
            lineageSystemSettingsRepository,
            taskStackChangeListeners,
            activityManagerWrapper,
            testDispatcher,
        )
    }
