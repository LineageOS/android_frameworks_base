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

package com.android.systemui.apps.data

import com.android.systemui.apps.data.repository.AppShortcutsRepository
import com.android.systemui.apps.data.repository.AppShortcutsRepositoryImpl
import com.android.systemui.apps.data.repository.UserVisibleAppsRepository
import com.android.systemui.apps.data.repository.UserVisibleAppsRepositoryImpl
import dagger.Binds
import dagger.Module

@Module
interface AppsDataModule {
    @Binds
    fun bindUserVisibleAppsRepository(
        impl: UserVisibleAppsRepositoryImpl
    ): UserVisibleAppsRepository

    @Binds fun bindAppShortcutsRepository(impl: AppShortcutsRepositoryImpl): AppShortcutsRepository
}
