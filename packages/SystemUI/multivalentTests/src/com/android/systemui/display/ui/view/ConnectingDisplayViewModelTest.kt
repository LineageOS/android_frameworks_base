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

package com.android.systemui.display.ui.view

import android.platform.test.annotations.RequiresFlagsDisabled
import android.platform.test.annotations.RequiresFlagsEnabled
import android.testing.TestableLooper
import android.view.Display.DEFAULT_DISPLAY
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.app.displaylib.ExternalDisplayConnectionType
import com.android.app.displaylib.ExternalDisplayConnectionType.NOT_SPECIFIED
import com.android.server.display.feature.flags.Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT
import com.android.systemui.SysuiTestCase
import com.android.systemui.display.data.repository.KioskModeRepository
import com.android.systemui.display.domain.interactor.ConnectedDisplayInteractor.PendingDisplay
import com.android.systemui.display.domain.interactor.connectedDisplayInteractor
import com.android.systemui.display.ui.viewmodel.ConnectingDisplayViewModel
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.mainCoroutineContext
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.statusbar.phone.systemUIDialogDismissReceiverFactory
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.SecureSettings
import com.android.window.flags.Flags
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RequiresFlagsEnabled(FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class ConnectingDisplayViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val testScope = kosmos.testScope
    private val connectedDisplayInteractor = kosmos.connectedDisplayInteractor
    private val keyguardRepository = kosmos.fakeKeyguardRepository
    private val kioskModeRepository: KioskModeRepository = mock()
    private val secureSettings: SecureSettings = mock()
    private val desktopState = FakeDesktopState()

    private lateinit var underTest: ConnectingDisplayViewModel

    @Before
    fun setUp() {
        underTest =
            ConnectingDisplayViewModel(
                context = context,
                desktopState = desktopState,
                secureSettings = secureSettings,
                keyguardRepository = keyguardRepository,
                kioskModeRepository = kioskModeRepository,
                connectedDisplayInteractor = connectedDisplayInteractor,
                scope = kosmos.applicationCoroutineScope,
                coroutineContext = kosmos.mainCoroutineContext,
                bgDispatcher = kosmos.testDispatcher,
                accessibilityManagerWrapper = mock(),
                delegateFactory = mock(),
                bottomSheetDialogFactory = mock(),
                externalDisplayDialogWindowLayout = mock(),
                dialogFactory = mock(),
                dismissReceiverFactory = kosmos.systemUIDialogDismissReceiverFactory,
            )
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENABLE_EXTERNAL_DISPLAY_CONNECTION_WHILE_LOCKED)
    fun handleNewPendingDisplay_keyguardShowingInExtendedMode_ignoresDisplay() = testScope.runTest {
        val pendingDisplay = FakePendingDisplay(id = 100)
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = true
        whenever(kioskModeRepository.isInKioskMode).thenReturn(MutableStateFlow(false))
        whenever(secureSettings.getInt(anyString(), anyInt())).thenReturn(0)

        underTest.handleNewPendingDisplay(
            pendingDisplay = pendingDisplay,
            isKeyguardShowing = true,
            isInKioskMode = false,
            concurrentDisplaysInProgress = false,
        )

        assertThat(pendingDisplay.isEnabled).isNull()
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_EXTERNAL_DISPLAY_CONNECTION_WHILE_LOCKED)
    fun handleNewPendingDisplay_keyguardShowingInExtendedMode_enablesDisplay() = testScope.runTest {
        val pendingDisplay = FakePendingDisplay(id = 101)
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = true
        whenever(kioskModeRepository.isInKioskMode).thenReturn(MutableStateFlow(false))
        whenever(secureSettings.getInt(anyString(), anyInt())).thenReturn(0)

        underTest.handleNewPendingDisplay(
            pendingDisplay = pendingDisplay,
            isKeyguardShowing = true,
            isInKioskMode = false,
            concurrentDisplaysInProgress = false,
        )

        assertThat(pendingDisplay.isEnabled).isNotNull()
        assertThat(pendingDisplay.isEnabled).isTrue()
    }

    private class FakePendingDisplay(
        override val id: Int,
        override val connectionType: ExternalDisplayConnectionType = NOT_SPECIFIED,
    ) : PendingDisplay {
        var isEnabled: Boolean? = null

        override suspend fun updateConnectionPreference(
            connectionType: ExternalDisplayConnectionType
        ) {}

        override suspend fun enable() {
            isEnabled = true
        }

        override suspend fun ignore() {
            isEnabled = false
        }
    }
}
