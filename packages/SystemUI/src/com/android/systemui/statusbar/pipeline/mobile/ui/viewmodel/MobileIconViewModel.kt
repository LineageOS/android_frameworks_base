/*
 * Copyright (C) 2022 The Android Open Source Project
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
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.Text
import com.android.systemui.log.table.logDiffsForTable
import com.android.systemui.res.R
import com.android.systemui.statusbar.connectivity.ui.MobileContextProvider
import com.android.systemui.statusbar.core.NewStatusBarIcons
import com.android.systemui.statusbar.pipeline.airplane.domain.interactor.AirplaneModeInteractor
import com.android.systemui.statusbar.pipeline.mobile.NewSatelliteIcon
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MobileIconInteractor
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MobileIconsInteractor
import com.android.systemui.statusbar.pipeline.mobile.domain.model.SignalIconModel
import com.android.systemui.statusbar.pipeline.mobile.ui.model.MobileContentDescription
import com.android.systemui.statusbar.pipeline.mobile.ui.model.MobileContentDescriptionComponents
import com.android.systemui.statusbar.pipeline.mobile.ui.model.NetworkType
import com.android.systemui.statusbar.pipeline.shared.ConnectivityConstants
import com.android.systemui.statusbar.pipeline.shared.data.model.DataActivityModel
import com.android.systemui.statusbar.systemstatusicons.SystemStatusIconsInCompose
import com.android.systemui.util.kotlin.mapDirect
import kotlin.Int
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Common interface for all of the location-based mobile icon view models. */
interface MobileIconViewModelCommon {
    val subscriptionId: Int
    /** True if this view should be visible at all. */
    val isVisible: StateFlow<Boolean>
    val icon: Flow<SignalIconModel>
    /** Content description applicable for the standalone status bar icons */
    val contentDescription: Flow<MobileContentDescription?>
    /**
     * Computed components of the status bar icon. This can be used to construct a more flexible set
     * of content descriptions for various locations (e.g. stacked icons or shade header)
     */
    val contentDescriptionComponents: Flow<MobileContentDescriptionComponents?>
    val roaming: Flow<Boolean>
    /** [Context] to use for loading [networkTypeIcon] with mcc-mnc tuple overlays */
    val mobileContext: Context
    /** The RAT icon (LTE, 3G, 5G, etc) to be displayed. Null if we shouldn't show anything */
    val networkTypeIcon: Flow<NetworkType?>
    /** The slice attribution. Drawn as a background layer */
    val networkTypeBackground: StateFlow<Icon.Resource?>
    val activityInVisible: Flow<Boolean>
    val activityOutVisible: Flow<Boolean>
    val activityContainerVisible: Flow<Boolean>
}

/**
 * View model for the state of a single mobile icon. Each [MobileIconViewModel] will keep watch over
 * a single line of service via [MobileIconInteractor] and update the UI based on that
 * subscription's information.
 *
 * There will be exactly one [MobileIconViewModel] per filtered subscription offered from
 * [MobileIconsInteractor.filteredSubscriptions].
 *
 * For the sake of keeping log spam in check, every flow funding the [MobileIconViewModelCommon]
 * interface is implemented as a [StateFlow]. This ensures that each location-based mobile icon view
 * model gets the exact same information, as well as allows us to log that unified state only once
 * per icon.
 */
