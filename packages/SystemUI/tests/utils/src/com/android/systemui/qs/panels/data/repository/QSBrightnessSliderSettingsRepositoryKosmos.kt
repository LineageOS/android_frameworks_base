/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.data.repository

import com.android.systemui.kosmos.Kosmos

val Kosmos.fakeQSBrightnessSliderSettingsRepository by
    Kosmos.Fixture { FakeQSBrightnessSliderSettingsRepository() }

val Kosmos.qsBrightnessSliderSettingsRepository: QSBrightnessSliderSettingsRepository by
    Kosmos.Fixture { fakeQSBrightnessSliderSettingsRepository }
