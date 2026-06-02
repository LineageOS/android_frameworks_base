/*
 * Copyright (C) 2023 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the specific language governing
 * permissions and limitations under the License.
 *
 */

package com.android.systemui.statusbar.data.repository

import android.provider.Settings
import com.android.systemui.Dumpable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dump.DumpManager
import com.android.systemui.dump.util.asIndenting
import com.android.systemui.dump.util.println
import com.android.systemui.qs.flags.StatusBarSettings
import com.android.systemui.shared.settings.data.repository.SecureSettingsRepository
import com.android.systemui.statusbar.NotificationListener
import com.android.systemui.statusbar.data.model.NotificationClutterModel
import java.io.PrintWriter
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Exposes state pertaining to settings tracked over the [NotificationListener] boundary. */
@SysUISingleton
class NotificationListenerSettingsRepository
@Inject
constructor(
    dumpManager: DumpManager,
    private val secureSettingsRepository: SecureSettingsRepository,
    @Application private val scope: CoroutineScope,
) : Dumpable {
    companion object {
        const val DEFAULT_NOTIFICATION_ICONS_STATUS = Settings.Secure.NOTIFICATION_ICONS_HIDE_SILENT
    }

    /** Should icons for silent notifications be shown in the status bar? */
    val showSilentStatusIcons = MutableStateFlow(true)

    val notificationIconsStatus: StateFlow<NotificationClutterModel> =
        secureSettingsRepository
            .intSetting(
                Settings.Secure.NOTIFICATION_ICONS_STATUS,
                DEFAULT_NOTIFICATION_ICONS_STATUS,
            )
            .map { status ->
                when (status) {
                    Settings.Secure.NOTIFICATION_ICONS_SHOW_ALL -> NotificationClutterModel.ShowAll
                    Settings.Secure.NOTIFICATION_ICONS_HIDE_SILENT ->
                        NotificationClutterModel.HideSilent
                    Settings.Secure.NOTIFICATION_ICONS_SHOW_NONE ->
                        NotificationClutterModel.ShowNone
                    else -> NotificationClutterModel.HideSilent
                }
            }
            .stateIn(scope, SharingStarted.Eagerly, NotificationClutterModel.HideSilent)

    init {
        dumpManager.registerCriticalDumpable(this)
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.asIndenting().run {
            println("showSilentStatusIcons", showSilentStatusIcons.value)
            if (StatusBarSettings.isEnabled) {
                println("notificationIconsStatus", notificationIconsStatus.value)
            }
        }
    }
}
