/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui

import android.content.Context
import com.android.systemui.camera.data.repository.CameraProtectionRepositoryModule
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import dagger.Module
import dagger.Provides
import java.util.concurrent.Executor

@Module(includes = [CameraProtectionRepositoryModule::class])
object CameraProtectionModule {

    @Provides
    @SysUISingleton
    fun cameraProtectionLoader(
        factory: CameraProtectionLoaderImpl.Factory,
        context: Context,
    ): CameraProtectionLoader {
        return factory.create(context)
    }

    @Provides
    @SysUISingleton
    fun cameraAvailabilityListener(
        context: Context,
        @Main executor: Executor,
        cameraProtectionLoader: CameraProtectionLoader,
    ): CameraAvailabilityListener {
        return CameraAvailabilityListener.build(context, executor, cameraProtectionLoader)
    }
}
