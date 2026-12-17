/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.data.repository

import com.android.systemui.qs.panels.shared.model.BrightnessSliderPosition
import com.android.systemui.qs.panels.shared.model.BrightnessSliderVisibility
import kotlinx.coroutines.flow.MutableStateFlow

class FakeQSBrightnessSliderSettingsRepository : QSBrightnessSliderSettingsRepository {
    override val visibility = MutableStateFlow(BrightnessSliderVisibility.QS_ONLY)
    override val position = MutableStateFlow(BrightnessSliderPosition.TOP)
}
