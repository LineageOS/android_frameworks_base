/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.shared.domain.interactor

import android.content.res.Resources
import android.provider.Settings
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.res.R
import com.android.systemui.shared.settings.data.repository.SecureSettingsRepository
import com.android.systemui.statusbar.phone.ui.StatusBarIconController
import com.android.systemui.statusbar.systemstatusicons.domain.interactor.SystemStatusIconBlocklistInteractor
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** A place to define the blocklist/allowlist for home status bar icons */
@SysUISingleton
class HomeStatusBarIconBlockListInteractor
@Inject
constructor(@Main res: Resources, secureSettingsRepository: SecureSettingsRepository) :
    SystemStatusIconBlocklistInteractor {
    private val defaultBlockedIcons =
        res.getStringArray(R.array.config_collapsed_statusbar_icon_blocklist)

    private val vibrateIconSlot = res.getString(com.android.internal.R.string.status_bar_volume)
    private val muteIconSlot = res.getString(com.android.internal.R.string.status_bar_mute)

    private val showRingerSettings = res.getBoolean(R.bool.config_statusbar_ringer_icon_supported)

    /** Tracks the user setting [Settings.Secure.STATUS_BAR_SHOW_VIBRATE_ICON] */
    private val shouldShowVibrateIcon: Flow<Boolean> =
        if (showRingerSettings) {
            secureSettingsRepository.boolSetting(
                Settings.Secure.STATUS_BAR_SHOW_VIBRATE_ICON,
                false,
            )
        } else {
            flowOf(false)
        }

    /** Tracks the user setting [Settings.Secure.STATUS_BAR_SHOW_MUTE_ICON] */
    private val shouldShowMuteIcon: Flow<Boolean> =
        if (showRingerSettings) {
            secureSettingsRepository.boolSetting(Settings.Secure.STATUS_BAR_SHOW_MUTE_ICON, true)
        } else {
            flowOf(false)
        }

    override val blockedIconSlots: Flow<Set<String>> =
        combine(shouldShowVibrateIcon, shouldShowMuteIcon) { showVibrate, showMute ->
            val defaultSet = defaultBlockedIcons.toMutableSet()
            // It's possible that the vibrate icon was in the default blocklist, so we manually
            // merge the setting and list
            if (showVibrate) {
                defaultSet.remove(vibrateIconSlot)
            } else {
                defaultSet.add(vibrateIconSlot)
            }

            if (showMute) {
                defaultSet.remove(muteIconSlot)
            } else {
                defaultSet.add(muteIconSlot)
            }

            defaultSet
        }

    val iconBlockList: Flow<List<String>> = blockedIconSlots.map { it.toList() }

    private val defaultUserHiddenIconSlots =
        res.getStringArray(R.array.config_statusBarIconsToExclude).toSet()

    /** Slots the user hid through [StatusBarIconController.ICON_HIDE_LIST]. */
    val userHiddenIconSlots: Flow<Set<String>> =
        secureSettingsRepository
            .stringSetting(StatusBarIconController.ICON_HIDE_LIST)
            .map { hideList ->
                hideList?.split(",")?.filter(String::isNotEmpty)?.toSet()
                    ?: defaultUserHiddenIconSlots
            }
}
