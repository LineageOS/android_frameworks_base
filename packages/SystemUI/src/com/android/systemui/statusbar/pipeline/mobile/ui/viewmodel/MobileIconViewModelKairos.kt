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

package com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel

import android.content.Context
import com.android.settingslib.R as settingsLibR
import com.android.systemui.activated
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.Text
import com.android.systemui.kairos.State as KairosState
import com.android.systemui.kairos.State
import com.android.systemui.kairos.combine
import com.android.systemui.kairos.flatMap
import com.android.systemui.kairos.map
import com.android.systemui.kairos.stateOf
import com.android.systemui.kairos.util.nameTag
import com.android.systemui.log.table.logDiffsForTable
import com.android.systemui.res.R
import com.android.systemui.statusbar.connectivity.ui.MobileContextProvider
import com.android.systemui.statusbar.core.NewStatusBarIcons
import com.android.systemui.statusbar.pipeline.airplane.domain.interactor.AirplaneModeInteractor
import com.android.systemui.statusbar.pipeline.mobile.NewSatelliteIcon
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MobileIconInteractorKairos
import com.android.systemui.statusbar.pipeline.mobile.domain.model.SignalIconModel
import com.android.systemui.statusbar.pipeline.mobile.ui.model.MobileContentDescription
import com.android.systemui.statusbar.pipeline.mobile.ui.model.MobileContentDescriptionComponents
import com.android.systemui.statusbar.pipeline.mobile.ui.model.NetworkType
import com.android.systemui.statusbar.pipeline.shared.ConnectivityConstants
import com.android.systemui.statusbar.pipeline.shared.data.model.DataActivityModel
import com.android.systemui.statusbar.systemstatusicons.SystemStatusIconsInCompose
import com.android.systemui.util.lifecycle.kairos.BaseKairosActivatableWithBuilder

/** Common interface for all of the location-based mobile icon view models. */
interface MobileIconViewModelKairosCommon {
    val subscriptionId: Int
    val iconInteractor: MobileIconInteractorKairos
    /** True if this view should be visible at all. */
    val isVisible: KairosState<Boolean>
    val icon: KairosState<SignalIconModel>
    val contentDescriptionComponents: KairosState<MobileContentDescriptionComponents?>
    val contentDescription: KairosState<MobileContentDescription?>
    val roaming: KairosState<Boolean>
    /** [Context] to use for loading [networkTypeIcon] with mcc-mnc tuple overlays */
    val mobileContext: Context
    /** The RAT icon (LTE, 3G, 5G, etc) to be displayed. Null if we shouldn't show anything */
    val networkTypeIcon: KairosState<NetworkType?>
    /** The slice attribution. Drawn as a background layer */
    val networkTypeBackground: KairosState<Icon.Resource?>
    val activityInVisible: KairosState<Boolean>
    val activityOutVisible: KairosState<Boolean>
    val activityContainerVisible: KairosState<Boolean>
}

/**
 * View model for the state of a single mobile icon. Each [MobileIconViewModelKairos] will keep
 * watch over a single line of service via [MobileIconInteractorKairos] and update the UI based on
 * that subscription's information.
 *
 * There will be exactly one [MobileIconViewModelKairos] per filtered subscription offered from
 * [MobileIconsInteractorKairos.filteredSubscriptions][com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MobileIconsInteractorKairos.filteredSubscriptions].
 */
