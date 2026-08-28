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

package com.android.systemui.screencapture.record.smallscreen.ui.viewmodel

import android.graphics.Rect
import android.view.ViewTreeObserver
import android.view.ViewTreeObserver.InternalInsetsInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.testKosmosNew
import com.android.systemui.util.time.fakeSystemClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Job
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class TouchableBoundsViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val fakeClock = kosmos.fakeSystemClock
    private val viewTreeObserver = mock<ViewTreeObserver>()
    private val captor = argumentCaptor<ViewTreeObserver.OnComputeInternalInsetsListener>()

    private fun createViewModel(
        vto: ViewTreeObserver? = viewTreeObserver
    ): TouchableBoundsViewModel {
        return TouchableBoundsViewModel(viewTreeObserver = vto, clock = fakeClock)
    }

    @Test
    fun getBoundsRegion_returnsSameRegionForSameKey() {
        val viewModel = createViewModel()

        val region1 = viewModel.getBoundsRegion(TouchableBounds.Toolbar)
        val region2 = viewModel.getBoundsRegion(TouchableBounds.Toolbar)

        assertThat(region1).isSameInstanceAs(region2)
    }

    @Test
    fun getBoundsRegion_returnsDifferentRegionsForDifferentKeys() {
        val viewModel = createViewModel()

        val toolbarRegion = viewModel.getBoundsRegion(TouchableBounds.Toolbar)
        val settingsRegion = viewModel.getBoundsRegion(TouchableBounds.Settings)

        assertThat(toolbarRegion).isNotSameInstanceAs(settingsRegion)
    }

    @Test
    fun setEmpty_clearsRegionBounds() {
        val viewModel = createViewModel()

        val toolbarRegion = viewModel.getBoundsRegion(TouchableBounds.Toolbar)
        toolbarRegion.set(0, 0, 100, 100)
        assertThat(toolbarRegion.isEmpty).isFalse()

        viewModel.setEmpty(TouchableBounds.Toolbar)

        assertThat(toolbarRegion.isEmpty).isTrue()
    }

    @Test
    fun activate_registersInsetsListener() = kosmos.runTest {
        val viewModel = createViewModel()

        viewModel.activateIn(testScope)

        verify(viewTreeObserver).addOnComputeInternalInsetsListener(any())
    }

    @Test
    fun deactivate_unregistersInsetsListener() = kosmos.runTest {
        val viewModel = createViewModel()
        val job = Job()

        viewModel.activateIn(testScope, job)
        verify(viewTreeObserver).addOnComputeInternalInsetsListener(captor.capture())

        job.cancel()

        verify(viewTreeObserver).removeOnComputeInternalInsetsListener(captor.firstValue)
    }

    @Test
    fun onComputeInternalInsets_setsTouchableInsetsRegionAndUnionsBounds() = kosmos.runTest {
        val viewModel = createViewModel()
        viewModel.activateIn(testScope)

        verify(viewTreeObserver).addOnComputeInternalInsetsListener(captor.capture())
        val listener = captor.firstValue

        viewModel.getBoundsRegion(TouchableBounds.Toolbar).set(0, 0, 100, 100)
        viewModel.getBoundsRegion(TouchableBounds.Settings).set(100, 0, 200, 100)

        // Advance clock past fillDelay (200ms)
        fakeClock.advanceTime(201)

        val inoutInfo = InternalInsetsInfo()
        listener.onComputeInternalInsets(inoutInfo)

        assertThat(inoutInfo.touchableRegion.bounds).isEqualTo(Rect(0, 0, 200, 100))
    }

    @Test
    fun onComputeInternalInsets_withinFillDelay_usesCachedBounds() = kosmos.runTest {
        val viewModel = createViewModel()
        viewModel.activateIn(testScope)

        verify(viewTreeObserver).addOnComputeInternalInsetsListener(captor.capture())
        val listener = captor.firstValue

        viewModel.getBoundsRegion(TouchableBounds.Toolbar).set(0, 0, 100, 100)

        // First computation after delay
        fakeClock.advanceTime(201)
        val inoutInfo1 = InternalInsetsInfo()
        listener.onComputeInternalInsets(inoutInfo1)
        assertThat(inoutInfo1.touchableRegion.bounds).isEqualTo(Rect(0, 0, 100, 100))

        // Modify bounds and call within fill delay (e.g. 50ms later)
        viewModel.getBoundsRegion(TouchableBounds.Settings).set(100, 0, 200, 100)
        fakeClock.advanceTime(50)

        val inoutInfo2 = InternalInsetsInfo()
        listener.onComputeInternalInsets(inoutInfo2)
        // Should still be cached bounds
        assertThat(inoutInfo2.touchableRegion.bounds).isEqualTo(Rect(0, 0, 100, 100))

        // Advance past fill delay from lastFillTimestamp (50 + 160 = 210ms > 200ms)
        fakeClock.advanceTime(160)
        val inoutInfo3 = InternalInsetsInfo()
        listener.onComputeInternalInsets(inoutInfo3)
        // Should now include updated bounds
        assertThat(inoutInfo3.touchableRegion.bounds).isEqualTo(Rect(0, 0, 200, 100))
    }

    @Test
    fun activate_whenViewTreeObserverIsNull_succeeds() = kosmos.runTest {
        val viewModel = createViewModel(vto = null)

        viewModel.activateIn(testScope)

        assertThat(viewModel.getBoundsRegion(TouchableBounds.Toolbar)).isNotNull()
    }
}
