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

package com.android.systemui.shade.ui.viewmodel

import android.content.res.mainResources
import com.android.systemui.clock.domain.interactor.clockInteractor
import com.android.systemui.desktop.domain.interactor.desktopInteractor
import com.android.systemui.keyguard.ui.transitions.blurConfig
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.media.controls.domain.pipeline.interactor.mediaCarouselInteractor
import com.android.systemui.media.remedia.ui.viewmodel.factory.mediaViewModelFactory
import com.android.systemui.notifications.ui.viewmodel.NotificationsShadeOverlayContentViewModel
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.shade.domain.interactor.shadeModeInteractor
import com.android.systemui.shade.domain.interactor.shadeStatusBarComponentsInteractor
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.notificationsPlaceholderViewModelFactory
import com.android.systemui.statusbar.ui.systemBarUtilsState
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.android.systemui.window.domain.interactor.windowRootViewBlurInteractor

val Kosmos.notificationsShadeOverlayContentViewModelFactory:
    NotificationsShadeOverlayContentViewModel.Factory by Fixture {
    object : NotificationsShadeOverlayContentViewModel.Factory {
        override fun create(): NotificationsShadeOverlayContentViewModel {
            return NotificationsShadeOverlayContentViewModel(
                mainDispatcher = testDispatcher,
                shadeHeaderViewModelFactory = shadeHeaderViewModelFactory,
                notificationsPlaceholderViewModelFactory = notificationsPlaceholderViewModelFactory,
                resources = mainResources,
                systemBarUtilsState = systemBarUtilsState,
                sceneInteractor = sceneInteractor,
                shadeInteractor = shadeInteractor,
                shadeModeInteractor = shadeModeInteractor,
                mediaCarouselInteractor = mediaCarouselInteractor,
                clockInteractor = clockInteractor,
                blurConfig = blurConfig,
                windowRootViewBlurInteractor = windowRootViewBlurInteractor,
                desktopInteractor = desktopInteractor,
                mediaViewModelFactory = mediaViewModelFactory,
                shadeStatusBarComponentsInteractor = shadeStatusBarComponentsInteractor,
                selectedUserInteractor = selectedUserInteractor,
            )
        }
    }
}
