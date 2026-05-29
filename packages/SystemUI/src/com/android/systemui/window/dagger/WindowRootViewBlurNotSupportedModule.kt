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

package com.android.systemui.window.dagger

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.window.data.repository.NoopWindowRootViewBlurRepository
import com.android.systemui.window.data.repository.WindowRootViewBlurRepository
import com.android.systemui.window.ui.BlurChoreographer
import com.android.systemui.window.ui.NoopBlurChoreographer
import dagger.Binds
import dagger.Module
import dagger.Provides
import javax.inject.Named

/** Module that can be installed in sysui variants where we don't support cross window blur. */
@Module
interface WindowRootViewBlurNotSupportedModule {
    @Binds
    @SysUISingleton
    fun bindWindowRootViewBlurRepository(
        windowRootViewBlurRepositoryImpl: NoopWindowRootViewBlurRepository
    ): WindowRootViewBlurRepository

    companion object {
        @Provides
        @SysUISingleton
        @Named("ShadeWindowBlurChoreographer")
        fun providesShadeWindowBlurChoreographer(): BlurChoreographer {
            return NoopBlurChoreographer()
        }
    }
}
