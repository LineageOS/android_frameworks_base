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

package com.android.systemui.statusbar.chips

import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.LogBufferFactory
import com.android.systemui.statusbar.chips.domain.interactor.PrivacySensitiveChipInteractor
import com.android.systemui.statusbar.chips.domain.interactor.PrivacySensitiveChipInteractorImpl
import com.android.systemui.statusbar.chips.notification.NotificationChipsStartable
import com.android.systemui.statusbar.chips.notification.domain.interactor.StatusBarNotificationChipsInteractor
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipsRefiner
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import dagger.multibindings.Multibinds

@Module
abstract class StatusBarChipsModule {
    companion object {
        @Provides
        @SysUISingleton
        @StatusBarChipsLog
        fun provideChipsLogBuffer(factory: LogBufferFactory): LogBuffer {
            return factory.create("StatusBarChips", 200)
        }

        @Provides
        @SysUISingleton
        @IntoMap
        @ClassKey(StatusBarNotificationChipsInteractor::class)
        fun statusBarNotificationChipsInteractorAsCoreStartable(
            interactor: StatusBarNotificationChipsInteractor
        ): CoreStartable = interactor
    }

    /** Provides the base empty set for [OngoingActivityChipsRefiner]. */
    @Multibinds
    abstract fun provideOngoingActivityChipRefinerSet(): Set<OngoingActivityChipsRefiner>

    /** Starts NotificationChipsStartable. */
    @Binds
    @IntoMap
    @ClassKey(NotificationChipsStartable::class)
    abstract fun bindNotificationChipsStartable(
        startable: NotificationChipsStartable
    ): CoreStartable

    /** Binds the PrivacySensitiveChipInteractor. */
    @Binds
    abstract fun bindPrivacySensitiveChipInteractor(
        impl: PrivacySensitiveChipInteractorImpl
    ): PrivacySensitiveChipInteractor
}
