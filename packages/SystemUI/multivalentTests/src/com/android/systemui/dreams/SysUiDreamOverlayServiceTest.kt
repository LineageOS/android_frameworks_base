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

package com.android.systemui.dreams

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.testKosmos
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class SysUiDreamOverlayServiceTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private val Kosmos.delegate by Fixture { mock<SysUiDreamOverlayDelegate>() }
    private val Kosmos.underTest by Fixture {
        SysUiDreamOverlayService(executor = fakeExecutor, delegate = delegate)
    }

    @Test
    fun onCreate_forwardsToDelegate() = kosmos.runTest {
        underTest.onCreate()

        verify(delegate).onCreate()
    }

    @Test
    fun onEndDream_forwardsToDelegate() = kosmos.runTest {
        underTest.onEndDream()

        verify(delegate).onEndDream()
    }

    @Test
    fun onWakeRequested_forwardsToDelegate() = kosmos.runTest {
        underTest.onWakeRequested()

        verify(delegate).onWakeRequested()
    }

    @Test
    fun onWakeUp_forwardsToDelegate() = kosmos.runTest {
        underTest.onWakeUp()

        verify(delegate).onWakeUp()
    }

    @Test
    fun onComeToFront_forwardsToDelegate() = kosmos.runTest {
        underTest.onComeToFront()

        verify(delegate).onComeToFront()
    }

    @Test
    fun triggerDreamSwitcherDialog_forwardsToDelegate() = kosmos.runTest {
        underTest.triggerDreamSwitcherDialog()

        verify(delegate).triggerDreamSwitcherDialog()
    }

    @Test
    fun onDestroy_forwardsToDelegate() = kosmos.runTest {
        underTest.onDestroy()

        verify(delegate).onDestroy()
    }
}
