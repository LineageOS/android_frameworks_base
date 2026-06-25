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

package com.android.wm.shell.desktopmode

import android.os.IBinder
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import com.android.wm.shell.dagger.WMSingleton
import com.android.wm.shell.transition.Transitions

/** A [Transitions.TransitionHandler] that handles moving tasks between desks without animation. */
@WMSingleton
class MoveTaskFromDeskToDeskTransitionHandler(private val transitions: Transitions) :
    Transitions.TransitionHandler {

    private val pendingTransitions = mutableSetOf<IBinder>()

    /** Starts a transition to move a task to a desk. */
    fun startTransition(wct: WindowContainerTransaction): IBinder {
        val token = transitions.startTransition(TRANSIT_CHANGE, wct, this)
        pendingTransitions.add(token)
        return token
    }

    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ): Boolean {
        if (pendingTransitions.remove(transition)) {
            startT.apply()
            finishCallback.onTransitionFinished(null)
            return true
        }
        return false
    }

    override fun handleRequest(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): WindowContainerTransaction? {
        return null
    }
}
