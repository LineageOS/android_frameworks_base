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

package com.android.systemui.notifications.intelligence.rules.domain

import com.android.systemui.CoreStartable
import com.android.systemui.notifications.intelligence.rules.domain.interactor.ContactsInteractor
import com.android.systemui.notifications.intelligence.rules.domain.interactor.ContactsInteractorImpl
import com.android.systemui.notifications.intelligence.rules.domain.interactor.ConversationPartnersInteractor
import com.android.systemui.notifications.intelligence.rules.domain.interactor.ConversationPartnersInteractorImpl
import com.android.systemui.notifications.intelligence.rules.domain.interactor.InstalledAppsInteractor
import com.android.systemui.notifications.intelligence.rules.domain.interactor.InstalledAppsInteractorImpl
import com.android.systemui.notifications.intelligence.rules.domain.interactor.NotificationRulesInteractor
import com.android.systemui.notifications.intelligence.rules.domain.interactor.NotificationRulesInteractorImpl
import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap

@Module
interface NotificationRulesDomainModule {
    @Binds public fun bindContactsInteractor(impl: ContactsInteractorImpl): ContactsInteractor

    @Binds
    fun bindConversationPartnersInteractor(
        impl: ConversationPartnersInteractorImpl
    ): ConversationPartnersInteractor

    @Binds
    public fun bindInstalledAppsInteractor(
        impl: InstalledAppsInteractorImpl
    ): InstalledAppsInteractor

    @Binds
    public fun bindRulesInteractor(
        impl: NotificationRulesInteractorImpl
    ): NotificationRulesInteractor

    @Binds
    @IntoMap
    @ClassKey(NotificationRulesInteractorImpl::class)
    public fun bindInteractorAsCoreStartable(impl: NotificationRulesInteractorImpl): CoreStartable
}
