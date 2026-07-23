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

package com.android.systemui.qs.tiles.dialog.data.repository

import android.content.pm.UserInfo
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.UserHandle
import android.os.fakeExecutorHandler
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.ISSUE_SUBJECT_IS_WIFI
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.KEY_ACTION_OF_PREFERENCE_UI_FOOTER
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.KEY_CLASS_NAME
import com.android.settingslib.interfaces.troubleshooting.ITroubleshootingInfoProviderService.KEY_PACKAGE_NAME
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.qs.tiles.dialog.shared.model.EntryState
import com.android.systemui.qs.tiles.dialog.shared.model.NetworkTroubleshootingExtra
import com.android.systemui.qs.tiles.dialog.shared.model.TroubleshootingServiceConnection
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class TroubleshootingRepositoryTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val fakeUserRepository = kosmos.fakeUserRepository

    @Mock private lateinit var connectivityManager: ConnectivityManager
    @Mock private lateinit var connection: TroubleshootingServiceConnection

    private val mockConnectionFactory = TroubleshootingServiceConnection.Factory { connection }
    private lateinit var troubleshootingRepository: TroubleshootingRepository

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)

        runBlocking {
            val userInfo = UserInfo(0, "TestUser", 0)
            fakeUserRepository.setUserInfos(listOf(userInfo))
            fakeUserRepository.setSelectedUserInfo(userInfo)
        }

        whenever(connection.doesTroubleshootingServiceExists(any(), any())).thenReturn(true)

        troubleshootingRepository =
            TroubleshootingRepository(
                context = context,
                bgHandler = kosmos.fakeExecutorHandler,
                userRepository = fakeUserRepository,
                connectivityManager = connectivityManager,
                connectionFactory = mockConnectionFactory,
                backgroundDispatcher = kosmos.testDispatcher,
            )
    }

    @Test
    fun startListening_serviceExists_bindsServiceWithCorrectUser() {
        troubleshootingRepository.startListening()

        verify(connection).bindService(eq(context), eq(UserHandle.of(0)))
    }

    @Test
    fun stopListening_unbindsServiceAndClearsState() {
        troubleshootingRepository.startListening()

        troubleshootingRepository.stopListening()

        verify(connection).unbindService(context)
        assertThat(troubleshootingRepository.uiState.value.wifiState)
            .isInstanceOf(EntryState.Empty::class.java)
        assertThat(troubleshootingRepository.uiState.value.mobileState)
            .isInstanceOf(EntryState.Empty::class.java)
    }

    @Test
    fun getTroubleshootingIntent_wifi_returnsPopulatedIntent() {
        val bundle =
            Bundle().apply {
                putString(KEY_PACKAGE_NAME, "com.android.settings")
                putString(KEY_CLASS_NAME, "com.android.settings.TroubleActivity")
                putString(KEY_ACTION_OF_PREFERENCE_UI_FOOTER, "com.android.settings.ACTION")
            }
        whenever(connection.getDiagnosticUiInfos())
            .thenReturn(mapOf(ISSUE_SUBJECT_IS_WIFI to bundle))
        troubleshootingRepository.startListening()

        val extra = NetworkTroubleshootingExtra.Wifi(ssid = "TestSSID", networkId = 123)
        val intent = troubleshootingRepository.getTroubleshootingIntent(extra)

        assertThat(intent).isNotNull()
        assertThat(intent?.action).isEqualTo("com.android.settings.ACTION")
        assertThat(intent?.getStringExtra("ssid")).isEqualTo("TestSSID")
        assertThat(intent?.getIntExtra("network_id", -1)).isEqualTo(123)
        assertThat(intent?.component?.packageName).isEqualTo("com.android.settings")
    }
}
