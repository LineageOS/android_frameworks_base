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

package com.android.systemui.cursorposition

import com.android.app.displaylib.PerDisplayInstanceRepositoryImpl
import com.android.app.displaylib.PerDisplayRepository
import com.android.systemui.cursorposition.data.repository.MultiDisplayCursorPositionRepository
import com.android.systemui.cursorposition.data.repository.MultiDisplayCursorPositionRepositoryImpl
import com.android.systemui.cursorposition.data.repository.SingleDisplayCursorPositionRepository
import com.android.systemui.cursorposition.data.repository.SingleDisplayCursorPositionRepositoryFactory
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import dagger.Binds
import dagger.Module
import dagger.Provides
import kotlinx.coroutines.CoroutineScope

@Module
abstract class CursorPositionModule {
    @Binds
    abstract fun bindMultiDisplayCursorPositionRepository(
        impl: MultiDisplayCursorPositionRepositoryImpl
    ): MultiDisplayCursorPositionRepository

    companion object {
        @SysUISingleton
        @Provides
        fun provideCursorPositionRepository(
            repositoryFactory:
                PerDisplayInstanceRepositoryImpl.Factory<SingleDisplayCursorPositionRepository>,
            instanceProvider: SingleDisplayCursorPositionRepositoryFactory,
            @Background bgApplicationScope: CoroutineScope,
        ): PerDisplayRepository<SingleDisplayCursorPositionRepository> {
            val debugName = "CursorPositionRepositoryPerDisplayRepo"
            return repositoryFactory.create(
                debugName = debugName,
                instanceProvider = instanceProvider,
                coroutineScope = bgApplicationScope,
            )
        }
    }
}
