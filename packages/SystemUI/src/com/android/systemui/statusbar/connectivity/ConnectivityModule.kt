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

package com.android.systemui.statusbar.connectivity

import android.os.UserManager
import com.android.systemui.CoreStartable
import com.android.systemui.bluetooth.qsdialog.dagger.AudioSharingModule
import com.android.systemui.qs.QsEventLogger
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.shared.model.TileCategory
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.qs.tiles.AirplaneModeTile
import com.android.systemui.qs.tiles.BluetoothTile
import com.android.systemui.qs.tiles.CastTile
import com.android.systemui.qs.tiles.DataSaverTile
import com.android.systemui.qs.tiles.HotspotTile
import com.android.systemui.qs.tiles.InternetTileNewImpl
import com.android.systemui.qs.tiles.MobileDataTile
import com.android.systemui.qs.tiles.NfcTile
import com.android.systemui.qs.tiles.WifiTile
import com.android.systemui.qs.tiles.base.domain.interactor.QSTileAvailabilityInteractor
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfig
import com.android.systemui.qs.tiles.base.shared.model.QSTilePolicy
import com.android.systemui.qs.tiles.base.shared.model.QSTileUIConfig
import com.android.systemui.qs.tiles.base.ui.viewmodel.QSTileViewModel
import com.android.systemui.qs.tiles.base.ui.viewmodel.QSTileViewModelFactory
import com.android.systemui.qs.tiles.dialog.InternetDetailsViewModel
import com.android.systemui.qs.tiles.impl.airplane.domain.interactor.AirplaneModeTileDataInteractor
import com.android.systemui.qs.tiles.impl.airplane.domain.interactor.AirplaneModeTileUserActionInteractor
import com.android.systemui.qs.tiles.impl.airplane.domain.model.AirplaneModeTileModel
import com.android.systemui.qs.tiles.impl.airplane.ui.mapper.AirplaneModeTileMapper
import com.android.systemui.qs.tiles.impl.cell.data.repository.MobileDataTileRepository
import com.android.systemui.qs.tiles.impl.cell.data.repository.MobileDataTileRepositoryImpl
import com.android.systemui.qs.tiles.impl.cell.domain.interactor.MobileDataTileDataInteractor
import com.android.systemui.qs.tiles.impl.cell.domain.interactor.MobileDataTileUserActionInteractor
import com.android.systemui.qs.tiles.impl.cell.domain.model.MobileDataTileModel
import com.android.systemui.qs.tiles.impl.cell.ui.mapper.MobileDataTileMapper
import com.android.systemui.qs.tiles.impl.internet.domain.interactor.InternetTileDataInteractor
import com.android.systemui.qs.tiles.impl.internet.domain.interactor.InternetTileUserActionInteractor
import com.android.systemui.qs.tiles.impl.internet.domain.model.InternetTileModel
import com.android.systemui.qs.tiles.impl.internet.ui.mapper.InternetTileMapper
import com.android.systemui.qs.tiles.impl.saver.domain.interactor.DataSaverTileDataInteractor
import com.android.systemui.qs.tiles.impl.saver.domain.interactor.DataSaverTileUserActionInteractor
import com.android.systemui.qs.tiles.impl.saver.domain.model.DataSaverTileModel
import com.android.systemui.qs.tiles.impl.saver.ui.mapper.DataSaverTileMapper
import com.android.systemui.qs.tiles.impl.wifi.domain.interactor.WifiTileDataInteractor
import com.android.systemui.qs.tiles.impl.wifi.domain.interactor.WifiTileUserActionInteractor
import com.android.systemui.qs.tiles.impl.wifi.domain.model.WifiTileModel
import com.android.systemui.qs.tiles.impl.wifi.ui.mapper.WifiTileMapper
import com.android.systemui.res.R
import com.android.systemui.statusbar.connectivity.data.repository.InternetConnectivityActionRepository
import com.android.systemui.statusbar.connectivity.data.repository.InternetConnectivityActionRepositoryImpl
import com.android.systemui.statusbar.connectivity.domain.interactor.InternetConnectivityActionInteractor
import com.android.systemui.statusbar.connectivity.domain.interactor.InternetConnectivityActionInteractorImpl
import com.android.systemui.statusbar.connectivity.ui.viewmodel.InternetConnectivityActionViewModel
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey

@Module(includes = [AudioSharingModule::class])
interface ConnectivityModule {

    @Binds
    fun bindInternetConnectivityActionRepository(
        impl: InternetConnectivityActionRepositoryImpl
    ): InternetConnectivityActionRepository

