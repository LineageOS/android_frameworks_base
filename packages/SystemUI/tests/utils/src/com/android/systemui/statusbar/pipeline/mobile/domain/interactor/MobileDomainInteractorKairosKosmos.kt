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

package com.android.systemui.statusbar.pipeline.mobile.domain.interactor

import android.content.applicationContext
import com.android.settingslib.SignalIcon
import com.android.settingslib.mobile.TelephonyIcons
import com.android.systemui.flags.featureFlagsClassic
import com.android.systemui.kairos.ActivatedKairosFixture
import com.android.systemui.kairos.BuildScope
import com.android.systemui.kairos.Incremental
import com.android.systemui.kairos.State
import com.android.systemui.kairos.asIncremental
import com.android.systemui.kairos.buildSpec
import com.android.systemui.kairos.combine
import com.android.systemui.kairos.kairos
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.testScope
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.log.table.logcatTableLogBuffer
import com.android.systemui.statusbar.pipeline.mobile.data.model.NetworkNameModel
import com.android.systemui.statusbar.pipeline.mobile.data.model.SubscriptionModel
import com.android.systemui.statusbar.pipeline.mobile.data.repository.mobileConnectionsRepositoryKairos
import com.android.systemui.statusbar.pipeline.mobile.domain.model.NetworkTypeIconModel
import com.android.systemui.statusbar.pipeline.mobile.domain.model.SignalIconModel
import com.android.systemui.statusbar.pipeline.shared.data.model.DataActivityModel
import com.android.systemui.statusbar.pipeline.shared.data.repository.connectivityRepository
import com.android.systemui.statusbar.policy.data.repository.userSetupRepository
import com.android.systemui.util.carrierConfigTracker
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

var Kosmos.mobileIconsInteractorKairos: MobileIconsInteractorKairos by
    Kosmos.Fixture { mobileIconsInteractorKairosImpl }

val Kosmos.mobileIconsInteractorKairosImpl by ActivatedKairosFixture {
    MobileIconsInteractorKairosImpl(
        mobileConnectionsRepositoryKairos,
        carrierConfigTracker,
        logcatTableLogBuffer(this),
        connectivityRepository,
        userSetupRepository,
        applicationContext,
        featureFlagsClassic,
    )
}

val Kosmos.mobileIconsInteractorKairosWrapper: MobileIconsInteractorKairos by
    Kosmos.Fixture {
        lateinit var result: MobileIconsInteractorKairos
        testScope.backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            kairos.activateSpec {
                result =
                    wrappedMobileIconsInteractor(
                        mobileIconsInteractor,
                        logcatTableLogBuffer(kosmos = this@Fixture),
                    )
            }
        }
        runCurrent() // ensure the lateinit is set
        result
    }

/** Allows us to wrap a (likely fake) MobileIconsInteractor into a Kairos version. */
fun BuildScope.wrappedMobileIconsInteractor(
    interactor: MobileIconsInteractor,
    logBuffer: TableLogBuffer,
): MobileIconsInteractorKairos {
    val filteredSubscriptions = interactor.filteredSubscriptions.toState(emptyList())
    val icons = interactor.icons.toState()
    return InteractorWrapper(
        mobileIsDefault = interactor.mobileIsDefault.toState(),
        filteredSubscriptions = filteredSubscriptions,
        icons =
            combine(filteredSubscriptions, icons) { subs, icons ->
                    subs.zip(icons).associate { (subModel, icon) ->
                        subModel.subscriptionId to
                            buildSpec { wrappedMobileIconInteractor(icon, logBuffer) }
                    }
                }
                .asIncremental()
                .applyLatestSpecForKey(),
        isStackable = interactor.isStackable.toState(false),
        activeDataConnectionHasDataEnabled =
            interactor.activeDataConnectionHasDataEnabled.toState(),
        activeDataIconInteractor =
            interactor.activeDataIconInteractor.toState().mapLatestBuild {
                it?.let { wrappedMobileIconInteractor(it, logBuffer) }
            },
        defaultDataIconInteractor =
            interactor.defaultDataIconInteractor.toState().mapLatestBuild {
                it?.let { wrappedMobileIconInteractor(it, logBuffer) }
            },
        alwaysShowDataRatIcon = interactor.alwaysShowDataRatIcon.toState(),
        alwaysUseCdmaLevel = interactor.alwaysUseCdmaLevel.toState(),
        isSingleCarrier = interactor.isSingleCarrier.toState(),
        defaultMobileIconMapping = interactor.defaultMobileIconMapping.toState(),
        defaultMobileIconGroup = interactor.defaultMobileIconGroup.toState(),
        isDefaultConnectionFailed = interactor.isDefaultConnectionFailed.toState(),
        isUserSetUp = interactor.isUserSetUp.toState(),
        isForceHidden = interactor.isForceHidden.toState(false),
        isDeviceInEmergencyCallsOnlyMode =
            interactor.isDeviceInEmergencyCallsOnlyMode.toState(false),
    )
}

