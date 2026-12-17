/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.shared.domain.interactor

import com.android.systemui.kosmos.Kosmos
import com.android.systemui.util.settings.repository.lineageSystemSettingsRepository

val Kosmos.statusBarClockPositionInteractor by
    Kosmos.Fixture { StatusBarClockPositionInteractor(lineageSystemSettingsRepository) }
