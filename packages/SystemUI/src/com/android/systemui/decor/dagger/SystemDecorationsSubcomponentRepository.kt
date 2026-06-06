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

package com.android.systemui.decor.dagger

import com.android.app.displaylib.PerDisplayInstanceRepositoryImpl
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.DisplayAware
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.PerDisplaySingleton
import com.android.systemui.display.data.repository.PerDisplayRepoDumpHelper
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope

/** Provides the [SystemDecorationsSubcomponent] for the current display. */
interface SystemDecorationsSubcomponentRepository {
    /**
     * The [SystemDecorationsSubcomponent] for this display. Null if system decorations are not
     * enabled for this display.
     */
    val systemDecorationsComponent: SystemDecorationsSubcomponent?
}

/**
 * Extension of [SystemDecorationsSubcomponentRepository] where the return type is
 * [ReferenceSystemDecorationsSubcomponent] instead of [SystemDecorationsSubcomponent].
 */
interface ReferenceSystemDecorationsSubcomponentRepository :
    SystemDecorationsSubcomponentRepository {

    override val systemDecorationsComponent: ReferenceSystemDecorationsSubcomponent?
}

/**
 * An implementation of [SystemDecorationsSubcomponentRepository] that uses
 * [PerDisplayInstanceRepositoryImpl] under the hood.
 */
@PerDisplaySingleton
class SystemDecorationsSubcomponentRepositoryImpl
@Inject
constructor(
    @param:DisplayAware private val displayId: Int,
    @param:DisplayAware private val displayScope: CoroutineScope,
    repositoryFactory: PerDisplayInstanceRepositoryImpl.Factory<SystemDecorationsSubcomponent>,
    instanceProvider: SystemDecorationsSubcomponentInstanceProvider,
    systemDecorationsSubcomponentInstanceLifecycleManager:
        SystemDecorationsSubcomponentInstanceLifecycleManager,
    private val perDisplayRepoDumpHelper: PerDisplayRepoDumpHelper,
) : SystemDecorationsSubcomponentRepository, SystemUIDisplaySubcomponent.LifecycleListener {

    private val debugName = "SystemDecorationsSubcomponentRepository(displayId=$displayId)"

    private val systemDecorationsComponentPerDisplayRepository =
        repositoryFactory.create(
            debugName = debugName,
            instanceProvider = instanceProvider,
            overrideLifecycleManager = systemDecorationsSubcomponentInstanceLifecycleManager,
            coroutineScope = displayScope,
        )

    override fun start() {
        // Calling our getter to initialize the system decorations component if needed.
        systemDecorationsComponent
    }

    override fun stop() {
        perDisplayRepoDumpHelper.onStop(debugName)
    }

    /**
     * The [SystemDecorationsSubcomponent] for this display. Null if system decorations are not
     * enabled for this display.
     */
    override val systemDecorationsComponent: SystemDecorationsSubcomponent?
        get() {
            return systemDecorationsComponentPerDisplayRepository[displayId]
        }
}

/**
 * An implementation of [ReferenceSystemDecorationsSubcomponentRepository] that delegates the [get]
 * call to the default [SystemDecorationsSubcomponentRepository] and casts to
 * [ReferenceSystemDecorationsSubcomponent].
 *
 * This implementation assumes that the [SystemDecorationsSubcomponent] is a
 * [ReferenceSystemDecorationsSubcomponent], therefore it should only be included in a Dagger Module
 * that includes the [ReferenceSystemDecorationsSubcomponent].
 */
@PerDisplaySingleton
class ReferenceSystemDecorationsSubcomponentRepositoryImpl
@Inject
constructor(@DisplayAware private val defaultRepository: SystemDecorationsSubcomponentRepository) :
    ReferenceSystemDecorationsSubcomponentRepository {

    override val systemDecorationsComponent: ReferenceSystemDecorationsSubcomponent?
        get() =
            defaultRepository.systemDecorationsComponent as ReferenceSystemDecorationsSubcomponent?
}
