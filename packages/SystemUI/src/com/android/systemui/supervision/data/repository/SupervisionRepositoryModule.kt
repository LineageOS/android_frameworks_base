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

package com.android.systemui.supervision.data.repository

import com.android.systemui.CoreStartable
import com.android.systemui.supervision.domain.startable.SupervisionStartable
import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap

@Module
interface SupervisionRepositoryModule {
    @Binds fun bindRepository(impl: SupervisionRepositoryImpl): SupervisionRepository

    @Binds
    @IntoMap
    @ClassKey(SupervisionStartable::class)
    fun bindSupervisionStartable(startable: SupervisionStartable): CoreStartable
}
