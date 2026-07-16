/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.stack.ui.viewmodel

import android.content.applicationContext
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.dump.dumpManager
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.media.controls.domain.pipeline.interactor.mediaCarouselInteractor
import com.android.systemui.media.remedia.ui.viewmodel.factory.mediaViewModelFactory
import com.android.systemui.notifications.stack.emptyshade.ui.composable.EmptyShadeContent
import com.android.systemui.notifications.stack.emptyshade.ui.viewmodel.EmptyShadeViewModel
import com.android.systemui.notifications.ui.notificationPlaceholderStateStorage
import com.android.systemui.notifications.ui.viewmodel.notificationScrimViewModel
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.shade.domain.interactor.shadeModeInteractor
import com.android.systemui.statusbar.domain.interactor.remoteInputInteractor
import com.android.systemui.statusbar.notification.domain.interactor.activeNotificationsInteractor
import com.android.systemui.statusbar.notification.emptyshade.ui.viewmodel.emptyShadeViewModelFactory
import com.android.systemui.statusbar.notification.stack.domain.interactor.headsUpNotificationInteractor
import com.android.systemui.statusbar.notification.stack.domain.interactor.notificationStackAppearanceInteractor
import com.android.systemui.wallpapers.domain.interactor.wallpaperFocalAreaInteractor

val Kosmos.notificationsPlaceholderViewModelFactory by Fixture {
    object : NotificationsPlaceholderViewModel.Factory {
        override fun create(contentKey: ContentKey): NotificationsPlaceholderViewModel {
            return NotificationsPlaceholderViewModel(
                contentKey = contentKey,
                placeholderStateStorage = notificationPlaceholderStateStorage,
                scrimViewModel = notificationScrimViewModel,
                interactor = notificationStackAppearanceInteractor,
                sceneInteractor = sceneInteractor,
                shadeInteractor = shadeInteractor,
                shadeModeInteractor = shadeModeInteractor,
                headsUpNotificationInteractor = headsUpNotificationInteractor,
                remoteInputInteractor = remoteInputInteractor,
                dumpManager = dumpManager,
                activeNotificationsInteractor = activeNotificationsInteractor,
                emptyShadeViewModelFactory = emptyShadeViewModelFactory,
                emptyShadeComposer = emptyShadeComposer,
                mediaCarouselInteractor = mediaCarouselInteractor,
                wallpaperFocalAreaInteractor = wallpaperFocalAreaInteractor,
                mediaViewModelFactory = mediaViewModelFactory,
                context = applicationContext,
            )
        }
    }
}

val Kosmos.emptyShadeComposer by Fixture {
    object : EmptyShadeContent {
        @Composable
        override fun Content(viewModelFactory: EmptyShadeViewModel.Factory, modifier: Modifier) {}
    }
}

val Kosmos.notificationsPlaceholderViewModel by Fixture {
    notificationsPlaceholderViewModelFactory.create(SceneKey("test"))
}
