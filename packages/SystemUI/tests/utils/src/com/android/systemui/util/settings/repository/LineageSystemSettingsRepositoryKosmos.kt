/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.util.settings.repository

import com.android.systemui.kosmos.Kosmos

val Kosmos.fakeLineageSystemSettingsRepository by
    Kosmos.Fixture { FakeLineageSystemSettingsRepository() }

var Kosmos.lineageSystemSettingsRepository: LineageSystemSettingsRepository by
    Kosmos.Fixture { fakeLineageSystemSettingsRepository }
