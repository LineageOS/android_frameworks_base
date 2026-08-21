/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.wm.shell.fullscreen

import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.os.IBinder
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_TRANSITIONS
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions

/**
 * A [Transitions.TransitionHandler] for handling hide and remove transitions for fullscreen tasks.
 */
class FullscreenHideAndRemoveTransitionHandler(
    private val transitions: Transitions,
    shellInit: ShellInit,
) : Transitions.TransitionHandler {

    init {
        shellInit.addInitCallback({ transitions.addHandler(this) }, this)
    }

    private data class PendingHideAndRemoveInfo(
        val taskId: Int,
        val taskToken: WindowContainerToken,
    )

    private val pendingTransitions = mutableMapOf<IBinder, PendingHideAndRemoveInfo>()

    /** Starts a hide and remove transition for fullscreen task [taskId]. */
    fun startHideAndRemoveTransition(
        wct: WindowContainerTransaction,
        taskId: Int,
        taskToken: WindowContainerToken,
    ): IBinder {
        if (!Flags.desktopHideAndRemove()) error("desktop_hide_and_remove flag isn't enabled.")
        return transitions
            .startTransition(WindowManager.TRANSIT_CLOSE, wct, /* handler= */ this)
            .also { transition ->
                pendingTransitions[transition] = PendingHideAndRemoveInfo(taskId, taskToken)
            }
    }

    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ): Boolean {
        val pending = pendingTransitions.remove(transition) ?: return false
        val closeChange = findHideAndRemoveFullscreenTaskChange(info, pending)
        if (closeChange == null) {
            ProtoLog.w(
                WM_SHELL_TRANSITIONS,
                "Should have a hide and remove closing fullscreen task",
            )
            return false
        }
        ProtoLog.v(
            WM_SHELL_TRANSITIONS,
            "Animating hide and remove fullscreen Task#%d",
            pending.taskId,
        )
        val closeTaskInfo = closeChange.taskInfo
        if (
            closeTaskInfo?.taskId == pending.taskId &&
                closeChange.mode == WindowManager.TRANSIT_TO_BACK
        ) {
            removeTaskAfterHidingTransition(closeTaskInfo.taskId, closeTaskInfo.token)
        }

        // Still let the default animation run
        return false
    }

    override fun onTransitionConsumed(
        transition: IBinder,
        aborted: Boolean,
        finishTransaction: SurfaceControl.Transaction?,
    ) {
        val pending = pendingTransitions.remove(transition) ?: return
        removeTaskAfterHidingTransition(pending.taskId, pending.taskToken)
    }

    override fun handleRequestOnly(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): Transitions.RequestResult? = null

    private fun findHideAndRemoveFullscreenTaskChange(
        info: TransitionInfo,
        pending: PendingHideAndRemoveInfo,
    ): TransitionInfo.Change? {
        val change =
            info.changes.firstOrNull { change ->
                change.mode == WindowManager.TRANSIT_TO_BACK &&
                    !change.hasAnyFlag(TransitionInfo.FLAG_IS_WALLPAPER) &&
                    change.taskInfo?.taskId == pending.taskId &&
                    change.taskInfo?.windowingMode == WINDOWING_MODE_FULLSCREEN
            }
        if (change == null) return null
        if (change.taskInfo?.token != pending.taskToken)
            error("Task${pending.taskId}'s tokens mismatch.")
        return change
    }

    private fun removeTaskAfterHidingTransition(taskId: Int, taskToken: WindowContainerToken) {
        transitions.runOnIdle {
            ProtoLog.v(
                WM_SHELL_TRANSITIONS,
                "Actually remove fullscreen task#%d after hiding.",
                taskId,
            )
            val removalWct = WindowContainerTransaction().removeTask(taskToken)
            transitions.startTransition(
                WindowManager.TRANSIT_CLOSE,
                removalWct,
                /* handler= */ null,
            )
        }
    }
}
