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

import android.testing.TestableLooper.RunWithLooper
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.systemui.SysuiTestCase
import com.android.systemui.util.concurrency.FakeExecutor
import com.android.systemui.util.time.FakeSystemClock
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper
class DreamOverlayServiceRefactorTest : SysuiTestCase() {

    private val executor = FakeExecutor(FakeSystemClock())
    private lateinit var service: DreamOverlayServiceRefactor

    @Before
    fun setUp() {
        service = DreamOverlayServiceRefactor(context, executor)
    }

    @Test
    fun testLifecycle_initiallyCreated() {
        assertThat(service.lifecycle.currentState).isEqualTo(Lifecycle.State.INITIALIZED)
    }

    @Test
    fun testServiceCallbacks_doNotCrash() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            service.onCreate()
            service.onStart(null, 0)
            service.onEndDream()
            service.onWakeRequested()
            service.onWakeUp()
            service.onComeToFront()
            service.triggerDreamSwitcherDialog()
            service.onDestroy()
        }
    }
}
