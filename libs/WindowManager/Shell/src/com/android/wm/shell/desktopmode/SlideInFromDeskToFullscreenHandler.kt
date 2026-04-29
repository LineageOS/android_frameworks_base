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
import android.window.TransitionInfo
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.transition.Transitions
import javax.inject.Inject

/**
 * Animates the transition from a Desk to Fullscreen Task. The Fullscreen task slides in from the
 * left side and the desk slides out form the right.
 */
class SlideInFromDeskToFullscreenHandler @Inject constructor() {
    fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ): Boolean {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "SlideInFromDeskToFullscreenHandler: startAnimation called",
        )
        // TODO: b/482298538 - Implement the actual slide-in animation here.
        // Stub: commit transactions immediately
        startTransaction.apply()
        finishCallback.onTransitionFinished(/* wct= */ null)
        return true
    }
}
