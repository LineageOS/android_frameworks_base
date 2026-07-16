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

package com.android.systemui.qs.tiles.impl.display.wireless.domain.interactor

import android.os.UserHandle
import androidx.compose.runtime.snapshotFlow
import com.android.app.displaylib.wireless.domain.WirelessDisplaysInteractor
import com.android.app.displaylib.wireless.shared.model.WirelessDisplaysUiType
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.wireless.shared.WirelessConnectedDisplays
import com.android.systemui.qs.tiles.base.domain.interactor.QSTileDataInteractor
import com.android.systemui.qs.tiles.base.domain.model.DataUpdateTrigger
import com.android.systemui.qs.tiles.impl.display.wireless.domain.model.WirelessDisplaysTileModel
import com.android.systemui.util.compose.state.SnapshotFlowBuilder
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart

class WirelessDisplaysTileDataInteractor
@Inject
constructor(
    private val interactor: WirelessDisplaysInteractor,
    @param:Background private val snapshotFlowBuilder: SnapshotFlowBuilder,
) : QSTileDataInteractor<WirelessDisplaysTileModel> {

    override fun tileData(
        user: UserHandle,
        triggers: Flow<DataUpdateTrigger>,
    ): Flow<WirelessDisplaysTileModel> {
        return snapshotFlowBuilder
            .snapshotFlow { interactor.isAnyWirelessDisplayConnected }
            .map { WirelessDisplaysTileModel(isAnyWirelessDisplayConnected = it) }
            .onStart { interactor.registerVisibleUi(WirelessDisplaysUiType.MINIMAL) }
            .onCompletion { interactor.unregisterVisibleUi(WirelessDisplaysUiType.MINIMAL) }
    }

    override fun availability(user: UserHandle): Flow<Boolean> {
        return flowOf(WirelessConnectedDisplays.isEnabled)
    }
}