    @Binds
    fun bindInternetConnectivityActionInteractor(
        impl: InternetConnectivityActionInteractorImpl
    ): InternetConnectivityActionInteractor

    @Binds
    fun bindMobileDataTileRepository(impl: MobileDataTileRepositoryImpl): MobileDataTileRepository

    @Binds
    @IntoMap
    @ClassKey(InternetConnectivityActionViewModel::class)
    fun bindInternetConnectivityActionViewModel(
        impl: InternetConnectivityActionViewModel
    ): CoreStartable

    /** Inject BluetoothTile into tileMap in QSModule */
    @Binds
    @IntoMap
    @StringKey(BluetoothTile.TILE_SPEC)
    fun bindBluetoothTile(bluetoothTile: BluetoothTile): QSTileImpl<*>

    /** Inject CastTile into tileMap in QSModule */
    @Binds
    @IntoMap
    @StringKey(CastTile.TILE_SPEC)
    fun bindCastTile(castTile: CastTile): QSTileImpl<*>

    /** Inject WifiTile into tileMap in QSModule */
    @Binds @IntoMap @StringKey(WifiTile.TILE_SPEC) fun bindWifiTile(tile: WifiTile): QSTileImpl<*>

    /** Inject MobileDataTile into tileMap in QSModule */
    @Binds
    @IntoMap
    @StringKey(MobileDataTile.TILE_SPEC)
    fun bindMobileDataTile(tile: MobileDataTile): QSTileImpl<*>

    /** Inject HotspotTile into tileMap in QSModule */
    @Binds
    @IntoMap
    @StringKey(HotspotTile.TILE_SPEC)
    fun bindHotspotTile(hotspotTile: HotspotTile): QSTileImpl<*>

    /** Inject AirplaneModeTile into tileMap in QSModule */
    @Binds
    @IntoMap
    @StringKey(AirplaneModeTile.TILE_SPEC)
    fun bindAirplaneModeTile(airplaneModeTile: AirplaneModeTile): QSTileImpl<*>

    /** Inject DataSaverTile into tileMap in QSModule */
    @Binds
    @IntoMap
    @StringKey(DataSaverTile.TILE_SPEC)
    fun bindDataSaverTile(dataSaverTile: DataSaverTile): QSTileImpl<*>

    /** Inject NfcTile into tileMap in QSModule */
    @Binds @IntoMap @StringKey(NfcTile.TILE_SPEC) fun bindNfcTile(nfcTile: NfcTile): QSTileImpl<*>

    /** Inject InternetTileNewImpl into tileMap in QSModule */
    @Binds
    @IntoMap
    @StringKey(InternetTileNewImpl.TILE_SPEC)
    fun bindInternetTile(newInternetTile: InternetTileNewImpl): QSTileImpl<*>

    @Binds
    @IntoMap
    @StringKey(AIRPLANE_MODE_TILE_SPEC)
    fun provideAirplaneModeAvailabilityInteractor(
        impl: AirplaneModeTileDataInteractor
    ): QSTileAvailabilityInteractor

    @Binds
    @IntoMap
    @StringKey(DATA_SAVER_TILE_SPEC)
    fun provideDataSaverAvailabilityInteractor(
        impl: DataSaverTileDataInteractor
    ): QSTileAvailabilityInteractor

    @Binds
    @IntoMap
    @StringKey(INTERNET_TILE_SPEC)
    fun provideInternetAvailabilityInteractor(
        impl: InternetTileDataInteractor
    ): QSTileAvailabilityInteractor

    @Binds
    @IntoMap
    @StringKey(WIFI_TILE_SPEC)
    fun provideWifiAvailabilityInteractor(
        impl: WifiTileDataInteractor
    ): QSTileAvailabilityInteractor

    @Binds
    @IntoMap
    @StringKey(MOBILE_DATA_TILE_SPEC)
    fun provideMobileDataAvailabilityInteractor(
        impl: MobileDataTileDataInteractor
    ): QSTileAvailabilityInteractor

