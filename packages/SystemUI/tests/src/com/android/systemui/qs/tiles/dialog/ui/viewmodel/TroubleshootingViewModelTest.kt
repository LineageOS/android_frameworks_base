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

import android.net.ConnectivityManager
import android.os.fakeExecutorHandler
import android.provider.Settings.EXTRA_SUB_ID
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.ISSUE_SUBJECT_IS_CELLULAR
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.ISSUE_SUBJECT_IS_WIFI
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.KEY_ACTION_OF_PREFERENCE_UI_FOOTER
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.KEY_CLASS_NAME
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.KEY_PACKAGE_NAME
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.qs.tiles.dialog.data.repository.TroubleshootingRepository
import com.android.systemui.qs.tiles.dialog.shared.model.EntryState
import com.android.systemui.qs.tiles.dialog.shared.model.TroubleshootingServiceConnection
import com.android.systemui.qs.tiles.dialog.shared.model.TroubleshootingState
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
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
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever

@SmallTest
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class TroubleshootingViewModelTest : SysuiTestCase() {

    @Mock private lateinit var connection: TroubleshootingServiceConnection

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val troubleshootingStateFlow = MutableStateFlow(TroubleshootingState())
    private val connectionFactory = TroubleshootingServiceConnection.Factory { connection }
    private lateinit var repository: TroubleshootingRepository
    private lateinit var troubleshootingViewModel: TroubleshootingViewModel

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        repository =
            spy(
                TroubleshootingRepository(
                    context = context,
                    bgHandler = kosmos.fakeExecutorHandler,
                    userRepository = kosmos.fakeUserRepository,
                    connectivityManager = mock<ConnectivityManager>(),
                    connectionFactory = connectionFactory,
                    backgroundDispatcher = kosmos.testDispatcher,
                )
            )

        whenever(repository.uiState).thenReturn(troubleshootingStateFlow)
        troubleshootingViewModel = TroubleshootingViewModel(repository = repository)
    }

    @Test
    fun onActivated_startsListeningAndCollectsState() =
        testScope.runTest {
            val job = launch { troubleshootingViewModel.activate() }
            runCurrent()

            val newState =
                TroubleshootingState(
                    wifiState = EntryState.Data(title = "Wifi Issue", isVisible = true),
                    mobileState = EntryState.Empty,
                )
            troubleshootingStateFlow.value = newState
            runCurrent()

            assertThat(troubleshootingViewModel.uiState.value).isEqualTo(newState)

            job.cancel()
            runCurrent()
        }

    @Test
    fun getWifiTroubleshootingPageIntent_callsRepositoryWithCorrectExtra() {
        val testIntentBundle =
            android.os.Bundle().apply {
                putString(KEY_PACKAGE_NAME, "com.android.settings")
                putString(KEY_CLASS_NAME, "com.android.settings.TroubleshootingActivity")
                putString(KEY_ACTION_OF_PREFERENCE_UI_FOOTER, "com.android.net.WIFI_FIX")
            }
        whenever(
                connection.doesTroubleshootingServiceExists(
                    context,
                    kosmos.fakeUserRepository.getSelectedUserInfo().userHandle,
                )
            )
            .thenReturn(true)
        whenever(connection.getDiagnosticUiInfos())
            .thenReturn(mapOf(ISSUE_SUBJECT_IS_WIFI to testIntentBundle))

        repository.startListening()
        val result = troubleshootingViewModel.getWifiTroubleshootingPageIntent("TestSSID", 1)

        assertThat(result).isNotNull()
        assertThat(result!!.action).isEqualTo("com.android.net.WIFI_FIX")
        assertThat(result.getStringExtra("ssid")).isEqualTo("TestSSID")
    }

    @Test
    fun getMobileTroubleshootingPageIntent_callsRepositoryWithCorrectExtra() {
        val testIntentBundle =
            android.os.Bundle().apply {
                putString(KEY_PACKAGE_NAME, "com.android.settings")
                putString(KEY_CLASS_NAME, "com.android.settings.TroubleshootingActivity")
                putString(KEY_ACTION_OF_PREFERENCE_UI_FOOTER, "com.android.net.CELLULAR_FIX")
            }
        whenever(
                connection.doesTroubleshootingServiceExists(
                    context,
                    kosmos.fakeUserRepository.getSelectedUserInfo().userHandle,
                )
            )
            .thenReturn(true)
        whenever(connection.getDiagnosticUiInfos())
            .thenReturn(mapOf(ISSUE_SUBJECT_IS_CELLULAR to testIntentBundle))

        repository.startListening()
        val result = troubleshootingViewModel.getMobileTroubleshootingPageIntent(subId = 5)

        assertThat(result).isNotNull()
        assertThat(result!!.action).isEqualTo("com.android.net.CELLULAR_FIX")
        assertThat(result.getIntExtra(EXTRA_SUB_ID, -1)).isEqualTo(5)
    }
}