class MobileIconViewModelKairos(
    override val subscriptionId: Int,
    override val iconInteractor: MobileIconInteractorKairos,
    private val airplaneModeInteractor: AirplaneModeInteractor,
    private val mobileContextProvider: MobileContextProvider,
    private val applicationContext: Context,
    private val constants: ConnectivityConstants,
) :
    MobileIconViewModelKairosCommon,
    BaseKairosActivatableWithBuilder({ "MobileIconViewModelKairos(subId=$subscriptionId)" }) {

    private val contextProvider = lazy {
        mobileContextProvider.getMobileContextForSub(subscriptionId, applicationContext)
    }

    private val isAirplaneMode: State<Boolean> = builder.buildState {
        airplaneModeInteractor.isAirplaneMode.toState(
            nameTag("MobileIconViewModelKairos.isAirplaneMode")
        )
    }

    private val satelliteProvider by lazy {
        CarrierBasedSatelliteViewModelKairosImpl(
            subscriptionId,
            contextProvider,
            iconInteractor,
            isAirplaneMode,
        )
    }

    /**
     * Similar to repository switching, this allows us to split up the logic of satellite/cellular
     * states, since they are different by nature
     */
    private val vmProvider: KairosState<MobileIconViewModelKairosCommon> = builder.buildState {
        iconInteractor.isNonTerrestrial.mapLatestBuild(
            nameTag("MobileIconViewModelKairos.vmProvider")
        ) { nonTerrestrial ->
            if (nonTerrestrial) {
                satelliteProvider
            } else {
                activated {
                    CellularIconViewModelKairos(
                        subscriptionId,
                        contextProvider,
                        iconInteractor,
                        airplaneModeInteractor,
                        constants,
                    )
                }
            }
        }
    }

    override val isVisible: KairosState<Boolean> = vmProvider.flatMap { it.isVisible }

    override val icon: KairosState<SignalIconModel> = vmProvider.flatMap { it.icon }

    override val contentDescriptionComponents: KairosState<MobileContentDescriptionComponents?> =
        vmProvider.flatMap {
            it.contentDescriptionComponents
        }

    override val contentDescription: KairosState<MobileContentDescription?> = vmProvider.flatMap {
        it.contentDescription
    }

    override val roaming: KairosState<Boolean> = vmProvider.flatMap { it.roaming }

    override val mobileContext: Context by contextProvider

    override val networkTypeIcon: KairosState<NetworkType?> = vmProvider.flatMap {
        it.networkTypeIcon
    }

    override val networkTypeBackground: KairosState<Icon.Resource?> = vmProvider.flatMap {
        it.networkTypeBackground
    }

    override val activityInVisible: KairosState<Boolean> = vmProvider.flatMap {
        it.activityInVisible
    }

    override val activityOutVisible: KairosState<Boolean> = vmProvider.flatMap {
        it.activityOutVisible
    }

    override val activityContainerVisible: KairosState<Boolean> = vmProvider.flatMap {
        it.activityContainerVisible
    }
}

/** Representation of this network when it is non-terrestrial (e.g., satellite) */
private class CarrierBasedSatelliteViewModelKairosImpl(
    override val subscriptionId: Int,
    contextProvider: Lazy<Context>,
    override val iconInteractor: MobileIconInteractorKairos,
    isAirplaneMode: KairosState<Boolean>,
) : MobileIconViewModelKairosCommon {
    override val isVisible: KairosState<Boolean> = isAirplaneMode.map { !it }
    override val icon: KairosState<SignalIconModel>
        get() = iconInteractor.signalLevelIcon

    override val contentDescriptionComponents:
        KairosState<MobileContentDescriptionComponents.CarrierBasedSatellite?> =
        if (NewSatelliteIcon.isEnabled) {
            icon.map { iconModel ->
                if (iconModel is SignalIconModel.CellularTypeIconModel.SatelliteV2) {
                    val reportedLevel =
                        if (iconModel.numberOfLevels == 6) {
                            iconModel.level - 1
                        } else {
                            iconModel.level
                        }
                    val resId =
                        when (reportedLevel) {
                            0 -> R.string.accessibility_status_bar_satellite_no_connection
                            1,
                            2 -> R.string.accessibility_status_bar_satellite_poor_connection
                            3,
                            4 -> R.string.accessibility_status_bar_satellite_good_connection
                            else -> R.string.accessibility_status_bar_satellite_no_connection
                        }
                    MobileContentDescriptionComponents.CarrierBasedSatellite(
                        descriptionResId = resId
                    )
                } else {
                    null
                }
            }
        } else {
            stateOf(null)
        }

    override val contentDescription: KairosState<MobileContentDescription?> =
        contentDescriptionComponents.map {
            if (it != null) {
                MobileContentDescription.SatelliteContentDescription(it.descriptionResId)
            } else {
                null
            }
        }

    override val mobileContext: Context by contextProvider

    override val networkTypeIcon: KairosState<NetworkType?> =
        stateOf(
            if (NewSatelliteIcon.isEnabled) {
                if (SystemStatusIconsInCompose.isEnabled) {
                    NetworkType.Text(
                        text = Text.Resource(com.android.internal.R.string.satellite_indicator),
                        contentDescription =
                            ContentDescription.Resource(
                                R.string.accessibility_status_bar_satellite_symbol
                            ),
                    )
                } else {
                    NetworkType.Drawable(
                        wrapped =
                            Icon.Resource(
                                settingsLibR.drawable.ic_sat_mobiledata,
                                ContentDescription.Resource(
                                    R.string.accessibility_status_bar_satellite_symbol
                                ),
                            )
                    )
                }
            } else {
                null
            }
        )

    /** These fields are not used for satellite icons currently */
    override val roaming: KairosState<Boolean> = stateOf(false)
    override val networkTypeBackground: KairosState<Icon.Resource?> = stateOf(null)
    override val activityInVisible: KairosState<Boolean> = stateOf(false)
    override val activityOutVisible: KairosState<Boolean> = stateOf(false)
    override val activityContainerVisible: KairosState<Boolean> = stateOf(false)
}

