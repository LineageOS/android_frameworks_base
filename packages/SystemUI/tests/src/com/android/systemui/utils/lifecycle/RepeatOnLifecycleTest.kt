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

package com.android.systemui.utils.lifecycle

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class RepeatOnLifecycleTest : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val lifecycleOwner = mock(LifecycleOwner::class.java)
    private val lifecycle = LifecycleRegistry(lifecycleOwner)

    @Test
    @DisableFlags(Flags.FLAG_UI_DISPATCHER_FOR_SYSUI_LIFECYCLE)
    fun testRepeatOnLifecycle_flagDisabled_delegatesToAndroidX() {

        var executed = false

        val job =
            CoroutineScope(Dispatchers.Main).launch {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { executed = true }
            }

        instrumentation.runOnMainSync {
            lifecycle.currentState = Lifecycle.State.CREATED
            lifecycle.currentState = Lifecycle.State.STARTED
        }

        instrumentation.waitForIdleSync()

        assertTrue(executed)
        job.cancel()
    }

    @Test
    @EnableFlags(Flags.FLAG_UI_DISPATCHER_FOR_SYSUI_LIFECYCLE)
    fun testRepeatOnLifecycle_flagEnabled_throwsOnNonMainThread() {

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking(Dispatchers.Default) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    // Do nothing
                }
            }
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_UI_DISPATCHER_FOR_SYSUI_LIFECYCLE)
    fun testRepeatOnLifecycle_flagEnabled_runsOnMainThread() {

        var executed = false

        val job =
            CoroutineScope(Dispatchers.Main).launch {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { executed = true }
            }

        instrumentation.runOnMainSync {
            lifecycle.currentState = Lifecycle.State.CREATED
            lifecycle.currentState = Lifecycle.State.STARTED
        }

        instrumentation.waitForIdleSync()

        assertTrue(executed)
        job.cancel()
    }
}
