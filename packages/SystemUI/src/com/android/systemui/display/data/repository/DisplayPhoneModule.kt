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

package com.android.systemui.display.data.repository

import android.view.Display
import com.android.app.displaylib.PerDisplayRepository
import com.android.systemui.agenticon.ui.viewmodel.AgentIconViewModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.display.dagger.ReferenceSysUIDisplaySubcomponent
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent
import dagger.Module
import dagger.Provides

@Module
object DisplayPhoneModule {

    @Suppress("UNCHECKED_CAST") // Guaranteed to be a ReferenceSysUIDisplaySubcomponent
    @Provides
    @SysUISingleton
    fun displayPhoneSubcomponentRepository(
        perDisplaySubcomponentRepository: PerDisplayRepository<SystemUIDisplaySubcomponent>
    ): PerDisplayRepository<ReferenceSysUIDisplaySubcomponent> {
        return perDisplaySubcomponentRepository
            as PerDisplayRepository<ReferenceSysUIDisplaySubcomponent>
    }

    @Provides
    @SysUISingleton
    fun agentIconViewModel(
        displayPhoneSubcomponentRepo: PerDisplayRepository<ReferenceSysUIDisplaySubcomponent>
    ): AgentIconViewModel {
        // TODO(b/514312074): Provide main display viewModel until true multi-display support is
        //     implemented.
        return displayPhoneSubcomponentRepo[Display.DEFAULT_DISPLAY]!!.agentIconViewModel
    }
}
