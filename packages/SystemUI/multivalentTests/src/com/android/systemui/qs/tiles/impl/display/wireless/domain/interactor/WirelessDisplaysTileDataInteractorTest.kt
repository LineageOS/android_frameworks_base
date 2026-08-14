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
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.app.displaylib.wireless.shared.model.WirelessDisplay
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus.CONNECTED
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus.DISCONNECTED
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayType
import com.android.app.displaylib.wireless.shared.model.WirelessDisplaysUiType
import com.android.systemui.SysuiTestCase
import com.android.systemui.display.wireless.data.fakeWirelessDisplaysRepository
import com.android.systemui.display.wireless.shared.WirelessConnectedDisplays
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.qs.tiles.base.domain.model.DataUpdateTrigger
import com.android.systemui.qs.tiles.impl.display.wireless.domain.model.WirelessDisplaysTileModel
import com.android.systemui.qs.tiles.impl.display.wireless.domain.wirelessDisplaysTileDataInteractor
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class WirelessDisplaysTileDataInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { wirelessDisplaysTileDataInteractor }

    @Test
    fun tileData_withoutFlowCollection_doesNotRegisterVisibleUi() = kosmos.runTest {
        getTileDataFlow()

        assertThat(fakeWirelessDisplaysRepository.visibleUiTypes).isEmpty()
    }

    @Test
    fun tileData_whenFlowCollectionStarts_registerVisibleUi() = kosmos.runTest {
        collectLastValue(getTileDataFlow())

        assertThat(fakeWirelessDisplaysRepository.visibleUiTypes)
            .containsExactly(WirelessDisplaysUiType.MINIMAL)
    }

    @Test
    fun tileData_whenFlowCollectionStops_unregistersVisibleUi() = kosmos.runTest {
        collectLastValue(getTileDataFlow())

        testScope.backgroundScope.cancel()

        assertThat(fakeWirelessDisplaysRepository.visibleUiTypes).isEmpty()
    }

    @Test
    fun tileData_noDevices_emitsFalse() = kosmos.runTest {
        setWirelessDisplays()

        val model by collectLastValue(getTileDataFlow())

        assertThat(model)
            .isEqualTo(WirelessDisplaysTileModel(isAnyWirelessDisplayConnected = false))
    }

    @Test
    fun tileData_noConnectedDevices_emitsFalse() = kosmos.runTest {
        setWirelessDisplays(DISCONNECTED, DISCONNECTED, DISCONNECTED)

        val model by collectLastValue(getTileDataFlow())

        assertThat(model)
            .isEqualTo(WirelessDisplaysTileModel(isAnyWirelessDisplayConnected = false))
    }

    @Test
    fun tileData_oneConnectedDevice_emitsTrue() = kosmos.runTest {
        setWirelessDisplays(DISCONNECTED, CONNECTED, DISCONNECTED)

        val model by collectLastValue(getTileDataFlow())

        assertThat(model).isEqualTo(WirelessDisplaysTileModel(isAnyWirelessDisplayConnected = true))
    }

    @Test
    fun tileData_multipleConnectedDevices_emitsTrue() = kosmos.runTest {
        setWirelessDisplays(CONNECTED, CONNECTED, CONNECTED)

        val model by collectLastValue(getTileDataFlow())

        assertThat(model).isEqualTo(WirelessDisplaysTileModel(isAnyWirelessDisplayConnected = true))
    }

    @Test
    fun tileData_connectedDevice_thenNoConnectedDevice_emitsFalse() = kosmos.runTest {
        setWirelessDisplays(DISCONNECTED, CONNECTED, DISCONNECTED)

        val model by collectLastValue(getTileDataFlow())
        setWirelessDisplays(DISCONNECTED, DISCONNECTED, DISCONNECTED)

        assertThat(model)
            .isEqualTo(WirelessDisplaysTileModel(isAnyWirelessDisplayConnected = false))
    }

    @Test
    @DisableFlags(WirelessConnectedDisplays.FLAG_NAME)
    fun availability_flagDisabled_emitsFalse() = kosmos.runTest {
        val availability by collectLastValue(getAvailabilityFlow())

        assertThat(availability).isFalse()
    }

    @Test
    @EnableFlags(WirelessConnectedDisplays.FLAG_NAME)
    fun availability_flagEnabled_emitsTrue() = kosmos.runTest {
        val availability by collectLastValue(underTest.availability(UserHandle.CURRENT))

        assertThat(availability).isTrue()
    }

    private fun Kosmos.getTileDataFlow(): Flow<WirelessDisplaysTileModel> =
        underTest.tileData(UserHandle.CURRENT, flowOf(DataUpdateTrigger.InitialRequest))

    private fun Kosmos.setWirelessDisplays(
        vararg connectionStatuses: WirelessDisplayConnectionStatus
    ) {
        fakeWirelessDisplaysRepository.availableWirelessDisplays =
            connectionStatuses.mapIndexed { index, status ->
                val types = WirelessDisplayType.entries
                WirelessDisplay(
                    id = index.toString(),
                    name = index.toString(),
                    connectionStatus = status,
                    type = types[index % types.size],
                    isSuggested = index % 2 == 0,
                )
            }
    }

    private fun Kosmos.getAvailabilityFlow(): Flow<Boolean> =
        underTest.availability(UserHandle.CURRENT)
}
