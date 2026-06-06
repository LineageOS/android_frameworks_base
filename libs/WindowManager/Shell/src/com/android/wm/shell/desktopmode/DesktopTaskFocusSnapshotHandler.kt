/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/software/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.wm.shell.desktopmode

import android.app.ActivityManager.RunningTaskInfo
import android.os.RemoteException
import android.window.TaskSnapshotManager
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.FocusTransitionListener
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.FocusTransitionObserver

/** Handles taking task snapshots when a desktop task loses focus. */
class DesktopTaskFocusSnapshotHandler(
    private val userRepositories: DesktopUserRepositories,
    private val focusTransitionObserver: FocusTransitionObserver,
    private val taskSnapshotManager: TaskSnapshotManager,
    private val mainExecutor: ShellExecutor,
    shellInit: ShellInit,
) : FocusTransitionListener {

    init {
        shellInit.addInitCallback(::onInit, this)
    }

    private fun onInit() {
        if (Flags.enableDesktopTaskSnapshotOnFocusLoss()) {
            focusTransitionObserver.setLocalFocusTransitionListener(this, mainExecutor)
        }
    }

    override fun onFocusedTaskChanged(
        taskInfo: RunningTaskInfo,
        isFocusedOnDisplay: Boolean,
        isFocusedGlobally: Boolean,
    ) {
        if (!isFocusedGlobally) {
            val repository = userRepositories.getProfile(taskInfo.userId)
            if (repository.isActiveTask(taskInfo.taskId)) {
                try {
                    // protolog:skip-transform
                    ProtoLog.d(
                        WM_SHELL_DESKTOP_MODE,
                        "$TAG: onFocusedTaskChanged: taking snapshot for taskId=%d (lost focus)",
                        taskInfo.taskId,
                    )
                    taskSnapshotManager.takeTaskSnapshot(taskInfo.taskId, true)
                } catch (e: RemoteException) {
                    // protolog:skip-transform
                    ProtoLog.e(
                        WM_SHELL_DESKTOP_MODE,
                        "$TAG: onFocusedTaskChanged: failed to take task snapshot: %s",
                        e,
                    )
                }
            }
        }
    }

    private companion object {
        private const val TAG = "DesktopTaskFocusSnapshotHandler"
    }
}
