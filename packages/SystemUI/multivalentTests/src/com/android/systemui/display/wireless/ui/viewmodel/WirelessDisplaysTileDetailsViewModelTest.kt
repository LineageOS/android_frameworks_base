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

package com.android.systemui.display.wireless.ui.viewmodel

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.app.displaylib.wireless.data.UiType
import com.android.app.displaylib.wireless.fakes.FakeWirelessDisplaysRepository
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus.CONNECTED
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus.CONNECTING
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus.DISCONNECTED
import com.android.app.displaylib.wireless.shared.model.WirelessDisplayConnectionStatus.FAILED
import com.android.systemui.SysuiTestCase
import com.android.systemui.display.wireless.data.fakeWirelessDisplaysRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import kotlinx.coroutines.Job
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class WirelessDisplaysTileDetailsViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { wirelessDisplaysTileDetailsViewModel }

    @Test
    fun onActivated_registersVisibleFullUi() =
        kosmos.runTest {
            underTest.activateIn(testScope)

            assertThat(fakeWirelessDisplaysRepository.visibleUiTypes).containsExactly(UiType.FULL)
        }

    @Test
    fun onDeactivated_unregistersVisibleFullUi() =
        kosmos.runTest {
            val activationJob = Job()
            underTest.activateIn(testScope, activationJob)

            activationJob.cancel()

            assertThat(fakeWirelessDisplaysRepository.visibleUiTypes).isEmpty()
        }

    @Test
    fun uiState_noAvailableDevices_returnsLoadingState() =
        kosmos.runTest {
            fakeWirelessDisplaysRepository.availableWirelessDisplays = emptyList()

            assertThat(underTest.uiState).isEqualTo(WirelessDisplaysTileDetailsUiState.Loading)
        }

    @Test
    fun clickOnDisplay_success_uiStateUpdatesWithConnectedState() =
        kosmos.runTest {
            val display =
                FakeWirelessDisplaysRepository.fakeTv.copy(connectionStatus = DISCONNECTED)
            fakeWirelessDisplaysRepository.availableWirelessDisplays = listOf(display)

            underTest.activateIn(testScope)
            underTest.clickOnDisplay(display)

            val state = underTest.uiState as WirelessDisplaysTileDetailsUiState.Loaded
            assertThat(state.connectedDisplays)
                .containsExactly(display.copy(connectionStatus = CONNECTED))
        }

    @Test
    fun clickOnDisplay_failure_uiStateUpdatesWithFailureState() =
        kosmos.runTest {
            val display =
                FakeWirelessDisplaysRepository.fakeTv.copy(
                    connectionStatus = DISCONNECTED,
                    isSuggested = false,
                )
            fakeWirelessDisplaysRepository.availableWirelessDisplays = listOf(display)
            fakeWirelessDisplaysRepository.forceConnectionFailures = true

            underTest.activateIn(testScope)
            underTest.clickOnDisplay(display)

            val state = underTest.uiState as WirelessDisplaysTileDetailsUiState.Loaded
            assertThat(state.otherDisplays).containsExactly(display.copy(connectionStatus = FAILED))
        }

    @Test
    fun uiState_hasConnectedAndSuggestedAndOther_returnsProperlyPartitioned() =
        kosmos.runTest {
            val connectedDisplay =
                FakeWirelessDisplaysRepository.fakeTv.copy(id = "1", connectionStatus = CONNECTED)
            val suggestedDisplay =
                FakeWirelessDisplaysRepository.fakeTv.copy(
                    id = "2",
                    connectionStatus = DISCONNECTED,
                    isSuggested = true,
                )
            val otherDisplay =
                FakeWirelessDisplaysRepository.fakeTv.copy(
                    id = "3",
                    connectionStatus = DISCONNECTED,
                    isSuggested = false,
                )

            fakeWirelessDisplaysRepository.availableWirelessDisplays =
                listOf(connectedDisplay, suggestedDisplay, otherDisplay)

            val state = underTest.uiState as WirelessDisplaysTileDetailsUiState.Loaded
            assertThat(state.connectedDisplays).containsExactly(connectedDisplay)
            assertThat(state.suggestedDisplays).containsExactly(suggestedDisplay)
            assertThat(state.otherDisplays).containsExactly(otherDisplay)
        }

    @Test
    fun clickOnDisplay_whenAlreadyConnected_doesNothing() =
        kosmos.runTest {
            val display = FakeWirelessDisplaysRepository.fakeTv.copy(connectionStatus = CONNECTED)
            fakeWirelessDisplaysRepository.availableWirelessDisplays = listOf(display)

            underTest.activateIn(testScope)
            underTest.clickOnDisplay(display)

            // Still connected, no state change
            val state = underTest.uiState as WirelessDisplaysTileDetailsUiState.Loaded
            assertThat(state.connectedDisplays).containsExactly(display)
        }

    @Test
    fun clickOnDisplay_whenConnectionInProgress_doesNothing() =
        kosmos.runTest {
            val connectingDisplay =
                FakeWirelessDisplaysRepository.fakeTv.copy(
                    id = "1",
                    connectionStatus = CONNECTING,
                    isSuggested = false,
                )
            val targetDisplay =
                FakeWirelessDisplaysRepository.fakeTablet.copy(
                    id = "2",
                    connectionStatus = DISCONNECTED,
                    isSuggested = true,
                )
            fakeWirelessDisplaysRepository.availableWirelessDisplays =
                listOf(connectingDisplay, targetDisplay)

            underTest.activateIn(testScope)
            underTest.clickOnDisplay(targetDisplay)

            val state = underTest.uiState as WirelessDisplaysTileDetailsUiState.Loaded
            assertThat(state.suggestedDisplays).containsExactly(targetDisplay)
            assertThat(state.otherDisplays).containsExactly(connectingDisplay)
        }

    @Test
    fun clickOnDisplay_previouslyFailed_clearsFailureOnNewAttempt() =
        kosmos.runTest {
            val display =
                FakeWirelessDisplaysRepository.fakeTv.copy(
                    connectionStatus = DISCONNECTED,
                    isSuggested = false,
                )
            fakeWirelessDisplaysRepository.availableWirelessDisplays = listOf(display)

            underTest.activateIn(testScope)

            // Setup: Force a failure to establish a FAILED state
            fakeWirelessDisplaysRepository.forceConnectionFailures = true
            underTest.clickOnDisplay(display)

            // Action: Click again, this time allowing success
            fakeWirelessDisplaysRepository.forceConnectionFailures = false
            underTest.clickOnDisplay(display)

            // Verify: The previous FAILED state is cleared and we connect successfully
            val state = underTest.uiState as WirelessDisplaysTileDetailsUiState.Loaded
            assertThat(state.connectedDisplays)
                .containsExactly(display.copy(connectionStatus = CONNECTED))
        }
}