class MobileIconViewModel(
    override val subscriptionId: Int,
    iconInteractor: MobileIconInteractor,
    airplaneModeInteractor: AirplaneModeInteractor,
    constants: ConnectivityConstants,
    mobileContextProvider: MobileContextProvider,
    applicationContext: Context,
    scope: CoroutineScope,
) : MobileIconViewModelCommon {

    // This is the canonical mobile context no matter the subtype
    private val contextProvider = lazy {
        mobileContextProvider.getMobileContextForSub(subscriptionId, applicationContext)
    }

    private val cellProvider by lazy {
        CellularIconViewModel(
            subscriptionId,
            iconInteractor,
            airplaneModeInteractor,
            contextProvider,
            constants,
            scope,
        )
    }

    private val satelliteProvider by lazy {
        CarrierBasedSatelliteViewModelImpl(
            subscriptionId,
            airplaneModeInteractor,
            contextProvider,
            iconInteractor,
            scope,
        )
    }

    /**
     * Similar to repository switching, this allows us to split up the logic of satellite/cellular
     * states, since they are different by nature
     */
    private val vmProvider: Flow<MobileIconViewModelCommon> =
        iconInteractor.isNonTerrestrial
            .mapDirect { nonTerrestrial ->
                if (nonTerrestrial) {
                    satelliteProvider
                } else {
                    cellProvider
                }
            }
            .stateIn(scope, SharingStarted.WhileSubscribed(), cellProvider)

    override val isVisible: StateFlow<Boolean> =
        vmProvider
            .flatMapLatest { it.isVisible }
            .stateIn(scope, SharingStarted.WhileSubscribed(), false)

    override val icon: Flow<SignalIconModel> = vmProvider.flatMapLatest { it.icon }

    override val contentDescriptionComponents: Flow<MobileContentDescriptionComponents?> =
        vmProvider.flatMapLatest {
            it.contentDescriptionComponents
        }

    override val contentDescription: Flow<MobileContentDescription?> = vmProvider.flatMapLatest {
        it.contentDescription
    }

    override val roaming: Flow<Boolean> = vmProvider.flatMapLatest { it.roaming }

    // In order to use the same context across cell / sat, just use the provider defined above
    override val mobileContext: Context by contextProvider

    override val networkTypeIcon: Flow<NetworkType?> = vmProvider.flatMapLatest {
        it.networkTypeIcon
    }

    override val networkTypeBackground: StateFlow<Icon.Resource?> =
        vmProvider
            .flatMapLatest { it.networkTypeBackground }
            .stateIn(scope, SharingStarted.WhileSubscribed(), null)

    override val activityInVisible: Flow<Boolean> = vmProvider.flatMapLatest {
        it.activityInVisible
    }

    override val activityOutVisible: Flow<Boolean> = vmProvider.flatMapLatest {
        it.activityOutVisible
    }

    override val activityContainerVisible: Flow<Boolean> = vmProvider.flatMapLatest {
        it.activityContainerVisible
    }
}

/** Representation of this network when it is non-terrestrial (e.g., satellite) */
private class CarrierBasedSatelliteViewModelImpl(
    override val subscriptionId: Int,
    airplaneModeInteractor: AirplaneModeInteractor,
    contextProvider: Lazy<Context>,
    interactor: MobileIconInteractor,
    scope: CoroutineScope,
) : MobileIconViewModelCommon {
    override val isVisible: StateFlow<Boolean> =
        airplaneModeInteractor.isAirplaneMode
            .map { !it }
            .stateIn(scope, SharingStarted.WhileSubscribed(), false)

    override val icon: Flow<SignalIconModel> = interactor.signalLevelIcon

    override val contentDescriptionComponents:
        Flow<MobileContentDescriptionComponents.CarrierBasedSatellite?> =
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
            flowOf(null)
        }

    override val contentDescription: Flow<MobileContentDescription?> =
        contentDescriptionComponents.map {
            if (it != null) {
                MobileContentDescription.SatelliteContentDescription(it.descriptionResId)
            } else {
                null
            }
        }

    override val mobileContext: Context by contextProvider

    override val networkTypeIcon: Flow<NetworkType?> =
        flowOf(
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
                                resId = settingsLibR.drawable.ic_sat_mobiledata,
                                contentDescription =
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
    override val roaming: Flow<Boolean> = flowOf(false)
    override val networkTypeBackground: StateFlow<Icon.Resource?> = MutableStateFlow(null)
    override val activityInVisible: Flow<Boolean> = flowOf(false)
    override val activityOutVisible: Flow<Boolean> = flowOf(false)
    override val activityContainerVisible: Flow<Boolean> = flowOf(false)
}