private fun BuildScope.wrappedMobileIconInteractor(
    interactor: MobileIconInteractor,
    tableLogBuffer: TableLogBuffer,
): MobileIconInteractorKairos {
    return object : MobileIconInteractorKairos {
        override val tableLogBuffer: TableLogBuffer = tableLogBuffer
        override val subscriptionId: Int
            get() = interactor.subscriptionId

        override val activity: State<DataActivityModel> =
            interactor.activity.toState(
                initialValue = DataActivityModel(hasActivityIn = false, hasActivityOut = false)
            )
        override val mobileIsDefault: State<Boolean> =
            interactor.mobileIsDefault.toState(initialValue = true)

        override val isDataConnected: State<Boolean> =
            interactor.isDataConnected.toState(initialValue = true)

        override val isInService: State<Boolean> =
            interactor.isInService.toState(initialValue = true)

        override val isEmergencyOnly: State<Boolean> =
            interactor.isEmergencyOnly.toState(initialValue = true)

        override val isDataEnabled: State<Boolean> =
            interactor.isDataEnabled.toState(initialValue = true)

        override val alwaysShowDataRatIcon: State<Boolean> =
            interactor.alwaysShowDataRatIcon.toState(initialValue = false)

        override val signalLevelIcon: State<SignalIconModel> =
            interactor.signalLevelIcon.toState(
                initialValue =
                    SignalIconModel.CellularTypeIconModel.Cellular(
                        level = 0,
                        numberOfLevels = 4,
                        showExclamationMark = false,
                        carrierNetworkChange = false,
                    )
            )

        override val networkTypeIconGroup: State<NetworkTypeIconModel> =
            interactor.networkTypeIconGroup.toState(
                initialValue = NetworkTypeIconModel.DefaultIcon(TelephonyIcons.THREE_G)
            )

        override val showSliceAttribution: State<Boolean> =
            interactor.showSliceAttribution.toState(initialValue = false)

        override val isNonTerrestrial: State<Boolean> =
            interactor.isNonTerrestrial.toState(initialValue = false)

        override val networkName: State<NetworkNameModel> =
            interactor.networkName.toState(
                initialValue = NetworkNameModel.IntentDerived("demo mode")
            )

        override val carrierName: State<String> =
            interactor.carrierName.toState(initialValue = "demo mode")

        override val isSingleCarrier: State<Boolean> =
            interactor.isSingleCarrier.toState(initialValue = true)

        override val isRoaming: State<Boolean> = interactor.isRoaming.toState(initialValue = false)

        override val isForceHidden: State<Boolean> =
            interactor.isForceHidden.toState(initialValue = false)

        override val isAllowedDuringAirplaneMode: State<Boolean> =
            interactor.isAllowedDuringAirplaneMode.toState(initialValue = false)

        override val carrierNetworkChangeActive: State<Boolean> =
            interactor.carrierNetworkChangeActive.toState(initialValue = false)
    }
}

private class InteractorWrapper(
    override val mobileIsDefault: State<Boolean>,
    override val filteredSubscriptions: State<List<SubscriptionModel>>,
    override val icons: Incremental<Int, MobileIconInteractorKairos>,
    override val isStackable: State<Boolean>,
    override val activeDataConnectionHasDataEnabled: State<Boolean>,
    override val activeDataIconInteractor: State<MobileIconInteractorKairos?>,
    override val defaultDataIconInteractor: State<MobileIconInteractorKairos?>,
    override val alwaysShowDataRatIcon: State<Boolean>,
    override val alwaysUseCdmaLevel: State<Boolean>,
    override val isSingleCarrier: State<Boolean>,
    override val defaultMobileIconMapping: State<Map<String, SignalIcon.MobileIconGroup>>,
    override val defaultMobileIconGroup: State<SignalIcon.MobileIconGroup>,
    override val isDefaultConnectionFailed: State<Boolean>,
    override val isUserSetUp: State<Boolean>,
    override val isForceHidden: State<Boolean>,
    override val isDeviceInEmergencyCallsOnlyMode: State<Boolean>,
) : MobileIconsInteractorKairos
