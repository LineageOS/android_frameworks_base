/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.shared.domain.interactor

import android.app.WindowConfiguration
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.shared.system.ActivityManagerWrapper
import com.android.systemui.shared.system.TaskStackChangeListener
import com.android.systemui.shared.system.TaskStackChangeListeners
import com.android.systemui.util.settings.repository.LineageSystemSettingsRepository
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import lineageos.providers.LineageSettings

/** Hides the status bar clock while the launcher is on top, if the user enabled it. */
@OptIn(ExperimentalCoroutinesApi::class)
@SysUISingleton
class StatusBarClockAutoHideInteractor
@Inject
constructor(
    lineageSystemSettingsRepository: LineageSystemSettingsRepository,
    private val taskStackChangeListeners: TaskStackChangeListeners,
    private val activityManagerWrapper: ActivityManagerWrapper,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) {
    private val isAutoHideEnabled: Flow<Boolean> =
        lineageSystemSettingsRepository
            .intSetting(LineageSettings.System.STATUS_BAR_CLOCK_AUTO_HIDE, 0)
            .map { it != 0 }

    private val isHomeTaskOnTop: Flow<Boolean> =
        conflatedCallbackFlow {
                val listener =
                    object : TaskStackChangeListener {
                        override fun onTaskStackChanged() {
                            trySend(isRunningTaskHome())
                        }
                    }
                taskStackChangeListeners.registerTaskStackListener(listener)
                trySend(isRunningTaskHome())
                awaitClose { taskStackChangeListeners.unregisterTaskStackListener(listener) }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)

    /** True if the clock should be hidden because the launcher is on top. */
    val isClockAutoHidden: Flow<Boolean> =
        isAutoHideEnabled
            .flatMapLatest { enabled -> if (enabled) isHomeTaskOnTop else flowOf(false) }
            .distinctUntilChanged()

    private fun isRunningTaskHome(): Boolean =
        activityManagerWrapper.runningTask?.configuration?.windowConfiguration?.activityType ==
            WindowConfiguration.ACTIVITY_TYPE_HOME
}
