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

import com.android.app.displaylib.PerDisplayInstanceRepositoryImpl
import com.android.app.displaylib.PerDisplayRepository
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent
import com.android.systemui.display.flags.DisplayComponentRepositoryFlag.isEagerInitializationEnabled
import dagger.Module
import dagger.Provides
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope

@SysUISingleton
class DisplayComponentInstanceProvider
@Inject
constructor(private val componentFactory: SystemUIDisplaySubcomponent.Factory) :
    PerDisplaySubcomponentInstanceProvider<SystemUIDisplaySubcomponent>(
        debugName = "SystemUIDisplaySubcomponent",
        componentFactory = { displayId -> componentFactory.create(displayId) },
        coroutineScopeExtractor = { displaySubcomponent ->
            displaySubcomponent.displayCoroutineScope
        },
        lifecycleListenersExtractor = { displaySubcomponent ->
            displaySubcomponent.lifecycleListeners
        },
    )

@Module
object DisplayComponentRepository {
    @SysUISingleton
    @Provides
    fun provideDisplayComponentRepository(
        repositoryFactory: PerDisplayInstanceRepositoryImpl.Factory<SystemUIDisplaySubcomponent>,
        instanceProvider: DisplayComponentInstanceProvider,
        @Background bgApplicationScope: CoroutineScope,
    ): PerDisplayRepository<SystemUIDisplaySubcomponent> {
        return repositoryFactory.create(
            debugName = "DisplayComponentInstanceProvider",
            instanceProvider,
            createInstanceEagerly = isEagerInitializationEnabled(),
            mainThreadForDefaultDisplayEagerlyCreation = true,
            coroutineScope = bgApplicationScope,
        )
    }
}
