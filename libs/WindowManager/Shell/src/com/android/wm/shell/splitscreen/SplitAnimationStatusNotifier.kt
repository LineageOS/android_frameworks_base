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
package com.android.wm.shell.splitscreen

import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.protolog.ShellProtoLogGroup
import com.android.wm.shell.splitscreen.SplitScreen.SplitInvocationListener
import java.util.concurrent.Executor

/**
 * Manages the split screen enter animation status notification and timeout failsafe.
 *
 * @param mainExecutor the main thread executor used to post the failsafe timeout runnable.
 */
class SplitAnimationStatusNotifier(private val mainExecutor: ShellExecutor) {
    private var listener: SplitInvocationListener? = null
    private var executor: Executor? = null

    private val resetAnimationFinishedRunnable = Runnable {
        ProtoLog.w(
            ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
            "splitAnimationStatus: failsafe triggered",
        )
        notifySplitAnimationStatus(false /* animationRunning */)
    }

    /**
     * Registers a listener to be notified when the split screen animation status changes.
     *
     * @param listener the split animation listener.
     * @param executor the executor on which the listener callback will be dispatched.
     */
    fun registerSplitAnimationListener(listener: SplitInvocationListener, executor: Executor) {
        this.listener = listener
        this.executor = executor
    }

    /**
     * Notifies the registered listener of the split screen animation status.
     *
     * Calling this method with `true` tells Launcher that the split enter animation is running so
     * gesture navigation (swipe up) can be disabled. When called with `true`, a 3-second failsafe
     * timeout is scheduled. When called with `false`, any scheduled timeout is canceled.
     *
     * @param animationRunning `true` if the animation is starting/running; `false` when it
     *   completes or is aborted.
     */
    fun notifySplitAnimationStatus(animationRunning: Boolean) {
        if (listener == null || executor == null) {
            return
        }
        mainExecutor.removeCallbacks(resetAnimationFinishedRunnable)
        if (animationRunning) {
            ProtoLog.d(
                ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                "splitAnimationStatus: Scheduling %dms failsafe timeout.",
                SPLIT_ENTER_ANIMATION_TIMEOUT_MS,
            )
            mainExecutor.executeDelayed(
                resetAnimationFinishedRunnable,
                SPLIT_ENTER_ANIMATION_TIMEOUT_MS.toLong(),
            )
        } else {
            ProtoLog.d(
                ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                "splitAnimationStatus: false (re-enabling gesture nav). " +
                    "Canceled pending timeout.",
            )
        }
        executor!!.execute { listener!!.onSplitAnimationInvoked(animationRunning) }
    }

    companion object {
        private const val SPLIT_ENTER_ANIMATION_TIMEOUT_MS = 3000
    }
}
