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

package com.android.systemui.qs.tiles.dialog.ui.viewmodel

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.testScope
import com.android.systemui.qs.tiles.dialog.data.repository.TroubleshootingRepository
import com.android.systemui.qs.tiles.dialog.shared.model.EntryState
import com.android.systemui.qs.tiles.dialog.shared.model.NetworkTroubleshootingExtra
import com.android.systemui.qs.tiles.dialog.shared.model.TroubleshootingState
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever

@SmallTest
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class TroubleshootingViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope

    @Mock private lateinit var repository: TroubleshootingRepository

    private val repositoryFlow = MutableStateFlow(TroubleshootingState())

    private lateinit var troubleshootingViewModel: TroubleshootingViewModel

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)

        whenever(repository.uiState).thenReturn(repositoryFlow)

        troubleshootingViewModel = TroubleshootingViewModel(repository = repository)
    }

    @Test
    fun onActivated_startsListeningAndCollectsState() =
        testScope.runTest {
            val job = launch { troubleshootingViewModel.activate() }
            runCurrent()

            verify(repository).startListening()

            val newState =
                TroubleshootingState(
                    wifiState = EntryState.Data(title = "Wifi Issue", isVisible = true),
                    mobileState = EntryState.Empty,
                )
            repositoryFlow.value = newState
            runCurrent()

            assertThat(troubleshootingViewModel.uiState.value).isEqualTo(newState)

            job.cancel()
            runCurrent()

            verify(repository).stopListening()
        }

    @Test
    fun getWifiTroubleshootingPageIntent_callsRepositoryWithCorrectExtra() {
        val testIntent = Intent("ACTION_TEST_WIFI")
        val ssid = "TestSSID"
        val networkId = 1
        whenever(repository.getTroubleshootingIntent(any())).thenReturn(testIntent)

        val result = troubleshootingViewModel.getWifiTroubleshootingPageIntent(ssid, networkId)

        verify(repository)
            .getTroubleshootingIntent(
                NetworkTroubleshootingExtra.Wifi(ssid = ssid, networkId = networkId)
            )
        assertThat(result).isEqualTo(testIntent)
    }

    @Test
    fun getMobileTroubleshootingPageIntent_callsRepositoryWithCorrectExtra() {
        val testIntent = Intent("ACTION_TEST_MOBILE")
        val subId = 1
        whenever(repository.getTroubleshootingIntent(any())).thenReturn(testIntent)

        val result = troubleshootingViewModel.getMobileTroubleshootingPageIntent(subId)

        verify(repository).getTroubleshootingIntent(NetworkTroubleshootingExtra.Cellular(subId))
        assertThat(result).isEqualTo(testIntent)
    }
}