/** Terrestrial (cellular) icon. */
@Suppress("EXPERIMENTAL_IS_NOT_ENABLED")
private class CellularIconViewModel(
    override val subscriptionId: Int,
    iconInteractor: MobileIconInteractor,
    airplaneModeInteractor: AirplaneModeInteractor,
    contextProvider: Lazy<Context>,
    constants: ConnectivityConstants,
    scope: CoroutineScope,
) : MobileIconViewModelCommon {
    override val isVisible: StateFlow<Boolean> =
        if (!constants.hasDataCapabilities) {
                flowOf(false)
            } else {
                combine(
                    airplaneModeInteractor.isAirplaneMode,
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
            }
            .distinctUntilChanged()
            .logDiffsForTable(
                iconInteractor.tableLogBuffer,
                columnName = "visible",
                initialValue = false,
            )
            .stateIn(scope, SharingStarted.WhileSubscribed(), false)

    override val icon: Flow<SignalIconModel> = iconInteractor.signalLevelIcon

    private val showNetworkTypeIcon: Flow<Boolean> =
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
            .distinctUntilChanged()
            .logDiffsForTable(
                iconInteractor.tableLogBuffer,
                columnName = "showNetworkTypeIcon",
                initialValue = false,
            )
            .stateIn(scope, SharingStarted.WhileSubscribed(), false)

    private val networkTypeRes: Flow<Int?> =
        combine(showNetworkTypeIcon, iconInteractor.networkTypeIconGroup) {
            showNetworkType,
            networkTypeIconGroup ->
            val desc = networkTypeIconGroup.contentDescription
            if (showNetworkType && desc != 0) {
                desc
            } else {
                null
            }
        }

    override val contentDescriptionComponents: Flow<MobileContentDescriptionComponents.Cellular?> =
        combine(
            iconInteractor.signalLevelIcon,
            iconInteractor.networkName,
            networkTypeRes,
            iconInteractor.isSingleCarrier,
            iconInteractor.isRoaming,
        ) { icon, nameModel, networkTypeRes, isSingleCarrier, isRoaming ->
            when (icon) {
                is SignalIconModel.CellularTypeIconModel.Cellular -> {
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

    override val contentDescription: Flow<MobileContentDescription?> =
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

    override val networkTypeIcon: Flow<NetworkType.Drawable?> =
        combine(iconInteractor.networkTypeIconGroup, showNetworkTypeIcon) {
                networkTypeIconGroup,
                shouldShow ->
                val desc =
                    if (networkTypeIconGroup.contentDescription != 0)
                        ContentDescription.Resource(networkTypeIconGroup.contentDescription)
                    else null
                val icon =
                    if (networkTypeIconGroup.iconId != 0)
                        NetworkType.Drawable(
                            wrapped = Icon.Resource(networkTypeIconGroup.iconId, desc)
                        )
                    else null
                return@combine when {
                    !shouldShow -> null
                    else -> icon
                }
            }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.WhileSubscribed(), null)

    override val networkTypeBackground =
        iconInteractor.showSliceAttribution
            .map {
                when {
                    it && NewStatusBarIcons.isEnabled ->
                        Icon.Resource(R.drawable.mobile_network_type_background_updated, null)
                    it -> Icon.Resource(R.drawable.mobile_network_type_background, null)
                    else -> null
                }
            }
            .stateIn(scope, SharingStarted.WhileSubscribed(), null)

    override val roaming: StateFlow<Boolean> =
        iconInteractor.isRoaming
            .logDiffsForTable(
                iconInteractor.tableLogBuffer,
                columnName = "roaming",
                initialValue = false,
            )
            .stateIn(scope, SharingStarted.WhileSubscribed(), false)

    private val activity: Flow<DataActivityModel?> =
        if (!constants.shouldShowActivityConfig) {
            flowOf(null)
        } else {
            iconInteractor.activity
        }

    override val activityInVisible: Flow<Boolean> =
        activity
            .map { it?.hasActivityIn ?: false }
            .stateIn(scope, SharingStarted.WhileSubscribed(), false)

    override val activityOutVisible: Flow<Boolean> =
        activity
            .map { it?.hasActivityOut ?: false }
            .stateIn(scope, SharingStarted.WhileSubscribed(), false)

    override val activityContainerVisible: Flow<Boolean> =
        if (SystemStatusIconsInCompose.isEnabled) {
                flowOf(constants.shouldShowActivityConfig)
            } else {
                activity.map { it != null && (it.hasActivityIn || it.hasActivityOut) }
            }
            .stateIn(scope, SharingStarted.WhileSubscribed(), false)
}
