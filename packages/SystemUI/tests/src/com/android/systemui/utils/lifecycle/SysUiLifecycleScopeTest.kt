/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.android.org/licenses/LICENSE-2.0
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
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class SysUiLifecycleScopeTest : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val lifecycleOwner = mock(LifecycleOwner::class.java)
    private val lifecycle = LifecycleRegistry(lifecycleOwner)

    @Test
    @DisableFlags(Flags.FLAG_UI_DISPATCHER_FOR_SYSUI_LIFECYCLE)
    fun testSysUiLifecycleScope_flagDisabled_returnsStandardCoroutineScope() {

        instrumentation.runOnMainSync {
            val scope = lifecycle.sysuiLifecycleScope
            val interceptor = scope.coroutineContext[ContinuationInterceptor]
            assertEquals(Dispatchers.Main.immediate, interceptor)
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_UI_DISPATCHER_FOR_SYSUI_LIFECYCLE)
    fun testSysUiLifecycleScope_flagEnabled_inTest_returnsStandardCoroutineScope() {

        instrumentation.runOnMainSync {
            val scope = lifecycle.sysuiLifecycleScope
            val interceptor = scope.coroutineContext[ContinuationInterceptor]
            assertEquals(Dispatchers.Main.immediate, interceptor)
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_UI_DISPATCHER_FOR_SYSUI_LIFECYCLE)
    fun testSysUiLifecycleScope_flagEnabled_cancelledOnDestroy() {

        instrumentation.runOnMainSync {
            lifecycle.currentState = Lifecycle.State.CREATED
            val scope = lifecycle.sysuiLifecycleScope

            assertTrue(scope.isActive)

            lifecycle.currentState = Lifecycle.State.DESTROYED
            assertFalse(scope.isActive)
        }
    }
}
