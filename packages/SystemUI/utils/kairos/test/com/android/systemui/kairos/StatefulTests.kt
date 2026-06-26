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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class StatefulTests {

    @Test
    fun testApplyStateful() = kairosTest { network ->
        var run = false
        activateSpec(network) {
            val stateful: Stateful<Int> = {
                run = true
                42
            }
            val value = stateful.applyStateful()
            assertTrue(run)
            assertEquals(42, value)
        }
        runCurrent()
    }

    @Test
    fun testApplyStatefulDeferred() = kairosTest { network ->
        var run = false
        var result: Int? = null
        activateSpec(network) {
            val stateful: Stateful<Int> = {
                run = true
                42
            }
            val deferred = stateful.applyStatefulDeferred()
            assertFalse(run)
            deferredBuildScopeAction {
                assertTrue(run)
                result = deferred.value
            }
        }
        runCurrent()
        assertEquals(42, result)
    }

    @Test
    fun testEventsApplyStatefuls() = kairosTest { network ->
        val statefuls = MutableEvents<Stateful<Events<Int>>>()
        val results = mutableListOf<Int>()
        activateSpec(network) {
            val applied: Events<Events<Int>> = statefuls.applyStatefuls()
            applied.observeBuild { innerEvents -> innerEvents.observeSync { results.add(it) } }
        }
        runCurrent()

        val emitter1 = MutableEvents<Int>()
        val emitter2 = MutableEvents<Int>()

        // Emit first stateful
        val s1: Stateful<Events<Int>> = { emitter1 }
        statefuls.emit(s1)
        runCurrent()

        emitter1.emit(1)
        runCurrent()
        assertEquals(listOf(1), results)

        // Emit second stateful
        val s2: Stateful<Events<Int>> = { emitter2 }
        statefuls.emit(s2)
        runCurrent()

        // Both emitter1 and emitter2 should be active and propagate because applyStatefuls does not
        // cancel them.
        emitter1.emit(2)
        runCurrent()
        assertEquals(listOf(1, 2), results)

        emitter2.emit(3)
        runCurrent()
        assertEquals(listOf(1, 2, 3), results)
    }

    @Test
    fun testStateApplyStatefuls() = kairosTest { network ->
        val emitter1 = MutableEvents<Int>()
        val emitter2 = MutableEvents<Int>()

        val stateful1: Stateful<State<Int>> = { emitter1.holdState(10) }
        val stateful2: Stateful<State<Int>> = { emitter2.holdState(20) }

        val trigger = MutableState<Stateful<State<Int>>>(stateful1)
        val results = mutableListOf<Int>()

        activateSpec(network) {
            val applied: State<State<Int>> = trigger.applyStatefuls()
            applied.observeBuild { innerState -> innerState.observeSync { results.add(it) } }
        }
        runCurrent()
        assertEquals(listOf(10), results)

        // Switch to stateful2
        trigger.setValue(stateful2)
        runCurrent()
        // With observeBuild, we expect 20 to NOT be missed because it uses reentered BuildScope.
        assertEquals(listOf(10, 20), results)

        // Both stateful1 and stateful2 are active and propagate.
        emitter1.emit(11)
        runCurrent()
        assertEquals(listOf(10, 20, 11), results)

        emitter2.emit(21)
        runCurrent()
        assertEquals(listOf(10, 20, 11, 21), results)
    }

    @Test
    fun testChildStateScope() = kairosTest { network ->
        val stop = MutableEvents<Unit>()
        val emitter = MutableEvents<Int>()
        val results = mutableListOf<Int>()

        activateSpec(network) {
            val deferredState = childStateScope(stop) { emitter.holdState(10) }
            deferredBuildScopeAction {
                val state = deferredState.value
                state.observeSync { results.add(it) }
            }
        }
        runCurrent()
        assertEquals(listOf(10), results)

        emitter.emit(20)
        runCurrent()
        assertEquals(listOf(10, 20), results)

        // Stop the child scope
        stop.emit(Unit)
        runCurrent()

        // Now child scope should be stopped, state should stop updating.
        emitter.emit(30)
        runCurrent()
        assertEquals(listOf(10, 20), results)
    }
}
