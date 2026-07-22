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

package com.android.systemui.keyguard.ui.lockscreen.elementproviders

import android.content.testableContext
import com.android.keyguard.dagger.KeyguardStatusBarViewComponent
import com.android.systemui.agenticon.ui.composable.agentIconComposer
import com.android.systemui.agenticon.ui.viewmodel.iconSceneViewModelFactory
import com.android.systemui.keyguard.ui.composable.elements.StatusBarElementProvider
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.shade.notificationPanelView
import com.android.systemui.statusbar.phone.KeyguardStatusBarViewController
import com.android.systemui.statusbar.pipeline.battery.ui.viewmodel.batteryViewModelShowWhenChargingOrSettingFactory
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.systemStatusIconsViewModelFactory
import com.android.systemui.statusbar.ui.viewmodel.keyguardStatusBarViewModelFactory
import org.mockito.kotlin.mock

val Kosmos.keyguardStatusBarViewComponentFactory by Fixture {
    KeyguardStatusBarViewComponent.Factory { _, _ -> keyguardStatusBarViewComponent }
}

val Kosmos.keyguardStatusBarViewComponent by Fixture {
    KeyguardStatusBarViewComponent { keyguardStatusBarViewController }
}

val Kosmos.keyguardStatusBarViewController by Fixture { mock<KeyguardStatusBarViewController>() }

val Kosmos.statusBarElementProvider by Fixture {
    StatusBarElementProvider(
        context = testableContext,
        componentFactory = keyguardStatusBarViewComponentFactory,
        notificationPanelView = { notificationPanelView },
        viewModelFactory = keyguardStatusBarViewModelFactory,
        systemStatusIconsViewModelFactory = systemStatusIconsViewModelFactory,
        batteryViewModelFactory = batteryViewModelShowWhenChargingOrSettingFactory,
        agentIconSceneViewModelFactory = iconSceneViewModelFactory,
        agentIconComposer = agentIconComposer,
    )
}
