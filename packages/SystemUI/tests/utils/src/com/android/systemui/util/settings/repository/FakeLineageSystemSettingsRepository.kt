/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.util.settings.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class FakeLineageSystemSettingsRepository : LineageSystemSettingsRepository {
    private val settings = MutableStateFlow<Map<String, Int>>(emptyMap())

    override fun intSetting(name: String, defaultValue: Int): Flow<Int> =
        settings.map { it[name] ?: defaultValue }.distinctUntilChanged()

    fun setInt(name: String, value: Int) {
        settings.update { it + (name to value) }
    }
}
