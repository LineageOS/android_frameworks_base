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

package com.android.wm.shell.desktopmode.homescreenpeeking

import android.app.ActivityManager
import android.graphics.Rect
import android.view.Display.DEFAULT_DISPLAY
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.desktopmode.data.DesktopRepository.Companion.INVALID_DESK_ID
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE

/** Stores peek state and information about desktop tasks being peeked to show the home screen. */
class DesktopHomeScreenPeekState {
    private val deskIdDeskStateMap = mutableMapOf<Int, DeskState>()

    private fun getOrCreateDeskState(deskId: Int): DeskState? {
        if (deskId == INVALID_DESK_ID) return null
        return deskIdDeskStateMap.getOrPut(deskId) { DeskState() }
    }

    /** Gets the current peek state for the provided desk ID. */
    fun getPeekState(deskId: Int = INVALID_DESK_ID) =
        deskIdDeskStateMap[deskId]?.peekState ?: PeekState.UNPEEKING

    /** Sets the peek state for a specific display and desk, notifying registered listeners. */
    fun setPeekState(deskId: Int, state: PeekState) {
        val deskState = getOrCreateDeskState(deskId) ?: return
        if (deskState.peekState == state) return
        deskState.peekState = state
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: deskId=%d %s", TAG, deskId, state.name)
        listeners.forEach { state.notify(it, deskId) }
    }

    fun isPeeking(deskId: Int = INVALID_DESK_ID) = getPeekState(deskId) != PeekState.UNPEEKING

    /** Sets bounds of desktop tasks before they were peeked, replacing all previous bounds. */
    fun updateTaskBoundsBeforePeek(deskId: Int, bounds: Map<Int, Rect>) {
        getOrCreateDeskState(deskId)?.taskBoundsBeforePeek?.apply {
            clear()
            putAll(bounds)
        }
    }

    /** Sets bounds of desktop tasks while they are peeked, replacing all previous bounds. */
    fun updateTaskBoundsDuringPeek(deskId: Int, bounds: Map<Int, Rect>) {
        getOrCreateDeskState(deskId)?.taskBoundsDuringPeek?.apply {
            clear()
            putAll(bounds)
        }
    }

    /** Returns whether the given task is currently in a peeked state. */
    fun isTaskPeeked(deskId: Int, taskId: Int): Boolean {
        return isPeeking(deskId) &&
            deskIdDeskStateMap[deskId]?.taskBoundsDuringPeek?.containsKey(taskId) ?: false
    }

    /**
     * Returns the bounds of the task prior to being peeked. If none exist, returns the
     * lastNonFullscreenBounds of that task.
     */
    fun getRestoreBoundsForTask(deskId: Int, task: ActivityManager.RunningTaskInfo): Rect? {
        return deskIdDeskStateMap[deskId]?.taskBoundsBeforePeek?.get(task.taskId)
            ?: task.lastNonFullscreenBounds.also {
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "%s: appBoundsBeforePeek for task ID %d are null." +
                        "Falling back to lastNonFullscreenBounds",
                    TAG,
                    task.taskId,
                )
            }
    }

    /** Returns the bounds of the task while it is peeked. */
    fun getPeekedBoundsForTask(deskId: Int, taskId: Int): Rect? {
        return deskIdDeskStateMap[deskId]?.taskBoundsDuringPeek?.get(taskId)
    }

    /** Returns a read-only collection of all task bounds currently in the peek state. */
    fun getAllPeekedTaskBounds(deskId: Int): Collection<Rect> =
        deskIdDeskStateMap[deskId]?.taskBoundsDuringPeek?.values ?: emptyList()

    /** Resets the peek state back to default values for a specific display and desk. */
    fun clearPeekState(deskId: Int) {
        setPeekState(deskId, PeekState.UNPEEKING)
        deskIdDeskStateMap.remove(deskId)
    }

    private val listeners: MutableSet<OnPeekStateChangeListener> = mutableSetOf()

    /** Adds a listener for peek state changes. */
    fun addListener(listener: OnPeekStateChangeListener) {
        listeners.add(listener)
    }

    /** Removes a listener for peek state changes. */
    fun removeListener(listener: OnPeekStateChangeListener) {
        listeners.remove(listener)
    }

    // Currently we only peek the default display, as Launcher is not present on other displays,
    // but define this as a function here for future expansion.
    internal fun getSupportedDisplayId(): Int = DEFAULT_DISPLAY

    /** Listener for home screen peek state changes. */
    interface OnPeekStateChangeListener {
        /** Called when a peek transition starts. */
        fun onPeekStarted(deskId: Int) {}

        /** Called when a peek transition finishes. */
        fun onPeekFinished(deskId: Int) {}

        /** Called when an unpeek transition starts. */
        fun onUnpeekStarted(deskId: Int) {}

        /** Called when an unpeek transition finishes. */
        fun onUnpeekFinished(deskId: Int) {}
    }

    enum class PeekState(val notify: (listener: OnPeekStateChangeListener, deskId: Int) -> Unit) {
        PEEK_REQUESTED({ listener, deskId -> listener.onPeekStarted(deskId) }),
        PEEKING({ listener, deskId -> listener.onPeekFinished(deskId) }),
        UNPEEK_REQUESTED({ listener, deskId -> listener.onUnpeekStarted(deskId) }),
        UNPEEKING({ listener, deskId -> listener.onUnpeekFinished(deskId) }),
    }

    /**
     * Maintains peeking state and associated task window bounds (before/during peeking) per desk.
     */
    private class DeskState {
        var peekState: PeekState = PeekState.UNPEEKING
        val taskBoundsBeforePeek: MutableMap<Int, Rect> = mutableMapOf()
        val taskBoundsDuringPeek: MutableMap<Int, Rect> = mutableMapOf()
    }

    companion object {
        private const val TAG = "DesktopHomeScreenPeekState"
    }
}
