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

package com.android.dataleakprevention

import android.util.Log
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Injection Module that provides access to objects bound to the [DataLeakPreventionApplication].
 *
 * These can be injected across the application, including the helper service, background workers,
 * and spawned activities.
 *
 * Note: Jobs that are launched in the [CoroutineScope] provided with [ApplicationBackground] by
 * this module will continue to run until the Application's process is stopped.
 */
@Module
@InstallIn(SingletonComponent::class)
object ApplicationModule {

    const val TAG: String = "ApplicationModule"

    /** Background dispatcher for IO-bound work. */
    @Provides @Background fun provideBackgroundDispatcher(): CoroutineDispatcher = Dispatchers.IO

    /** Main dispatcher for the main execution environment. */
    @Provides @Main fun provideMainDispatcher(): CoroutineDispatcher = Dispatchers.Main.immediate

    /**
     * Provider for the application-wide [CoroutineScope]. This scope is shared across the entire
     * application process, including services and activities.
     */
    @Provides
    @Singleton
    @ApplicationBackground
    fun provideApplicationBackgroundScope(
        @Background dispatcher: CoroutineDispatcher
    ): CoroutineScope {
        Log.d(TAG, "Initializing ApplicationBackgroundScope")
        return CoroutineScope(SupervisorJob() + dispatcher)
    }
}
