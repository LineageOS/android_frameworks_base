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

package com.android.systemui.qs.panels.domain.interactor

import com.android.systemui.kosmos.Kosmos
import com.android.systemui.plugins.qs.QSTile
import com.android.systemui.qs.pipeline.shared.QSPipelineFlagsRepository
import com.android.systemui.qs.qsTileFactory
import com.android.systemui.qs.tileimpl.LegacyQSFactoryImpl
import org.mockito.kotlin.mock

var Kosmos.fakeLegacyQsFactory: LegacyQSFactoryImpl by
    Kosmos.Fixture {
        object : LegacyQSFactoryImpl({ mock() }, { mock() }, emptyMap()) {
            override fun createTile(tileSpec: String): QSTile? {
                // Delegates to whatever FakeQSFactory the test configured
                return qsTileFactory.createTile(tileSpec)
            }
        }
    }

val Kosmos.tilesAvailabilityInteractor by
    Kosmos.Fixture {
        TilesAvailabilityInteractor(
            newTilesAvailabilityInteractor,
            fakeLegacyQsFactory,
            QSPipelineFlagsRepository(),
        )
    }
