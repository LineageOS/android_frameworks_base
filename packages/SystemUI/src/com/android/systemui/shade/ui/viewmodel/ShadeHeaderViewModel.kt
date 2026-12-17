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

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.IntRect
import com.android.app.displaylib.PerDisplayRepository
import com.android.systemui.agenticon.ui.composable.AgentIcon
import com.android.systemui.agenticon.ui.viewmodel.AgentIconViewModel
import com.android.systemui.clock.domain.interactor.ClockInteractor
import com.android.systemui.clock.ui.viewmodel.AmPmStyle
import com.android.systemui.clock.ui.viewmodel.ClockViewModel
import com.android.systemui.desktop.domain.interactor.DesktopInteractor
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent
import com.android.systemui.kairos.KairosNetwork
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.privacy.AbstractOngoingPrivacyChip
import com.android.systemui.privacy.PrivacyItem
import com.android.systemui.privacy.PrivacyType
import com.android.systemui.scene.domain.interactor.DualShadeEducationInteractor
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.domain.model.DualShadeEducationModel
import com.android.systemui.scene.shared.model.DualShadeEducationElement
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.TransitionKeys.SlightlyFasterShadeTransition
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.shade.domain.interactor.PrivacyChipInteractor
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.shade.ui.composable.ChipHighlightModel
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.phone.domain.interactor.ShadeDarkIconInteractor
import com.android.systemui.statusbar.phone.ui.StatusBarIconController
import com.android.systemui.statusbar.pipeline.battery.ui.viewmodel.BatteryViewModel
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.CarrierTextInteractor
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MobileIconsInteractor
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.MobileIconsViewModel
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.MobileIconsViewModelKairos
import com.android.systemui.statusbar.quickactions.av.shared.model.AvControlsChipModel
import com.android.systemui.statusbar.quickactions.av.shared.model.SensorActivityModel
import com.android.systemui.statusbar.systemstatusicons.domain.interactor.EmptySystemStatusIconBlockListInteractor
import com.android.systemui.statusbar.systemstatusicons.domain.interactor.ShadeHeaderStatusIconBlocklistInteractor
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.SystemStatusIconsViewModel
import com.android.systemui.statusbar.ui.SystemBarUtilsState
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Models UI state for the shade header. */
class ShadeHeaderViewModel
@AssistedInject
constructor(
    private val activityStarter: ActivityStarter,
    private val sceneInteractor: SceneInteractor,
    private val shadeInteractor: ShadeInteractor,
    carrierTextInteractor: CarrierTextInteractor,
    shadeDarkIconInteractor: ShadeDarkIconInteractor,
    mobileIconsInteractor: MobileIconsInteractor,
    val mobileIconsViewModel: dagger.Lazy<MobileIconsViewModel>,
    val collapsedShadeHeaderStatusIconBlocklistInteractor:
        ShadeHeaderStatusIconBlocklistInteractor.Collapsed,
    val expandedShadeHeaderStatusIconBlocklistInteractor:
        ShadeHeaderStatusIconBlocklistInteractor.Expanded,
    val emptySystemStatusIconBlocklistInteractor: EmptySystemStatusIconBlockListInteractor,
    private val privacyChipInteractor: PrivacyChipInteractor,
    private val perDisplaySubcomponentRepo: PerDisplayRepository<SystemUIDisplaySubcomponent>,
    @ShadeDisplayAware private val context: Context,
    private val clockInteractor: ClockInteractor,
    clockViewModelFactory: ClockViewModel.Factory,
    val statusBarIconController: StatusBarIconController,
    val batteryViewModelFactory: BatteryViewModel.BasedOnUserSetting.Factory,
    val systemStatusIconsViewModelFactory: SystemStatusIconsViewModel.Factory,
    val kairosNetwork: KairosNetwork,
    val mobileIconsViewModelKairos: dagger.Lazy<MobileIconsViewModelKairos>,
    private val dualShadeEducationInteractor: DualShadeEducationInteractor,
    desktopInteractor: DesktopInteractor,
    val agentIconComposer: AgentIcon,
    val agentIconViewModel: AgentIconViewModel,
    @ShadeDisplayAware systemBarUtilsState: SystemBarUtilsState,
    @Assisted private val ignoreTestHarness: Boolean,
) : HydratedActivatable() {

    val isShadeAreaDark: IsAreaDark by
        shadeDarkIconInteractor.isShadeAreaDark.hydratedStateOf(initialValue = IsAreaDark { true })

    val clockViewModel = clockViewModelFactory.create(AmPmStyle.Gone)

    /** True if there is exactly one mobile connection. */
    val isSingleCarrier: Boolean by
        mobileIconsInteractor.isSingleCarrier.hydratedStateOf(
            initialValue = mobileIconsInteractor.isSingleCarrier.value
        )

    /** The list of subscription Ids for current mobile connections. */
    val mobileSubIds: List<Int> by
        mobileIconsInteractor.filteredSubscriptions
            .map { list -> list.map { it.subscriptionId } }
            .hydratedStateOf(initialValue = emptyList())

    val carrierText: CharSequence? by carrierTextInteractor.carrierText.hydratedStateOf()

    val isInSatelliteMode: Boolean by
        carrierTextInteractor.isInSatelliteMode.hydratedStateOf(initialValue = false)

    /** Whether mic & camera indicators are enabled in the device privacy config. */
    val isMicCameraIndicationEnabled: Boolean by
        privacyChipInteractor.isMicCameraIndicationEnabled.hydratedStateOf()

    /** Whether location indicators are enabled in the device privacy config. */
    val isLocationIndicationEnabled: Boolean by
        privacyChipInteractor.isLocationIndicationEnabled.hydratedStateOf()

    private val isShowingAvChipFlow =
        (perDisplaySubcomponentRepo.getOrDefault(context.displayId)?.avControlsChipInteractor?.model
                ?: flowOf(AvControlsChipModel(sensorActivityModel = SensorActivityModel.Inactive)))
            .map { it.sensorActivityModel is SensorActivityModel.Active || it.isScreenSharing }

    /**
     * Whether the new AV controls chip (VC panel) is currently active. On large screens / laptops,
     * when the AV controls chip is showing, camera and microphone indicators in the shade header
     * are suppressed to prevent redundant privacy indicators with the status bar AV controls chip.
     */
    val isShowingAvChip: Boolean by isShowingAvChipFlow.hydratedStateOf(initialValue = false)

    /**
     * The list of PrivacyItems to be displayed by the privacy chip in the shade header.
     *
     * On desktop / large screens when the AV controls chip is active (isShowingAvChip = true),
     * camera and microphone privacy items are filtered out to avoid redundancy with the status bar
     * AV controls chip. Non-AV indicators such as location are retained since they are not covered
     * by the status bar AV chip.
     */
    val privacyItems: List<PrivacyItem> by
        combine(privacyChipInteractor.privacyItems, isShowingAvChipFlow) { list, isAvActive ->
                if (isAvActive) {
                    list.filter {
                        it.privacyType != PrivacyType.TYPE_CAMERA &&
                            it.privacyType != PrivacyType.TYPE_MICROPHONE
                    }
                } else {
                    list
                }
            }
            .hydratedStateOf(initialValue = emptyList())

    /** Whether or not the privacy chip should be visible. */
    val isPrivacyChipVisible: Boolean by derivedStateOf { privacyItems.isNotEmpty() }

    /** Whether the privacy chip is enabled in the device privacy config. */
    val isPrivacyChipEnabled: Boolean by derivedStateOf {
        isMicCameraIndicationEnabled || isLocationIndicationEnabled
    }

    /**
     * Avoid showing the dual shade educational tooltips in test harness mode and not explicitly
     * allowed, as the tooltip may interfere with test automation.
     */
    private val disableEducationTooltips =
        !ignoreTestHarness && ActivityManager.isRunningInUserTestHarness()

    val animateNotificationsChipBounce: Boolean
        get() =
            !disableEducationTooltips &&
                dualShadeEducationInteractor.education ==
                    DualShadeEducationModel.ForNotificationsShade

    val animateSystemIconChipBounce: Boolean
        get() =
            !disableEducationTooltips &&
                dualShadeEducationInteractor.education ==
                    DualShadeEducationModel.ForQuickSettingsShade

    val inactiveChipHighlight: ChipHighlightModel
        get() =
            if (useDesktopStatusBar) {
                ChipHighlightModel.Transparent
            } else {
                ChipHighlightModel.Weak
            }

    val statusBarHeightPx: Int by
        systemBarUtilsState.statusBarHeight.hydratedStateOf(
            traceName = "ShadeHeader#statusBarHeight",
            initialValue = 0,
        )

    private val useDesktopStatusBar: Boolean by
        desktopInteractor.useDesktopStatusBar.hydratedStateOf(
            initialValue = desktopInteractor.useDesktopStatusBar.value
        )

    /** Notifies that the privacy chip was clicked. */
    fun onPrivacyChipClicked(privacyChip: AbstractOngoingPrivacyChip) {
        privacyChipInteractor.onPrivacyChipClicked(privacyChip)
    }

    /** Notifies that the clock was clicked. */
    fun onClockClicked() {
        clockInteractor.launchClockActivity()
    }

    /** Notifies that the Notifications chip was clicked. Only called in Dual Shade. */
    fun onNotificationsChipClicked() {
        val loggingReason = "ShadeHeaderViewModel.onNotificationsChipClicked"
        if (Overlays.NotificationsShade in sceneInteractor.currentOverlaysAsState) {
            shadeInteractor.collapseNotificationsShade(
                loggingReason = loggingReason,
                transitionKey = SlightlyFasterShadeTransition,
            )
        } else {
            shadeInteractor.expandNotificationsShade(loggingReason)
        }
    }

    /** Notifies that the Quick Settings chip was clicked. Only called in Dual Shade. */
    fun onQuickSettingsChipClicked() {
        val loggingReason = "ShadeHeaderViewModel.onQuickSettingsChipClicked"
        if (Overlays.QuickSettingsShade in sceneInteractor.currentOverlaysAsState) {
            shadeInteractor.collapseQuickSettingsShade(
                loggingReason = loggingReason,
                transitionKey = SlightlyFasterShadeTransition,
            )
        } else {
            shadeInteractor.expandQuickSettingsShade(loggingReason)
        }
    }

    /** Notifies that the system icons container was clicked. Only called in non-Dual Shade. */
    fun onSystemIconsGroupClicked() {
        val loggingReason = "ShadeHeaderViewModel.onSystemIconsGroupClicked"
        shadeInteractor.collapseEitherShade(
            loggingReason = loggingReason,
            transitionKey = SlightlyFasterShadeTransition,
        )
    }

    /** Notifies that the battery was clicked. */
    fun onBatteryClicked() {
        activityStarter.postStartActivityDismissingKeyguard(
            Intent(Intent.ACTION_POWER_USAGE_SUMMARY),
            0,
        )
    }

    /** Notifies that the shadeCarrierGroup was clicked. */
    fun onShadeCarrierGroupClicked() {
        activityStarter.postStartActivityDismissingKeyguard(
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            0,
        )
    }

    override suspend fun onActivated() {
        coroutineScope {
            launch { clockViewModel.activate() }
            awaitCancellation()
        }
    }

    fun onDualShadeEducationElementBoundsChange(
        element: DualShadeEducationElement,
        bounds: IntRect,
    ) {
        dualShadeEducationInteractor.onDualShadeEducationElementBoundsChange(element, bounds)
    }

    @AssistedFactory
    interface Factory {
        fun create(ignoreTestHarness: Boolean = false): ShadeHeaderViewModel
    }
}
