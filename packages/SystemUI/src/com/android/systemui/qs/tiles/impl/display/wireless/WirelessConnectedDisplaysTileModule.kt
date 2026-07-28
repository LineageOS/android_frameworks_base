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

package com.android.systemui.qs.tiles.impl.display.wireless

import com.android.systemui.display.wireless.ui.viewmodel.WirelessDisplaysTileDetailsViewModel
import com.android.systemui.qs.QsEventLogger
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.shared.model.TileCategory
import com.android.systemui.qs.tiles.base.domain.interactor.QSTileAvailabilityInteractor
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfig
import com.android.systemui.qs.tiles.base.shared.model.QSTileUIConfig
import com.android.systemui.qs.tiles.base.ui.viewmodel.QSTileViewModel
import com.android.systemui.qs.tiles.base.ui.viewmodel.QSTileViewModelFactory
import com.android.systemui.qs.tiles.impl.display.wireless.domain.interactor.WirelessDisplaysTileDataInteractor
import com.android.systemui.qs.tiles.impl.display.wireless.domain.interactor.WirelessDisplaysTileUserActionInteractor
import com.android.systemui.qs.tiles.impl.display.wireless.domain.model.WirelessDisplaysTileModel
import com.android.systemui.qs.tiles.impl.display.wireless.ui.mapper.WirelessDisplaysTileMapper
import com.android.systemui.res.R
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey

@Module
interface WirelessConnectedDisplaysTileModule {
    @Binds
    @IntoMap
    @StringKey(TILE_SPEC)
    fun provideAvailabilityInteractor(
        impl: WirelessDisplaysTileDataInteractor
    ): QSTileAvailabilityInteractor

    companion object {
        private const val TILE_SPEC = "wireless_connected_displays"

        @Provides
        @IntoMap
        @StringKey(TILE_SPEC)
        fun provideTileConfig(uiEventLogger: QsEventLogger): QSTileConfig {
            return QSTileConfig(
                tileSpec = TileSpec.create(TILE_SPEC),
                uiConfig =
                    QSTileUIConfig.Resource(
                        iconRes = R.drawable.ic_wireless_connected_displays,
                        labelRes = R.string.quick_settings_wireless_connected_displays_label,
                    ),
                instanceId = uiEventLogger.getNewInstanceId(),
                category = TileCategory.DISPLAY,
            )
        }

        @Provides
        @IntoMap
        @StringKey(TILE_SPEC)
        fun provideTileViewModel(
            factory: QSTileViewModelFactory.Static<WirelessDisplaysTileModel>,
            mapper: WirelessDisplaysTileMapper,
            stateInteractor: WirelessDisplaysTileDataInteractor,
            userActionInteractor: WirelessDisplaysTileUserActionInteractor,
            detailsViewModelFactory: WirelessDisplaysTileDetailsViewModel.Factory,
        ): QSTileViewModel {
            return factory.create(
                TileSpec.create(TILE_SPEC),
                userActionInteractor,
                stateInteractor,
                mapper,
                detailsViewModelFactory.create(),
            )
        }
    }
}
