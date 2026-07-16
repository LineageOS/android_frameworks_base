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

package com.android.systemui.keyguard.data.repository

import android.app.ActivityManager.RunningTaskInfo
import com.android.keyguard.logging.KeyguardLogger
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.keyguard.data.model.ShowWhenLockedActivityInfoModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Maintains state about "occluding" activities - activities with FLAG_SHOW_WHEN_LOCKED, which are
 * capable of displaying over the lockscreen while the device is still locked (such as Google Maps
 * navigation).
 *
 * Window Manager considers the device to be in the "occluded" state whenever such an activity is on
 * top of the task stack, including while we're unlocked, while keyguard code considers us to be
 * occluded only when we're locked, with an occluding activity currently displaying over the
 * lockscreen.
 *
 * This dual definition is confusing, so this repository collects all of the signals WM gives us,
 * and consolidates them into [showWhenLockedActivityInfo], which is the actual question WM is
 * answering when they say whether we're 'occluded'. Keyguard then uses this signal to conditionally
 * transition to [KeyguardState.OCCLUDED] where appropriate.
 */
interface KeyguardOcclusionRepository {
    val showWhenLockedActivityInfo: StateFlow<ShowWhenLockedActivityInfoModel>

    /** Called by [IKeyguardService.setOccluded] to set the occlusion boolean. */
    fun setOccludedFromWm(isOccluded: Boolean)

    /** Called by [WindowManagerOcclusionManager] during occlude/unocclude remote animations. */
    fun setOccludedFromRemoteAnimation(onTop: Boolean, taskInfo: RunningTaskInfo?)

    /** Called when the occluding task changes. */
    fun setOccludingTask(taskInfo: RunningTaskInfo?)
}

@SysUISingleton
class KeyguardOcclusionRepositoryImpl @Inject constructor(val logger: KeyguardLogger) :
    KeyguardOcclusionRepository {

    private companion object {
        private val INITIAL_STATE =
            ShowWhenLockedActivityInfoModel(isOnTop = false, taskInfo = null)
    }

    private val _showWhenLockedActivityInfo = MutableStateFlow(INITIAL_STATE)
    override val showWhenLockedActivityInfo: StateFlow<ShowWhenLockedActivityInfoModel> =
        _showWhenLockedActivityInfo.asStateFlow()

    override fun setOccludedFromWm(isOccluded: Boolean) {
        updateAndLog(
            update = { state ->
                if (isOccluded) {
                    // Become occluded, retain the taskInfo we already buffered
                    state.copy(isOnTop = true, hasBeenOnTop = true)
                } else {
                    // Unocclude, clear everything
                    state.copy(isOnTop = false, taskInfo = null, hasBeenOnTop = false)
                }
            },
            log = { logger.logOccludedFromWm(isOccluded) },
        )
    }

    override fun setOccludedFromRemoteAnimation(onTop: Boolean, taskInfo: RunningTaskInfo?) {
        updateAndLog(
            update = { state ->
                val hasBeenOnTop = onTop || (state.hasBeenOnTop && taskInfo != null)
                state.copy(isOnTop = onTop, taskInfo = taskInfo, hasBeenOnTop = hasBeenOnTop)
            },
            log = { logger.logOccludedFromRemoteAnimation(onTop, taskInfo) },
        )
    }

    override fun setOccludingTask(taskInfo: RunningTaskInfo?) {
        _showWhenLockedActivityInfo.update { state ->
            if (state.isOnTop && taskInfo == null) {
                // Prevent intermittent state drop: if we are occluded and task goes
                // null, retain current taskInfo until OccludedFromWm(false)
                // arrives.
                logger.logOccludingTaskNullIgnored(state.taskInfo)
                state
            } else {
                val newState = state.copy(taskInfo = taskInfo)
                if (state != newState) {
                    logger.logOccludingTaskChanged(taskInfo)
                }
                newState
            }
        }
    }

    private inline fun updateAndLog(
        update: (ShowWhenLockedActivityInfoModel) -> ShowWhenLockedActivityInfoModel,
        log: () -> Unit,
    ) {
        lateinit var oldState: ShowWhenLockedActivityInfoModel
        lateinit var newState: ShowWhenLockedActivityInfoModel
        _showWhenLockedActivityInfo.update { state ->
            oldState = state
            newState = update(state)
            newState
        }
        if (oldState != newState) {
            log()
        }
    }
}