/** Terrestrial (cellular) icon. */
private class CellularIconViewModelKairos(
    override val subscriptionId: Int,
    contextProvider: Lazy<Context>,
    override val iconInteractor: MobileIconInteractorKairos,
    airplaneModeInteractor: AirplaneModeInteractor,
    constants: ConnectivityConstants,
) :
    MobileIconViewModelKairosCommon,
    BaseKairosActivatableWithBuilder({ "CellularIconViewModelKairos(subId=$subscriptionId)" }) {

    override val isVisible: KairosState<Boolean> =
        if (!constants.hasDataCapabilities) {
            stateOf(false)
        } else {
            builder.buildState {
                combine(
                        airplaneModeInteractor.isAirplaneMode.toState(
                            nameTag {
                                "CellularIconViewModelKairos(subId=$subscriptionId).isAirplaneMode"
                            }
                        ),
                        iconInteractor.isAllowedDuringAirplaneMode,
                        iconInteractor.isForceHidden,
                    ) { isAirplaneMode, isAllowedDuringAirplaneMode, isForceHidden ->
                        if (isForceHidden) {
                            false
                        } else if (isAirplaneMode) {
                            isAllowedDuringAirplaneMode
                        } else {
                            true
                        }
                    }
                    .also {
                        logDiffsForTable(
                            name =
                                nameTag {
                                    "CellularIconViewModelKairos(subId=$subscriptionId).filteredSubscriptions"
                                },
                            it,
                            iconInteractor.tableLogBuffer,
                            columnName = "visible",
                        )
                    }
            }
        }

    override val icon: KairosState<SignalIconModel>
        get() = iconInteractor.signalLevelIcon

    private val showNetworkTypeIcon: KairosState<Boolean> =
        combine(
                iconInteractor.isDataConnected,
                iconInteractor.isDataEnabled,
                iconInteractor.alwaysShowDataRatIcon,
                iconInteractor.mobileIsDefault,
                iconInteractor.carrierNetworkChangeActive,
            ) { dataConnected, dataEnabled, alwaysShow, mobileIsDefault, carrierNetworkChange ->
                alwaysShow ||
                    (!carrierNetworkChange && (dataEnabled && dataConnected && mobileIsDefault))
            }
            .also {
                builder.onActivated {
                    logDiffsForTable(
                        name =
                            nameTag(
                                "CellularIconViewModelKairos(subId=$subscriptionId)" +
                                    ".showNetworkTypeIcon"
                            ),
                        it,
                        iconInteractor.tableLogBuffer,
                        columnName = "showNetworkTypeIcon",
                    )
                }
            }

    override val contentDescriptionComponents:
        KairosState<MobileContentDescriptionComponents.Cellular?> =
        combine(
            iconInteractor.signalLevelIcon,
            iconInteractor.networkName,
            iconInteractor.networkTypeIconGroup,
            showNetworkTypeIcon,
            iconInteractor.isSingleCarrier,
            iconInteractor.isRoaming,
        ) { icon, nameModel, networkTypeIconGroup, showNetworkType, isSingleCarrier, isRoaming ->
            when (icon) {
                is SignalIconModel.CellularTypeIconModel.Cellular -> {
                    val networkTypeRes =
                        if (showNetworkType && networkTypeIconGroup.contentDescription != 0) {
                            networkTypeIconGroup.contentDescription
                        } else {
                            null
                        }

                    MobileContentDescriptionComponents.Cellular(
                        carrierName = nameModel.name,
                        isSingleCarrier = isSingleCarrier,
                        networkTypeRes = networkTypeRes,
                        signalLevelRes = icon.levelDescriptionRes(),
                        roamingRes = if (isRoaming) R.string.data_connection_roaming else null,
                    )
                }
                else -> null
            }
        }

    override val contentDescription: KairosState<MobileContentDescription?> =
        contentDescriptionComponents.map { components ->
            components?.toMobileContentDescription()
        }

    private fun SignalIconModel.CellularTypeIconModel.Cellular.levelDescriptionRes() =
        when (level) {
            0 -> R.string.accessibility_no_signal
            1 -> R.string.accessibility_one_bar
            2 -> R.string.accessibility_two_bars
            3 -> R.string.accessibility_three_bars
            4 -> {
                if (numberOfLevels == 6) {
                    R.string.accessibility_four_bars
                } else {
                    R.string.accessibility_signal_full
                }
            }
            5 -> {
                if (numberOfLevels == 6) {
                    R.string.accessibility_signal_full
                } else {
                    R.string.accessibility_no_signal
                }
            }
            else -> R.string.accessibility_no_signal
        }

    override val mobileContext: Context by contextProvider

    override val networkTypeIcon: KairosState<NetworkType.Drawable?> =
        combine(iconInteractor.networkTypeIconGroup, showNetworkTypeIcon) {
            networkTypeIconGroup,
            shouldShow ->
            val desc =
                if (networkTypeIconGroup.contentDescription != 0) {
                    ContentDescription.Resource(networkTypeIconGroup.contentDescription)
                } else {
                    null
                }
            val icon =
                if (networkTypeIconGroup.iconId != 0) {
                    NetworkType.Drawable(Icon.Resource(networkTypeIconGroup.iconId, desc))
                } else {
                    null
                }
            when {
                !shouldShow -> null
                else -> icon
            }
        }

    override val networkTypeBackground: KairosState<Icon.Resource?> =
        iconInteractor.showSliceAttribution.map {
            when {
                it && NewStatusBarIcons.isEnabled ->
                    Icon.Resource(R.drawable.mobile_network_type_background_updated, null)
                it -> Icon.Resource(R.drawable.mobile_network_type_background, null)
                else -> null
            }
        }

    override val roaming: KairosState<Boolean> =
        iconInteractor.isRoaming.also {
            builder.onActivated {
                logDiffsForTable(
                    name = nameTag { "CellularIconViewModelKairos(subId=$subscriptionId).roaming" },
                    it,
                    iconInteractor.tableLogBuffer,
                    columnName = "roaming",
                )
            }
        }

    private val activity: KairosState<DataActivityModel?> =
        if (!constants.shouldShowActivityConfig) {
            stateOf(null)
        } else {
            iconInteractor.activity
        }

    override val activityInVisible: KairosState<Boolean> = activity.map {
        it?.hasActivityIn ?: false
    }

    override val activityOutVisible: KairosState<Boolean> = activity.map {
        it?.hasActivityOut ?: false
    }

    override val activityContainerVisible: KairosState<Boolean> =
        if (SystemStatusIconsInCompose.isEnabled) {
            stateOf(constants.shouldShowActivityConfig)
        } else {
            activity.map { it != null && (it.hasActivityIn || it.hasActivityOut) }
        }
}
