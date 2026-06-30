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

package com.android.systemui.kairos

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class DeferredTests {

    @get:Rule val globalTimeout = Timeout(5, TimeUnit.SECONDS)

    @Test
    fun testDeferredStateScope() = kairosTest { network ->
        var run = false
        var result: Int? = null
        activateSpec(network) {
            val deferred = deferredStateScope {
                run = true
                10
            }
            assertFalse(run)
            deferredBuildScopeAction {
                assertTrue(run)
                result = deferred.value
            }
        }
        runCurrent()
        assertEquals(10, result)
    }

    @Test
    fun testDeferredBuildScope() = kairosTest { network ->
        var run = false
        var result: Int? = null
        activateSpec(network) {
            val deferred = deferredBuildScope {
                run = true
                20
            }
            assertFalse(run)
            deferredBuildScopeAction {
                assertTrue(run)
                result = deferred.value
            }
        }
        runCurrent()
        assertEquals(20, result)
    }

    @Test
    fun testHoldStateDeferred() = kairosTest { network ->
        val emitter = MutableEvents<Int>()
        var observed: Int? = null
        activateSpec(network) {
            val deferredInit = deferredStateScope { 100 }
            val state = emitter.holdStateDeferred(deferredInit)
            state.observeSync { observed = it }
        }
        runCurrent()
        assertEquals(100, observed) // Initial value from deferred

        emitter.emit(200)
        runCurrent()
        assertEquals(200, observed)
    }

    @Test
    fun testFoldStateDeferred() = kairosTest { network ->
        val emitter = MutableEvents<Int>()
        var observed: Int? = null
        activateSpec(network) {
            val deferredInit = deferredStateScope { 50 }
            val state = emitter.foldStateDeferred(deferredInit) { value, acc -> acc + value }
            state.observeSync { observed = it }
        }
        runCurrent()
        assertEquals(50, observed) // Initial value

        emitter.emit(10)
        runCurrent()
        assertEquals(60, observed)

        emitter.emit(20)
        runCurrent()
        assertEquals(80, observed)
    }

    @Test
    fun testRecursiveLoopTimeout() =
        kairosTest(timeout = 5.seconds) { network ->
            println("=== TEST START ===")

            val emitterA = MutableEvents<Events<Unit>>()
            var switchA: Events<Unit>? = null

            activateSpec(network) {
                val stateA = emitterA.holdState(emptyEvents)
                val sA = stateA.switchEventsPromptly()
                switchA = sA

                // Observe switchA to activate it
                sA.observeSync { println("=== OBSERVED A ===") }
            }

            println("=== BEFORE RUN CURRENT 1 ===")
            runCurrent()

            println("=== EMITTING CYCLE EVENTS ===")
            // Establish the self-loop dynamically
            emitterA.emit(switchA!!)

            println("=== BEFORE RUN CURRENT 2 ===")
            runCurrent()
            println("=== TEST END ===")
        }
}
