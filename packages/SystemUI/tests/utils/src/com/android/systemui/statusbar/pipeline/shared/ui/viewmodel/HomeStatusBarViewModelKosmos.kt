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

package com.android.systemui.statusbar.pipeline.shared.ui.viewmodel

import android.content.res.mainResources
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.ui.viewmodel.agentIconSuppressionViewModel
import com.android.systemui.clock.domain.interactor.clockInteractor
import com.android.systemui.desktop.domain.interactor.desktopInteractor
import com.android.systemui.display.data.repository.testDisplayId
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardTransitionInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.launcherProxyService
import com.android.systemui.log.logBufferFactory
import com.android.systemui.log.table.tableLogBufferFactory
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.shade.display.domain.interactor.shadeExpansionTargetDisplayInteractor
import com.android.systemui.shade.domain.interactor.displayAwareShadeElementToggleInteractor
import com.android.systemui.shade.domain.interactor.notificationElement
import com.android.systemui.shade.domain.interactor.qsElement
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.shared.notifications.domain.interactor.notificationSettingsInteractor
import com.android.systemui.statusbar.chips.sharetoapp.ui.viewmodel.shareToAppChipViewModel
import com.android.systemui.statusbar.chips.ui.viewmodel.ongoingActivityChipsViewModel
import com.android.systemui.statusbar.chips.uievents.statusBarChipsUiEventLogger
import com.android.systemui.statusbar.domain.interactor.scrollToTopInteractor
import com.android.systemui.statusbar.events.domain.interactor.systemStatusEventAnimationInteractor
import com.android.systemui.statusbar.layout.fakeStatusBarContentInsetsProvider
import com.android.systemui.statusbar.layout.ui.viewmodel.appHandlesViewModelFactory
import com.android.systemui.statusbar.layout.ui.viewmodel.statusBarBoundsViewModelFactory
import com.android.systemui.statusbar.layout.ui.viewmodel.statusBarContentInsetsViewModel
import com.android.systemui.statusbar.notification.domain.interactor.activeNotificationsInteractor
import com.android.systemui.statusbar.notification.icon.domain.interactor.statusBarNotificationIconsInteractor
import com.android.systemui.statusbar.notification.stack.domain.interactor.headsUpNotificationInteractor
import com.android.systemui.statusbar.phone.domain.interactor.darkIconInteractor
import com.android.systemui.statusbar.phone.domain.interactor.lightsOutInteractor
import com.android.systemui.statusbar.pipeline.battery.ui.viewmodel.batteryViewModelBasedOnSettingFactory
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.homeStatusBarIconBlockListInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.homeStatusBarInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.homeStatusBarVisibilityInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.statusBarClockAutoHideInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.statusBarClockPositionInteractor
import com.android.systemui.statusbar.pipeline.shared.ui.binder.HomeStatusBarViewBinder
import com.android.systemui.statusbar.pipeline.shared.ui.binder.HomeStatusBarViewBinderImpl
import com.android.systemui.statusbar.policy.domain.interactor.deviceProvisioningInteractor
import com.android.systemui.statusbar.quickactions.ime.domain.interactor.imeIndicatorChipInteractor
import com.android.systemui.statusbar.quickactions.ui.viewmodel.quickActionChipsViewModelFactory
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.systemStatusIconsViewModelFactory
import com.android.systemui.sysUICutoutProvider
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.android.systemui.user.domain.interactor.userLogoutInteractor
import com.android.systemui.wmshell.shellInterface

var Kosmos.homeStatusBarViewBinder: HomeStatusBarViewBinder by Kosmos.Fixture {
    HomeStatusBarViewBinderImpl()
}

var Kosmos.homeStatusBarViewModel: HomeStatusBarViewModel by Kosmos.Fixture {
    homeStatusBarViewModelFactory.invoke(testDisplayId)
}

var Kosmos.defaultDisplayHomeStatusBarViewModelFactory:
    HomeStatusBarViewModel.HomeStatusBarViewModelFactory by Kosmos.Fixture {
    object : HomeStatusBarViewModel.HomeStatusBarViewModelFactory {
        override fun create(): HomeStatusBarViewModel {
            return homeStatusBarViewModelFactory.invoke(testDisplayId)
        }
    }
}

var Kosmos.homeStatusBarViewModelFactory: (Int) -> HomeStatusBarViewModel by Kosmos.Fixture {
    { displayId ->
        HomeStatusBarViewModelImpl(
            displayId,
            batteryViewModelBasedOnSettingFactory,
            systemStatusIconsViewModelFactory,
            statusBarBoundsViewModelFactory,
            appHandlesViewModelFactory,
            logBufferFactory,
            tableLogBufferFactory,
            mainResources,
            homeStatusBarInteractor,
            homeStatusBarIconBlockListInteractor,
            lightsOutInteractor,
            activeNotificationsInteractor,
            desktopInteractor,
            darkIconInteractor,
            keyguardTransitionInteractor,
            keyguardInteractor,
            statusBarNotificationIconsInteractor,
            homeStatusBarVisibilityInteractor,
            statusBarOperatorNameViewModel,
            sceneInteractor,
            shadeInteractor,
            shadeExpansionTargetDisplayInteractor,
            displayAwareShadeElementToggleInteractor,
            qsElement,
            notificationElement,
            imeIndicatorChipInteractor,
            shareToAppChipViewModel,
            ongoingActivityChipsViewModel,
            quickActionChipsViewModelFactory,
            systemStatusEventAnimationInteractor,
            statusBarContentInsetsViewModel,
            backgroundScope,
            testDispatcher,
            uiEventLogger = statusBarChipsUiEventLogger,
            deviceProvisioningInteractor = deviceProvisioningInteractor,
            userLogoutInteractor = userLogoutInteractor,
            selectedUserInteractor = selectedUserInteractor,
            scrollToTopInteractor = scrollToTopInteractor,
            shellInterface = shellInterface,
            launcherProxyService = launcherProxyService,
            notificationSettingsInteractor = notificationSettingsInteractor,
            agentIconInteractor = agentIconInteractor,
            agentIconSuppressionViewModel = agentIconSuppressionViewModel,
            headsUpNotificationInteractor = headsUpNotificationInteractor,
            clockPositionInteractor = statusBarClockPositionInteractor,
            statusBarContentInsetsProvider = fakeStatusBarContentInsetsProvider,
            sysUICutoutProvider = sysUICutoutProvider,
            clockInteractor = clockInteractor,
            clockAutoHideInteractor = statusBarClockAutoHideInteractor,
        )
    }
}
