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

package com.android.systemui.keyguard.ui.viewmodel

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.keyguard.ui.composable.DeviceEntryOverlay
import com.android.systemui.keyguard.ui.composable.OverlayWindowState
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class DeviceEntryWindowViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos()

    private class FakeOverlay(
        override val order: Int,
        initialShouldAdd: Boolean = false,
        initialShouldConsume: Boolean = false,
    ) : DeviceEntryOverlay {
        val windowStateFlow =
            MutableStateFlow(
                OverlayWindowState(
                    shouldAddWindow = initialShouldAdd,
                    shouldConsumeTouches = initialShouldConsume,
                )
            )

        override val windowState = windowStateFlow

        override val viewModelFactory: DeviceEntryOverlayViewModel.Factory
            get() = TODO("Not needed for test")

        @Composable
        override fun Content(
            modifier: Modifier,
            viewModel: DeviceEntryOverlayViewModel,
            coroutineContext: CoroutineContext,
            onHideOverlayFinished: () -> Unit,
        ) {}

        fun updateState(shouldAddWindow: Boolean, shouldConsumeTouches: Boolean) {
            windowStateFlow.value =
                OverlayWindowState(
                    shouldAddWindow = shouldAddWindow,
                    shouldConsumeTouches = shouldConsumeTouches,
                )
        }
    }

    @Test
    fun overlaysAreSortedByOrder() = kosmos.runTest {
        val overlay1 = FakeOverlay(order = 10)
        val overlay2 = FakeOverlay(order = 2)
        val overlay3 = FakeOverlay(order = 5)

        val underTest =
            DeviceEntryWindowViewModel(
                applicationScope = testScope.backgroundScope,
                overlaysSet = setOf(overlay1, overlay2, overlay3),
            )

        assertThat(underTest.overlays).containsExactly(overlay2, overlay3, overlay1).inOrder()
    }

    @Test
    fun windowState_whenAllOverlaysFalse_shouldAddWindowAndConsumeTouchesAreFalse() =
        kosmos.runTest {
            val overlay1 = FakeOverlay(order = 1, initialShouldAdd = false)
            val overlay2 = FakeOverlay(order = 2, initialShouldAdd = false)

            val underTest =
                DeviceEntryWindowViewModel(
                    applicationScope = testScope.backgroundScope,
                    overlaysSet = setOf(overlay1, overlay2),
                )

            val windowState by testScope.collectLastValue(underTest.windowState)
            assertThat(windowState?.shouldAddWindow).isFalse()
            assertThat(windowState?.shouldConsumeTouches).isFalse()
        }

    @Test
    fun windowState_whenAnyOverlayRequestsAddWindow_shouldAddWindowIsTrue() = kosmos.runTest {
        val overlay1 = FakeOverlay(order = 1, initialShouldAdd = false)
        val overlay2 = FakeOverlay(order = 2, initialShouldAdd = false)

        val underTest =
            DeviceEntryWindowViewModel(
                applicationScope = testScope.backgroundScope,
                overlaysSet = setOf(overlay1, overlay2),
            )

        val windowState by testScope.collectLastValue(underTest.windowState)
        assertThat(windowState?.shouldAddWindow).isFalse()

        overlay2.updateState(shouldAddWindow = true, shouldConsumeTouches = false)
        assertThat(windowState?.shouldAddWindow).isTrue()
        assertThat(windowState?.shouldConsumeTouches).isFalse()

        overlay2.updateState(shouldAddWindow = false, shouldConsumeTouches = false)
        assertThat(windowState?.shouldAddWindow).isFalse()
    }

    @Test
    fun windowState_touchConsumeRequiresBothAddWindowAndConsumeTouchesTrue() = kosmos.runTest {
        val overlay = FakeOverlay(order = 1, initialShouldAdd = false, initialShouldConsume = false)

        val underTest =
            DeviceEntryWindowViewModel(
                applicationScope = testScope.backgroundScope,
                overlaysSet = setOf(overlay),
            )

        val windowState by testScope.collectLastValue(underTest.windowState)
        assertThat(windowState?.shouldConsumeTouches).isFalse()

        // Touch consume requested, but addWindow is false -> should not consume
        overlay.updateState(shouldAddWindow = false, shouldConsumeTouches = true)
        assertThat(windowState?.shouldConsumeTouches).isFalse()

        // Both addWindow and consume touches are true -> should consume
        overlay.updateState(shouldAddWindow = true, shouldConsumeTouches = true)
        assertThat(windowState?.shouldConsumeTouches).isTrue()
    }

    @Test
    fun windowState_emitsCombinedState() = kosmos.runTest {
        val overlay = FakeOverlay(order = 1, initialShouldAdd = false, initialShouldConsume = false)

        val underTest =
            DeviceEntryWindowViewModel(
                applicationScope = testScope.backgroundScope,
                overlaysSet = setOf(overlay),
            )

        val windowState by testScope.collectLastValue(underTest.windowState)
        assertThat(windowState?.shouldAddWindow).isFalse()
        assertThat(windowState?.shouldConsumeTouches).isFalse()

        overlay.updateState(shouldAddWindow = true, shouldConsumeTouches = true)

        assertThat(windowState?.shouldAddWindow).isTrue()
        assertThat(windowState?.shouldConsumeTouches).isTrue()
    }

    @Test
    fun windowState_touchConsumeOnlyTrueWhenActiveOverlayConsumes() = kosmos.runTest {
        val nonConsumingOverlay =
            FakeOverlay(order = 1, initialShouldAdd = true, initialShouldConsume = false)
        val consumingOverlay =
            FakeOverlay(order = 2, initialShouldAdd = false, initialShouldConsume = true)

        val underTest =
            DeviceEntryWindowViewModel(
                applicationScope = testScope.backgroundScope,
                overlaysSet = setOf(nonConsumingOverlay, consumingOverlay),
            )

        val windowState by testScope.collectLastValue(underTest.windowState)
        assertThat(windowState?.shouldAddWindow).isTrue()
        assertThat(windowState?.shouldConsumeTouches).isFalse()

        // Activate consuming overlay -> shouldConsumeTouches becomes true
        consumingOverlay.updateState(shouldAddWindow = true, shouldConsumeTouches = true)
        assertThat(windowState?.shouldConsumeTouches).isTrue()

        // Deactivate consuming overlay -> shouldConsumeTouches reverts to false
        consumingOverlay.updateState(shouldAddWindow = false, shouldConsumeTouches = true)
        assertThat(windowState?.shouldConsumeTouches).isFalse()
    }
}
