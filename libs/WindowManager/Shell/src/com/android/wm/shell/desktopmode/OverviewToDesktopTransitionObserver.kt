/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.wm.shell.desktopmode

import android.os.IBinder
import android.os.RemoteException
import android.util.Slog
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions

/**
 * Observer that tracks transitions related to moving tasks from Overview to desktop mode (either
 * entering desktop mode or moving a task to a specific desk) and notifies Launcher via callbacks
 * when they complete.
 */
class OverviewToDesktopTransitionObserver(
    private val transitions: Transitions,
    shellInit: ShellInit,
) : Transitions.TransitionObserver {

    private val transitionToMoveToDesktop =
        mutableMapOf<IBinder, MutableList<IMoveToDesktopCallback>>()

    private class PendingMoveToDesk(
        val callback: IMoveToDeskCallback,
        val minimizedTaskIds: IntArray,
    )

    private val transitionToMoveToDesk = mutableMapOf<IBinder, MutableList<PendingMoveToDesk>>()

    init {
        shellInit.addInitCallback(::onInit, this)
    }

    fun onInit() {
        transitions.registerObserver(this)
    }

    override fun onTransitionMerged(merged: IBinder, playing: IBinder) {
        val desktopCallbacks = transitionToMoveToDesktop.remove(merged)
        if (desktopCallbacks != null) {
            transitionToMoveToDesktop.getOrPut(playing) { mutableListOf() }.addAll(desktopCallbacks)
        }
        val deskCallbacks = transitionToMoveToDesk.remove(merged)
        if (deskCallbacks != null) {
            transitionToMoveToDesk.getOrPut(playing) { mutableListOf() }.addAll(deskCallbacks)
        }
    }

    override fun onTransitionFinished(transition: IBinder, aborted: Boolean) {
        try {
            transitionToMoveToDesktop[transition]?.forEach { callback ->
                callback.onTaskMovedToDesktop()
            }
            transitionToMoveToDesktop.clear()

            transitionToMoveToDesk[transition]?.forEach { pendingMove ->
                val result =
                    MoveToDeskResult().apply {
                        type =
                            if (aborted) MoveToDeskResultType.FAILURE
                            else MoveToDeskResultType.SUCCESS
                        minimizedTaskIds = pendingMove.minimizedTaskIds
                    }
                pendingMove.callback.onMoveToDeskResult(result)
            }
            transitionToMoveToDesk.clear()
        } catch (e: RemoteException) {
            Slog.e(TAG, "Error calling callback for transition: $transition", e)
        }
    }

    /** Adds a pending callback for a transition that moves a task to the desktop. */
    fun addPendingOverviewTransition(transition: IBinder?, callback: IMoveToDesktopCallback?) {
        if (transition == null || callback == null) return
        transitionToMoveToDesktop.getOrPut(transition) { mutableListOf() }.add(callback)
    }

    /** Adds a pending callback for a transition that moves a task to a specific desk. */
    fun addPendingMoveToDeskTransition(
        transition: IBinder,
        callback: IMoveToDeskCallback,
        minimizedTaskIds: IntArray,
    ) {
        transitionToMoveToDesk
            .getOrPut(transition) { mutableListOf() }
            .add(PendingMoveToDesk(callback, minimizedTaskIds))
    }

    companion object {
        const val TAG = "OverviewToDesktopTransitionObserver"
    }
}
