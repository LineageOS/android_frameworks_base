/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.qs.tiles.impl.internet.domain.interactor

import android.graphics.drawable.TestStubDrawable
import android.os.UserHandle
import android.platform.test.annotations.EnableFlags
import android.text.Html
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.AccessibilityContentDescriptions
import com.android.settingslib.mobile.TelephonyIcons
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.ContentDescription.Companion.loadContentDescription
import com.android.systemui.common.shared.model.Text
import com.android.systemui.common.shared.model.Text.Companion.loadText
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.testScope
import com.android.systemui.log.table.logcatTableLogBuffer
import com.android.systemui.qs.tiles.base.domain.model.DataUpdateTrigger
import com.android.systemui.qs.tiles.impl.internet.domain.model.InternetTileModel
import com.android.systemui.res.R
import com.android.systemui.statusbar.connectivity.WifiIcons
import com.android.systemui.statusbar.connectivity.ui.MobileContextProvider
import com.android.systemui.statusbar.pipeline.airplane.data.repository.FakeAirplaneModeRepository
import com.android.systemui.statusbar.pipeline.ethernet.domain.EthernetInteractor
import com.android.systemui.statusbar.pipeline.mobile.NewSatelliteIcon
import com.android.systemui.statusbar.pipeline.mobile.data.model.DataConnectionState
import com.android.systemui.statusbar.pipeline.mobile.data.model.NetworkNameModel
import com.android.systemui.statusbar.pipeline.mobile.data.model.ResolvedNetworkType
import com.android.systemui.statusbar.pipeline.mobile.data.repository.FakeMobileConnectionRepository
import com.android.systemui.statusbar.pipeline.mobile.data.repository.FakeMobileConnectionsRepository
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MobileIconsInteractor
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MobileIconsInteractorImpl
import com.android.systemui.statusbar.pipeline.mobile.util.FakeMobileMappingsProxy
import com.android.systemui.statusbar.pipeline.shared.data.model.DefaultConnectionModel
import com.android.systemui.statusbar.pipeline.shared.data.repository.FakeConnectivityRepository
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.ConnectivityInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.connectivityInteractor
import com.android.systemui.statusbar.pipeline.shared.ui.model.InternetTileIconModel
import com.android.systemui.statusbar.pipeline.wifi.data.repository.FakeWifiRepository
import com.android.systemui.statusbar.pipeline.wifi.domain.interactor.WifiInteractorImpl
import com.android.systemui.statusbar.pipeline.wifi.shared.model.WifiNetworkModel
import com.android.systemui.statusbar.pipeline.wifi.shared.model.WifiScanEntry
import com.android.systemui.statusbar.pipeline.wifi.ui.model.WifiIcon
import com.android.systemui.statusbar.policy.data.repository.FakeUserSetupRepository
import com.android.systemui.testKosmos
import com.android.systemui.util.CarrierConfigTracker
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class InternetTileDataInteractorTest : SysuiTestCase() {
    private val testUser = UserHandle.of(1)
    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope

    private lateinit var underTest: InternetTileDataInteractor
    private lateinit var mobileIconsInteractor: MobileIconsInteractor

    private val airplaneModeRepository = FakeAirplaneModeRepository()
    private val connectivityRepository = FakeConnectivityRepository()
    private val ethernetInteractor = EthernetInteractor(connectivityRepository)
    private val wifiRepository = FakeWifiRepository()
    private val userSetupRepo = FakeUserSetupRepository()
    private val wifiInteractor =
        WifiInteractorImpl(connectivityRepository, wifiRepository, testScope.backgroundScope)

    private val tableLogBuffer = logcatTableLogBuffer(kosmos, "InternetTileDataInteractorTest")
    private val carrierConfigTracker: CarrierConfigTracker = mock()

    private val mobileConnectionsRepository =
        FakeMobileConnectionsRepository(FakeMobileMappingsProxy(), tableLogBuffer)
    private val mobileConnectionRepository =
        FakeMobileConnectionRepository(SUB_1_ID, tableLogBuffer)

    private val mobileContextProvider = mock<MobileContextProvider>()

    private val internet = context.getString(R.string.quick_settings_internet_label)

    @Before
    fun setUp() {
        whenever(mobileContextProvider.getMobileContextForSub(any(), any())).thenReturn(context)

        mobileConnectionRepository.apply {
            setNetworkTypeKey(mobileConnectionsRepository.GSM_KEY)
            isInService.value = true
            dataConnectionState.value = DataConnectionState.Connected
            dataEnabled.value = true
        }

        mobileConnectionsRepository.apply {
            activeMobileDataRepository.value = mobileConnectionRepository
            activeMobileDataSubscriptionId.value = SUB_1_ID
            setMobileConnectionRepositoryMap(mapOf(SUB_1_ID to mobileConnectionRepository))
        }
        mobileIconsInteractor =
            MobileIconsInteractorImpl(
                mobileConnectionsRepository,
                carrierConfigTracker,
                tableLogBuffer,
                kosmos.connectivityInteractor,
                userSetupRepo,
                testScope.backgroundScope,
                context,
            )

        context.orCreateTestableResources.apply {
            addOverride(com.android.internal.R.drawable.ic_signal_cellular, TestStubDrawable())
            addOverride(com.android.settingslib.R.drawable.ic_hotspot_phone, TestStubDrawable())
            addOverride(com.android.settingslib.R.drawable.ic_hotspot_laptop, TestStubDrawable())
            addOverride(com.android.settingslib.R.drawable.ic_hotspot_tablet, TestStubDrawable())
            addOverride(com.android.settingslib.R.drawable.ic_hotspot_watch, TestStubDrawable())
            addOverride(com.android.settingslib.R.drawable.ic_hotspot_auto, TestStubDrawable())

            WifiIcons.WIFI_FULL_ICONS.forEach { iconId -> addOverride(iconId, TestStubDrawable()) }
        }

        underTest =
            InternetTileDataInteractor(
                context,
                testScope.backgroundScope,
                airplaneModeRepository,
                connectivityRepository,
                ethernetInteractor,
                mobileIconsInteractor,
                mobileContextProvider,
                wifiInteractor,
            )
    }

    @Test
    fun noDefault_noNetworksAvailable() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )

            connectivityRepository.resolvedConnections.value = DefaultConnectionModel()

            val expectedIcon =
                InternetTileIconModel.ResourceId(R.drawable.ic_qs_no_internet_unavailable)
            assertThat(latest?.secondaryLabel)
                .isEqualTo(Text.Resource(R.string.quick_settings_networks_unavailable))
            assertThat(latest?.icon).isEqualTo(expectedIcon)
        }

    @Test
    fun noDefault_networksAvailable() =
        testScope.runTest {
            // TODO(b/328419203): support [WifiInteractor.areNetworksAvailable]
        }

    @Test
    fun wifiDefaultAndActive() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )

            val networkModel = WifiNetworkModel.Active.of(level = 4, ssid = "test ssid")

            val wifiIcon =
                WifiIcon.fromModel(model = networkModel, context = context, showHotspotInfo = true)
                    as WifiIcon.Visible

            connectivityRepository.setWifiConnected()
            wifiRepository.setIsWifiDefault(true)
            wifiRepository.setWifiNetwork(networkModel)

            assertThat(latest?.secondaryTitle).isEqualTo("test ssid")
            assertThat(latest?.secondaryLabel).isNull()

            val expectedIcon = InternetTileIconModel.ResourceId(WifiIcons.WIFI_FULL_ICONS[4])
            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.contentDescription.loadContentDescription(context))
                .isEqualTo("$internet,test ssid")
            val expectedSd = wifiIcon.contentDescription
            assertThat(latest?.stateDescription).isEqualTo(expectedSd)
        }

    @Test
    fun wifiDefaultAndActive_hotspotNone() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )

            val networkModel =
                WifiNetworkModel.Active.of(
                    level = 4,
                    ssid = "test ssid",
                    hotspotDeviceType = WifiNetworkModel.HotspotDeviceType.NONE,
                )

            connectivityRepository.setWifiConnected()
            wifiRepository.setIsWifiDefault(true)
            wifiRepository.setWifiNetwork(networkModel)

            val expectedIcon = InternetTileIconModel.ResourceId(WifiIcons.WIFI_FULL_ICONS[4])
            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.stateDescription.loadContentDescription(context))
                .doesNotContain(
                    context.getString(AccessibilityContentDescriptions.WIFI_OTHER_DEVICE_CONNECTION)
                )
        }

    @Test
    fun wifiDefaultAndActive_hotspotTablet() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )

            setWifiNetworkWithHotspot(WifiNetworkModel.HotspotDeviceType.TABLET)

            val expectedIcon =
                InternetTileIconModel.ResourceId(
                    com.android.settingslib.R.drawable.ic_hotspot_tablet
                )
            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.stateDescription.loadContentDescription(context))
                .isEqualTo(
                    context.getString(AccessibilityContentDescriptions.WIFI_OTHER_DEVICE_CONNECTION)
                )
        }

    @Test
    fun wifiDefaultAndActive_hotspotLaptop() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )

            setWifiNetworkWithHotspot(WifiNetworkModel.HotspotDeviceType.LAPTOP)

            val expectedIcon =
                InternetTileIconModel.ResourceId(
                    com.android.settingslib.R.drawable.ic_hotspot_laptop
                )
            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.stateDescription.loadContentDescription(context))
                .isEqualTo(
                    context.getString(AccessibilityContentDescriptions.WIFI_OTHER_DEVICE_CONNECTION)
                )
        }

    @Test
    fun wifiDefaultAndActive_hotspotWatch() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )

            setWifiNetworkWithHotspot(WifiNetworkModel.HotspotDeviceType.WATCH)

            val expectedIcon =
                InternetTileIconModel.ResourceId(
                    com.android.settingslib.R.drawable.ic_hotspot_watch
                )

            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.stateDescription.loadContentDescription(context))
                .isEqualTo(
                    context.getString(AccessibilityContentDescriptions.WIFI_OTHER_DEVICE_CONNECTION)
                )
        }

    @Test
    fun wifiDefaultAndActive_hotspotAuto() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )

            setWifiNetworkWithHotspot(WifiNetworkModel.HotspotDeviceType.AUTO)

            val expectedIcon =
                InternetTileIconModel.ResourceId(com.android.settingslib.R.drawable.ic_hotspot_auto)
            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.stateDescription.loadContentDescription(context))
                .isEqualTo(
                    context.getString(AccessibilityContentDescriptions.WIFI_OTHER_DEVICE_CONNECTION)
                )
        }

    @Test
    fun wifiDefaultAndActive_hotspotPhone() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )
            setWifiNetworkWithHotspot(WifiNetworkModel.HotspotDeviceType.PHONE)

            val expectedIcon =
                InternetTileIconModel.ResourceId(
                    com.android.settingslib.R.drawable.ic_hotspot_phone
                )
            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.stateDescription.loadContentDescription(context))
                .isEqualTo(
                    context.getString(AccessibilityContentDescriptions.WIFI_OTHER_DEVICE_CONNECTION)
                )
        }

    @Test
    fun wifiDefaultAndActive_hotspotUnknown() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )

            setWifiNetworkWithHotspot(WifiNetworkModel.HotspotDeviceType.UNKNOWN)

            val expectedIcon =
                InternetTileIconModel.ResourceId(
                    com.android.settingslib.R.drawable.ic_hotspot_phone
                )
            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.stateDescription.loadContentDescription(context))
                .isEqualTo(
                    context.getString(AccessibilityContentDescriptions.WIFI_OTHER_DEVICE_CONNECTION)
                )
        }

    @Test
    fun wifiDefaultAndActive_hotspotInvalid() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )

            setWifiNetworkWithHotspot(WifiNetworkModel.HotspotDeviceType.INVALID)

            val expectedIcon =
                InternetTileIconModel.ResourceId(
                    com.android.settingslib.R.drawable.ic_hotspot_phone
                )

            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.stateDescription.loadContentDescription(context))
                .isEqualTo(
                    context.getString(AccessibilityContentDescriptions.WIFI_OTHER_DEVICE_CONNECTION)
                )
        }

    @Test
    fun wifiDefaultAndNotActive_noNetworksAvailable() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )
            val networkModel = WifiNetworkModel.Inactive()

            connectivityRepository.setWifiConnected(validated = false)
            wifiRepository.setIsWifiDefault(true)
            wifiRepository.setWifiNetwork(networkModel)
            wifiRepository.wifiScanResults.value = emptyList()

            assertThat(latest).isEqualTo(NOT_CONNECTED_NETWORKS_UNAVAILABLE)
        }

    @Test
    fun wifiDefaultAndNotActive_networksAvailable() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )

            val networkModel = WifiNetworkModel.Inactive()

            connectivityRepository.setWifiConnected(validated = false)
            wifiRepository.setIsWifiDefault(true)
            wifiRepository.setWifiNetwork(networkModel)
            wifiRepository.wifiScanResults.value = listOf(WifiScanEntry("test 1"))

            assertThat(latest?.secondaryLabel).isNull()
            assertThat(latest?.secondaryTitle)
                .isEqualTo(context.getString(R.string.quick_settings_networks_available))
            val expectedIcon =
                InternetTileIconModel.ResourceId(R.drawable.ic_qs_no_internet_available)
            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.stateDescription).isNull()
            val expectedCd =
                "$internet,${context.getString(R.string.quick_settings_networks_available)}"
            assertThat(latest?.contentDescription.loadContentDescription(context))
                .isEqualTo(expectedCd)
        }

    @Test
    fun mobileDefault_usesNetworkNameAndIcon() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )
            val iconLevel = 3

            connectivityRepository.setMobileConnected()
            mobileConnectionsRepository.mobileIsDefault.value = true
            mobileConnectionRepository.apply {
                setAllLevels(iconLevel)
                setAllRoaming(false)
                networkName.value = NetworkNameModel.Default("test network")
            }

            assertThat(latest).isNotNull()
            assertThat(latest?.secondaryTitle).isNotNull()
            assertThat(latest?.secondaryTitle.toString()).contains("test network")
            assertThat(latest?.secondaryLabel).isNull()
            val expectedIcon = InternetTileIconModel.SignalLevel(iconLevel)

            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.stateDescription.loadContentDescription(context))
                .isEqualTo(latest?.secondaryTitle.toString())
            assertThat(latest?.contentDescription.loadContentDescription(context))
                .isEqualTo(internet)
        }

    @Test
    fun ethernetDefault_validated_matchesInteractor() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )
            val ethernetIcon by collectLastValue(ethernetInteractor.icon)

            connectivityRepository.setEthernetConnected(default = true, validated = true)

            assertThat(latest?.secondaryLabel.loadText(context))
                .isEqualTo(ethernetIcon!!.contentDescription.loadContentDescription(context))
            assertThat(latest?.secondaryTitle).isNull()
            val expectedIcon = InternetTileIconModel.ResourceId(R.drawable.stat_sys_ethernet_fully)
            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.stateDescription).isNull()
            assertThat(latest?.contentDescription.loadContentDescription(context))
                .isEqualTo(latest?.secondaryLabel.loadText(context))
        }

    @Test
    fun ethernetDefault_notValidated_matchesInteractor() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )
            val ethernetIcon by collectLastValue(ethernetInteractor.icon)

            connectivityRepository.setEthernetConnected(default = true, validated = false)

            assertThat(latest?.secondaryLabel.loadText(context))
                .isEqualTo(ethernetIcon!!.contentDescription.loadContentDescription(context))
            assertThat(latest?.secondaryTitle).isNull()
            val expectedIcon = InternetTileIconModel.ResourceId(R.drawable.stat_sys_ethernet)
            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.stateDescription).isNull()
            assertThat(latest?.contentDescription.loadContentDescription(context))
                .isEqualTo(latest?.secondaryLabel.loadText(context))
        }

    @Test
    @EnableFlags(NewSatelliteIcon.FLAG_NAME)
    fun mobileDefault_satellite_showsSatelliteText() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )
            val iconLevel = 3

            connectivityRepository.setMobileConnected()
            mobileConnectionsRepository.mobileIsDefault.value = true
            mobileConnectionRepository.apply {
                satelliteLevel.value = iconLevel
                setAllRoaming(false)
                networkName.value = NetworkNameModel.Default("test satellite network")
                isNonTerrestrial.value = true
            }

            assertThat(latest).isNotNull()
            assertThat(latest?.secondaryTitle).isNotNull()

            val satelliteText = context.getString(com.android.internal.R.string.satellite_indicator)
            val expectedSecondaryTitle =
                Html.fromHtml(
                        context.getString(
                            R.string.mobile_carrier_text_format,
                            "test satellite network",
                            satelliteText,
                        ),
                        0,
                    )
                    .toString()

            assertThat(latest?.secondaryTitle.toString()).isEqualTo(expectedSecondaryTitle)
            assertThat(latest?.secondaryLabel).isNull()

            val expectedIcon = InternetTileIconModel.SignalLevel(iconLevel)
            assertThat(latest?.icon).isEqualTo(expectedIcon)

            assertThat(latest?.stateDescription.loadContentDescription(context))
                .isEqualTo(latest?.secondaryTitle.toString())
            assertThat(latest?.contentDescription.loadContentDescription(context))
                .isEqualTo(internet)
        }

    @Test
    @EnableFlags(NewSatelliteIcon.FLAG_NAME)
    fun carrierMergedDefault_usesNetworkNameAndIcon() =
        testScope.runTest {
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )
            val iconLevel = 2

            connectivityRepository.resolvedConnections.value =
                DefaultConnectionModel(
                    carrierMerged = DefaultConnectionModel.CarrierMerged(isDefault = true)
                )
            mobileConnectionRepository.apply {
                setAllLevels(iconLevel)
                setAllRoaming(false)
                networkName.value = NetworkNameModel.Default("carrier wifi")
                resolvedNetworkType.value = ResolvedNetworkType.CarrierMergedNetworkType
            }

            assertThat(latest).isNotNull()
            assertThat(latest?.secondaryTitle).isNotNull()

            val expectedDataContentDesc =
                context.getString(TelephonyIcons.CARRIER_MERGED_WIFI.dataContentDescription)
            val expectedSecondaryTitle =
                Html.fromHtml(
                        context.getString(
                            R.string.mobile_carrier_text_format,
                            "carrier wifi",
                            expectedDataContentDesc,
                        ),
                        0,
                    )
                    .toString()

            assertThat(latest?.secondaryTitle.toString()).isEqualTo(expectedSecondaryTitle)
            assertThat(latest?.secondaryLabel).isNull()
            val expectedIcon = InternetTileIconModel.SignalLevel(iconLevel)

            assertThat(latest?.icon).isEqualTo(expectedIcon)
            assertThat(latest?.stateDescription.loadContentDescription(context))
                .isEqualTo(latest?.secondaryTitle.toString())
            assertThat(latest?.contentDescription.loadContentDescription(context))
                .isEqualTo(internet)
        }

    @Test
    @EnableFlags(NewSatelliteIcon.FLAG_NAME)
    fun satellite_viaConstrainedFlow_showsSatelliteIcon() =
        testScope.runTest {
            // Start collecting the tile data flow to capture updates.
            val latest by
                collectLastValue(
                    underTest.tileData(testUser, flowOf(DataUpdateTrigger.InitialRequest))
                )

            // Simulate the repository state:
            // The 'resolvedConnections' flow (which monitors satellite) reports a valid mobile
            // connection.
            connectivityRepository.resolvedConnections.value =
                DefaultConnectionModel(
                    mobile = DefaultConnectionModel.Mobile(isDefault = true),
                    isValidated = true,
                )

            // Set up the specific mobile connection details in the mobile repository.
            // This configures the connection as a non-terrestrial (Satellite) network.
            val satelliteLevel = 4
            mobileConnectionsRepository.mobileIsDefault.value = true
            mobileConnectionsRepository.activeMobileDataSubscriptionId.value = SUB_1_ID
            mobileConnectionRepository.apply {
                isInService.value = true
                dataConnectionState.value = DataConnectionState.Connected
                isNonTerrestrial.value = true
                this.satelliteLevel.value = satelliteLevel
                networkName.value = NetworkNameModel.Default("Satellite Network")
            }

            // Assert that the resulting tile model reflects the satellite state.
            assertThat(latest).isNotNull()
            // The secondary title should display the network name provided above.
            assertThat(latest?.secondaryTitle.toString()).contains("Satellite Network")
            // The icon should match the specific satellite signal level set in step 3.
            val expectedIcon = InternetTileIconModel.SignalLevel(satelliteLevel)
            assertThat(latest?.icon).isEqualTo(expectedIcon)
        }

    private fun setWifiNetworkWithHotspot(hotspot: WifiNetworkModel.HotspotDeviceType) {
        val networkModel =
            WifiNetworkModel.Active.of(level = 4, ssid = "test ssid", hotspotDeviceType = hotspot)

        connectivityRepository.setWifiConnected()
        wifiRepository.setIsWifiDefault(true)
        wifiRepository.setWifiNetwork(networkModel)
    }

    private companion object {
        const val SUB_1_ID = 1

        val NOT_CONNECTED_NETWORKS_UNAVAILABLE =
            InternetTileModel.Inactive(
                secondaryLabel = Text.Resource(R.string.quick_settings_networks_unavailable),
                icon = InternetTileIconModel.ResourceId(R.drawable.ic_qs_no_internet_unavailable),
                stateDescription = null,
                contentDescription =
                    ContentDescription.Resource(R.string.quick_settings_networks_unavailable),
            )
    }
}
