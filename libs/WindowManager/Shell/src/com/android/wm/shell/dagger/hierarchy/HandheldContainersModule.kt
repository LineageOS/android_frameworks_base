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
package com.android.wm.shell.dagger.hierarchy

import android.annotation.UiContext
import android.content.Context
import com.android.wm.shell.dagger.DynamicOverride
import com.android.wm.shell.dagger.WMShellConcurrencyModule
import com.android.wm.shell.dagger.WMShellCoroutinesModule
import com.android.wm.shell.dagger.WMSingleton
import com.android.wm.shell.hierarchy.ContainerHierarchy
import com.android.wm.shell.hierarchy.modes.FormFactorCapabilities
import com.android.wm.shell.hierarchy.modes.handheld.HandheldCapabilities
import com.android.wm.shell.hierarchy.updates.HierarchyUpdateRequester
import com.android.wm.shell.hierarchy.updates.HierarchyUpdater
import com.android.wm.shell.sysui.ShellInit
import dagger.Module
import dagger.Provides

/** Provides basic dependencies from {@link com.android.wm.shell.hierarchy} for handheld devices. */
@Module(
    includes =
        [
            WMShellConcurrencyModule::class,
            WMShellCoroutinesModule::class,
            ContainerHierarchyModule::class,
        ]
)
class HandheldContainersModule {

    // This provides the override FormFactorCapabilities in ContainerHierarchyModule
    @WMSingleton
    @Provides
    @DynamicOverride
    fun provideOverrideFormFactorCapabilities(
        @UiContext context: Context,
        hierarchy: ContainerHierarchy,
        hierarchyUpdateRequester: HierarchyUpdateRequester,
        hierarchyUpdater: HierarchyUpdater,
        shellInit: ShellInit,
    ): FormFactorCapabilities {

        return HandheldCapabilities(
            context,
            hierarchy,
            hierarchyUpdateRequester,
            hierarchyUpdater,
            shellInit,
        )
    }
}
