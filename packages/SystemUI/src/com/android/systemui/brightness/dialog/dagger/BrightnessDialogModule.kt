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

package com.android.systemui.brightness.dialog.dagger

import com.android.systemui.CoreStartable
import com.android.systemui.brightness.dialog.BrightnessDialogUiStartable
import com.android.systemui.brightness.dialog.data.repository.BrightnessDialogVisibilityRepository
import com.android.systemui.brightness.dialog.data.repository.BrightnessDialogVisibilityRepositoryImpl
import com.android.systemui.brightness.dialog.domain.BrightnessDialogDomainStartable
import com.android.systemui.brightness.dialog.domain.interactor.BrightnessDialogVisibilityInteractor
import com.android.systemui.brightness.dialog.domain.interactor.BrightnessDialogVisibilityInteractorImpl
import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap

@Module
interface BrightnessDialogModule {
    @Binds
    fun bindBrightnessDialogVisibilityRepository(
        impl: BrightnessDialogVisibilityRepositoryImpl
    ): BrightnessDialogVisibilityRepository

    @Binds
    fun bindBrightnessDialogVisibilityInteractor(
        impl: BrightnessDialogVisibilityInteractorImpl
    ): BrightnessDialogVisibilityInteractor

    @Binds
    @IntoMap
    @ClassKey(BrightnessDialogDomainStartable::class)
    fun bindBrightnessDialogDomainStartable(impl: BrightnessDialogDomainStartable): CoreStartable

    @Binds
    @IntoMap
    @ClassKey(BrightnessDialogUiStartable::class)
    fun bindBrightnessDialogUiStartable(impl: BrightnessDialogUiStartable): CoreStartable
}
