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

package com.android.systemui.demomode.domain.interactor

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.demomode.DemoMode
import com.android.systemui.demomode.DemoModeController
import javax.inject.Inject

@SysUISingleton
class DemoModeInteractorImpl
@Inject
constructor(private val demoModeController: DemoModeController) : DemoModeInteractor {
    override var isInDemoMode by mutableStateOf(false)
        private set

    private val callback =
        object : DemoMode {
            override fun onDemoModeStarted() {
                isInDemoMode = true
            }

            override fun onDemoModeFinished() {
                isInDemoMode = false
            }

            override fun dispatchDemoCommand(command: String, args: Bundle) {}
        }

    override fun start() {
        demoModeController.addCallback(callback)
    }
}
