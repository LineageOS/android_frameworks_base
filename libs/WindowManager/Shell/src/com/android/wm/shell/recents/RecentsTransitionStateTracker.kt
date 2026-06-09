/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.wm.shell.recents

import android.util.SparseArray
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.dagger.WMSingleton
import com.android.wm.shell.sysui.ShellInit
import javax.inject.Inject

/** Tracks the state of recents transitions across all displays. */
@WMSingleton
class RecentsTransitionStateTracker
@Inject
constructor(
    shellInit: ShellInit,
    private val recentsTransitionHandler: RecentsTransitionHandler,
    private val displayController: DisplayController,
) : DisplayController.OnDisplaysChangedListener {

    private val perDisplay: SparseArray<PerDisplayRecentsTransitionStateListener> = SparseArray()

    init {
        shellInit.addInitCallback({ onInit() }, this)
    }

    private fun onInit() {
        displayController.addDisplayWindowListener(this)
    }

    /** Returns the [PerDisplayRecentsTransitionStateListener] for the given display. */
    fun forDisplay(displayId: Int): PerDisplayRecentsTransitionStateListener? {
        return perDisplay.get(displayId)
    }

    override fun onDisplayAdded(displayId: Int) {
        val stateHolder = PerDisplayRecentsTransitionStateListener(displayId)
        recentsTransitionHandler.addTransitionStateListener(stateHolder)
        perDisplay.put(displayId, stateHolder)
    }

    override fun onDisplayRemoved(displayId: Int) {
        val stateHolder = perDisplay.removeReturnOld(displayId)
        if (stateHolder != null) {
            recentsTransitionHandler.removeTransitionStateListener(stateHolder)
        }
    }
}