    companion object {

        const val AIRPLANE_MODE_TILE_SPEC = "airplane"
        const val DATA_SAVER_TILE_SPEC = "saver"
        const val INTERNET_TILE_SPEC = "internet"
        const val WIFI_TILE_SPEC = "wifi"
        const val MOBILE_DATA_TILE_SPEC = "cell"
        const val HOTSPOT_TILE_SPEC = "hotspot"
        const val CAST_TILE_SPEC = "cast"
        const val BLUETOOTH_TILE_SPEC = "bt"
        const val NFC_TILE_SPEC = "nfc"

        @Provides
        @IntoMap
        @StringKey(AIRPLANE_MODE_TILE_SPEC)
        fun provideAirplaneModeTileConfig(uiEventLogger: QsEventLogger): QSTileConfig =
            QSTileConfig(
                tileSpec = TileSpec.create(AIRPLANE_MODE_TILE_SPEC),
                uiConfig =
                    QSTileUIConfig.Resource(
                        iconRes = R.drawable.qs_airplane_icon_off,
                        labelRes = R.string.airplane_mode,
                    ),
                instanceId = uiEventLogger.getNewInstanceId(),
                policy = QSTilePolicy.Restricted(listOf(UserManager.DISALLOW_AIRPLANE_MODE)),
                category = TileCategory.CONNECTIVITY,
            )

        /** Inject AirplaneModeTile into tileViewModelMap in QSModule */
        @Provides
        @IntoMap
        @StringKey(AIRPLANE_MODE_TILE_SPEC)
        fun provideAirplaneModeTileViewModel(
            factory: QSTileViewModelFactory.Static<AirplaneModeTileModel>,
            mapper: AirplaneModeTileMapper,
            stateInteractor: AirplaneModeTileDataInteractor,
            userActionInteractor: AirplaneModeTileUserActionInteractor,
        ): QSTileViewModel =
            factory.create(
                TileSpec.create(AIRPLANE_MODE_TILE_SPEC),
                userActionInteractor,
                stateInteractor,
                mapper,
            )

        @Provides
        @IntoMap
        @StringKey(DATA_SAVER_TILE_SPEC)
        fun provideDataSaverTileConfig(uiEventLogger: QsEventLogger): QSTileConfig =
            QSTileConfig(
                tileSpec = TileSpec.create(DATA_SAVER_TILE_SPEC),
                uiConfig =
                    QSTileUIConfig.Resource(
                        iconRes = R.drawable.qs_data_saver_icon_off,
                        labelRes = R.string.data_saver,
                    ),
                instanceId = uiEventLogger.getNewInstanceId(),
                category = TileCategory.CONNECTIVITY,
            )

        /** Inject DataSaverTile into tileViewModelMap in QSModule */
        @Provides
        @IntoMap
        @StringKey(DATA_SAVER_TILE_SPEC)
        fun provideDataSaverTileViewModel(
            factory: QSTileViewModelFactory.Static<DataSaverTileModel>,
            mapper: DataSaverTileMapper,
            stateInteractor: DataSaverTileDataInteractor,
            userActionInteractor: DataSaverTileUserActionInteractor,
        ): QSTileViewModel =
            factory.create(
                TileSpec.create(DATA_SAVER_TILE_SPEC),
                userActionInteractor,
                stateInteractor,
                mapper,
            )

        @Provides
        @IntoMap
        @StringKey(INTERNET_TILE_SPEC)
        fun provideInternetTileConfig(uiEventLogger: QsEventLogger): QSTileConfig =
            QSTileConfig(
                tileSpec = TileSpec.create(INTERNET_TILE_SPEC),
                uiConfig =
                    QSTileUIConfig.Resource(
                        iconRes = com.android.settingslib.R.drawable.ic_wifi_3,
                        labelRes = R.string.quick_settings_internet_label,
                    ),
                instanceId = uiEventLogger.getNewInstanceId(),
                category = TileCategory.CONNECTIVITY,
            )

        /** Inject InternetTile into tileViewModelMap in QSModule */
        @Provides
        @IntoMap
        @StringKey(INTERNET_TILE_SPEC)
        fun provideInternetTileViewModel(
            factory: QSTileViewModelFactory.Static<InternetTileModel>,
            mapper: InternetTileMapper,
            stateInteractor: InternetTileDataInteractor,
            userActionInteractor: InternetTileUserActionInteractor,
            internetDetailsViewModelFactory: InternetDetailsViewModel.Factory,
        ): QSTileViewModel =
            factory.create(
                TileSpec.create(INTERNET_TILE_SPEC),
                userActionInteractor,
                stateInteractor,
                mapper,
                internetDetailsViewModelFactory.create(),
            )

        @Provides
        @IntoMap
        @StringKey(WIFI_TILE_SPEC)
        fun provideWifiTileConfig(uiEventLogger: QsEventLogger): QSTileConfig =
            QSTileConfig(
                tileSpec = TileSpec.create(WIFI_TILE_SPEC),
                uiConfig =
                    QSTileUIConfig.Resource(
                        iconRes = WifiIcons.WIFI_FULL_ICONS[4],
                        labelRes = R.string.quick_settings_wifi_label,
                    ),
                instanceId = uiEventLogger.getNewInstanceId(),
                policy = QSTilePolicy.Restricted(listOf(UserManager.DISALLOW_CHANGE_WIFI_STATE)),
                category = TileCategory.CONNECTIVITY,
            )

        @Provides
        @IntoMap
        @StringKey(WIFI_TILE_SPEC)
        fun provideWifiTileViewModel(
            factory: QSTileViewModelFactory.Static<WifiTileModel>,
            mapper: WifiTileMapper,
            dataInteractor: WifiTileDataInteractor,
            userActionInteractor: WifiTileUserActionInteractor,
            internetDetailsViewModelFactory: InternetDetailsViewModel.Factory,
        ): QSTileViewModel =
            factory.create(
                TileSpec.create(WIFI_TILE_SPEC),
                userActionInteractor,
                dataInteractor,
                mapper,
                internetDetailsViewModelFactory.create(),
            )

        @Provides
        @IntoMap
        @StringKey(MOBILE_DATA_TILE_SPEC)
        fun provideMobileDataTileConfig(uiEventLogger: QsEventLogger): QSTileConfig =
            QSTileConfig(
                tileSpec = TileSpec.create(MOBILE_DATA_TILE_SPEC),
                // TODO(479241590): Change the iconRes here to use a static "on" icon.
                uiConfig =
                    QSTileUIConfig.Resource(
                        iconRes = R.drawable.ic_cell_on,
                        labelRes = R.string.quick_settings_cellular_detail_title,
                    ),
                instanceId = uiEventLogger.getNewInstanceId(),
                category = TileCategory.CONNECTIVITY,
            )

        @Provides
        @IntoMap
        @StringKey(MOBILE_DATA_TILE_SPEC)
        fun provideMobileDataTileViewModel(
            factory: QSTileViewModelFactory.Static<MobileDataTileModel>,
            mapper: MobileDataTileMapper,
            dataInteractor: MobileDataTileDataInteractor,
            userActionInteractor: MobileDataTileUserActionInteractor,
            internetDetailsViewModelFactory: InternetDetailsViewModel.Factory,
        ): QSTileViewModel =
            factory.create(
                TileSpec.create(MOBILE_DATA_TILE_SPEC),
                userActionInteractor,
                dataInteractor,
                mapper,
                internetDetailsViewModelFactory.create(),
            )

        @Provides
        @IntoMap
        @StringKey(HOTSPOT_TILE_SPEC)
        fun provideHotspotTileConfig(uiEventLogger: QsEventLogger): QSTileConfig =
            QSTileConfig(
                tileSpec = TileSpec.create(HOTSPOT_TILE_SPEC),
                uiConfig =
                    QSTileUIConfig.Resource(
                        iconRes = R.drawable.ic_hotspot,
                        labelRes = R.string.quick_settings_hotspot_label,
                    ),
                instanceId = uiEventLogger.getNewInstanceId(),
                category = TileCategory.CONNECTIVITY,
            )

        @Provides
        @IntoMap
        @StringKey(CAST_TILE_SPEC)
        fun provideCastTileConfig(uiEventLogger: QsEventLogger): QSTileConfig =
            QSTileConfig(
                tileSpec = TileSpec.create(CAST_TILE_SPEC),
                uiConfig =
                    QSTileUIConfig.Resource(
                        iconRes = R.drawable.ic_cast,
                        labelRes = R.string.quick_settings_cast_title,
                    ),
                instanceId = uiEventLogger.getNewInstanceId(),
                category = TileCategory.CONNECTIVITY,
            )

        @Provides
        @IntoMap
        @StringKey(BLUETOOTH_TILE_SPEC)
        fun provideBluetoothTileConfig(uiEventLogger: QsEventLogger): QSTileConfig =
            QSTileConfig(
                tileSpec = TileSpec.create(BLUETOOTH_TILE_SPEC),
                uiConfig =
                    QSTileUIConfig.Resource(
                        iconRes = R.drawable.qs_bluetooth_icon_off,
                        labelRes = R.string.quick_settings_bluetooth_label,
                    ),
                instanceId = uiEventLogger.getNewInstanceId(),
                category = TileCategory.CONNECTIVITY,
            )

        @Provides
        @IntoMap
        @StringKey(NFC_TILE_SPEC)
        fun provideNfcTileConfig(uiEventLogger: QsEventLogger): QSTileConfig =
            QSTileConfig(
                tileSpec = TileSpec.create(NFC_TILE_SPEC),
                uiConfig =
                    QSTileUIConfig.Resource(
                        iconRes = R.drawable.ic_qs_nfc,
                        labelRes = R.string.quick_settings_nfc_label,
                    ),
                instanceId = uiEventLogger.getNewInstanceId(),
                category = TileCategory.CONNECTIVITY,
            )
    }
}
