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

package com.android.systemui.statusbar.notification.icon.ui.viewmodel

import android.content.res.mainResources
import com.android.systemui.dump.dumpManager
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.media.controls.domain.pipeline.interactor.mediaCarouselInteractor
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.statusbar.chips.ui.viewmodel.ongoingActivityChipsViewModel
import com.android.systemui.statusbar.notification.icon.domain.interactor.statusBarNotificationIconsInteractor
import com.android.systemui.statusbar.phone.domain.interactor.darkIconInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.homeStatusBarVisibilityInteractor

val Kosmos.notificationIconContainerStatusBarViewModel by Kosmos.Fixture {
    NotificationIconContainerStatusBarViewModel(
        bgContext = testDispatcher,
        darkIconInteractor = darkIconInteractor,
        ongoingActivityChipsViewModel = ongoingActivityChipsViewModel,
        mediaCarouselInteractor = mediaCarouselInteractor,
        homeStatusBarVisibilityInteractor = homeStatusBarVisibilityInteractor,
        dumpManager = dumpManager,
        iconsInteractor = statusBarNotificationIconsInteractor,
        keyguardInteractor = keyguardInteractor,
        resources = mainResources,
        shadeInteractor = shadeInteractor,
    )
}
