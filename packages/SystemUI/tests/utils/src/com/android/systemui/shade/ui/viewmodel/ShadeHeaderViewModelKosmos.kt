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

package com.android.systemui.shade.ui.viewmodel

import com.android.systemui.agenticon.ui.composable.agentIconComposer
import com.android.systemui.agenticon.ui.viewmodel.iconSceneViewModelFactory
import com.android.systemui.battery.batteryMeterViewControllerFactory
import com.android.systemui.clock.domain.interactor.clockInteractor
import com.android.systemui.clock.ui.viewmodel.clockViewModelFactory
import com.android.systemui.desktop.domain.interactor.desktopInteractor
import com.android.systemui.kairos.kairos
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.plugins.activityStarter
import com.android.systemui.scene.domain.interactor.dualShadeEducationInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.shade.domain.interactor.privacyChipInteractor
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.shade.domain.interactor.shadeModeInteractor
import com.android.systemui.statusbar.phone.domain.interactor.shadeDarkIconInteractor
import com.android.systemui.statusbar.phone.ui.StatusBarIconController
import com.android.systemui.statusbar.pipeline.battery.ui.viewmodel.batteryViewModelAlwaysShowPercentFactory
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.fakeCarrierTextInteractor
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.mobileIconsInteractor
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.mobileIconsViewModel
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.mobileIconsViewModelKairos
import com.android.systemui.statusbar.systemstatusicons.domain.interactor.collapsedShadeHeaderStatusIconBlocklistInteractor
import com.android.systemui.statusbar.systemstatusicons.domain.interactor.emptySystemStatusIconBlocklistInteractor
import com.android.systemui.statusbar.systemstatusicons.domain.interactor.expandedShadeHeaderStatusIconBlocklistInteractor
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.systemStatusIconsViewModelFactory
import com.android.systemui.statusbar.ui.systemBarUtilsState
import org.mockito.kotlin.mock

val Kosmos.shadeHeaderViewModelFactory: ShadeHeaderViewModel.Factory by
    Kosmos.Fixture {
        object : ShadeHeaderViewModel.Factory {
            override fun create(ignoreTestHarness: Boolean): ShadeHeaderViewModel {
                return ShadeHeaderViewModel(
                    activityStarter = activityStarter,
                    sceneInteractor = sceneInteractor,
                    shadeInteractor = shadeInteractor,
                    carrierTextInteractor = fakeCarrierTextInteractor,
                    shadeModeInteractor = shadeModeInteractor,
                    shadeDarkIconInteractor = shadeDarkIconInteractor,
                    mobileIconsInteractor = mobileIconsInteractor,
                    mobileIconsViewModel = { mobileIconsViewModel },
                    privacyChipInteractor = privacyChipInteractor,
                    clockInteractor = clockInteractor,
                    clockViewModelFactory = clockViewModelFactory,
                    batteryMeterViewControllerFactory = batteryMeterViewControllerFactory,
                    statusBarIconController = mock<StatusBarIconController>(),
                    batteryViewModelFactory = batteryViewModelAlwaysShowPercentFactory,
                    kairosNetwork = kairos,
                    mobileIconsViewModelKairos = { mobileIconsViewModelKairos },
                    dualShadeEducationInteractor = dualShadeEducationInteractor,
                    desktopInteractor = desktopInteractor,
                    agentIconComposer = agentIconComposer,
                    agentIconSceneViewModelFactory = iconSceneViewModelFactory,
                    systemStatusIconsViewModelFactory = systemStatusIconsViewModelFactory,
                    systemBarUtilsState = systemBarUtilsState,
                    collapsedShadeHeaderStatusIconBlocklistInteractor =
                        collapsedShadeHeaderStatusIconBlocklistInteractor,
                    expandedShadeHeaderStatusIconBlocklistInteractor =
                        expandedShadeHeaderStatusIconBlocklistInteractor,
                    emptySystemStatusIconBlocklistInteractor =
                        emptySystemStatusIconBlocklistInteractor,
                    backgroundDispatcher = testDispatcher,
                    ignoreTestHarness = true,
                )
            }
        }
    }
