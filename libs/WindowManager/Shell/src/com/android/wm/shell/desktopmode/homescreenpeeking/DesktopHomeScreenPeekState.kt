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
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import kotlin.properties.Delegates

/** Stores peek state and information about desktop tasks being peeked to show the home screen. */
class DesktopHomeScreenPeekState {
    var peekState: PeekState by
        Delegates.observable(PeekState.UNPEEKING) { _, _, newState ->
            ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: %s", TAG, newState.name)
            listeners.forEach { newState.notify(it) }
        }

    fun isPeeking() = peekState != PeekState.UNPEEKING

    /** The bounds of desktop tasks before they were peeked. */
    private var _taskBoundsBeforePeek: MutableMap<Int, Rect> = mutableMapOf()

    /** Sets bounds of desktop tasks before they were peeked, replacing all previous bounds. */
    fun updateTaskBoundsBeforePeek(bounds: Map<Int, Rect>) {
        _taskBoundsBeforePeek.apply {
            clear()
            putAll(bounds)
        }
    }

    /** The bounds of desktop tasks while they are peeked. */
    private var _taskBoundsDuringPeek: MutableMap<Int, Rect> = mutableMapOf()

    /** Sets bounds of desktop tasks while they are peeked, replacing all previous bounds. */
    fun updateTaskBoundsDuringPeek(bounds: Map<Int, Rect>) {
        _taskBoundsDuringPeek.apply {
            clear()
            putAll(bounds)
        }
    }

    /** Returns whether the given task is currently in a peeked state. */
    fun isTaskPeeked(taskId: Int): Boolean {
        return isPeeking() && _taskBoundsDuringPeek.containsKey(taskId)
    }

    /**
     * Returns the bounds of the task prior to being peeked. If none exist, returns the
     * lastNonFullscreenBounds of that task.
     */
    fun getRestoreBoundsForTask(task: ActivityManager.RunningTaskInfo): Rect? {
        return _taskBoundsBeforePeek[task.taskId]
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
    fun getPeekedBoundsForTask(taskId: Int): Rect? {
        return _taskBoundsDuringPeek[taskId]
    }

    /** Returns a read-only collection of all task bounds currently in the peek state. */
    fun getAllPeekedTaskBounds(): Collection<Rect> = _taskBoundsDuringPeek.values

    /** Resets the peek state back to default values. */
    fun clearPeekState() {
        peekState = PeekState.UNPEEKING
        _taskBoundsBeforePeek.clear()
        _taskBoundsDuringPeek.clear()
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

    /** Listener for home screen peek state changes. */
    interface OnPeekStateChangeListener {
        /** Called when a peek transition starts. */
        fun onPeekStarted() {}

        /** Called when a peek transition finishes. */
        fun onPeekFinished() {}

        /** Called when an unpeek transition starts. */
        fun onUnpeekStarted() {}

        /** Called when an unpeek transition finishes. */
        fun onUnpeekFinished() {}
    }

    enum class PeekState(val notify: (OnPeekStateChangeListener) -> Unit) {
        PEEK_REQUESTED({ it.onPeekStarted() }),
        PEEKING({ it.onPeekFinished() }),
        UNPEEK_REQUESTED({ it.onUnpeekStarted() }),
        UNPEEKING({ it.onUnpeekFinished() }),
    }

    companion object {
        private const val TAG = "DesktopHomeScreenPeekState"
    }
}
