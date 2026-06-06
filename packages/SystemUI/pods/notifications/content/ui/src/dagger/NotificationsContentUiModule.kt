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

package com.android.systemui.notifications.content.ui

import com.android.internal.widget.ImageResolver
import com.android.systemui.notifications.content.ui.composable.NotificationContent
import com.android.systemui.notifications.content.ui.composable.NotificationContentImpl
import com.android.systemui.notifications.content.ui.viewmodel.NotificationContentViewModel
import com.android.systemui.notifications.content.ui.viewmodel.NotificationContentViewModelImpl
import com.android.systemui.notifications.content.ui.viewmodel.SimpleImageResolver
import dagger.Binds
import dagger.Module

@Module
interface NotificationsContentUiModule {
    @Binds public fun bindNotificationContent(impl: NotificationContentImpl): NotificationContent

    @Binds
    public fun bindNotificationContentViewModelFactory(
        impl: NotificationContentViewModelImpl.Factory
    ): NotificationContentViewModel.Factory

    // TODO: b/431222735 - Use [NotificationInlineImageResolver] instead.
    @Binds public fun bindImageResolver(impl: SimpleImageResolver): ImageResolver
}
