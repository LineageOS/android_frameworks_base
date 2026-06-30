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

package com.android.systemui.keyguard.domain.startable

import android.view.Display
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.keyguard.domain.interactor.KeyguardOcclusionInteractor
import com.android.systemui.keyguard.shared.DriveDreamStateFromOcclusion
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.keyguard.KeyguardTransitions
import javax.inject.Inject

/** Hydrates KeyguardOcclusionInteractor with external WmShell occlusion events. */
@SysUISingleton
class KeyguardOcclusionStartable
@Inject
constructor(
    private val keyguardTransitions: KeyguardTransitions,
    private val interactor: KeyguardOcclusionInteractor,
) : CoreStartable {

    override fun start() {
        if (!DriveDreamStateFromOcclusion.isEnabled) {
            return
        }
        val listener = ShellTaskOrganizer.KeyguardOccludingTaskListener { displayId, taskInfo ->
            if (displayId == Display.DEFAULT_DISPLAY) {
                interactor.setOccludingTask(taskInfo)
            }
        }
        keyguardTransitions.registerOccludingTaskListener(listener)
    }
}
