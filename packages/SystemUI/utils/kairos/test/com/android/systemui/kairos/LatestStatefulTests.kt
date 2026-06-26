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
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class LatestStatefulTests {

    @Test
    fun testEventsApplyLatestStateful() = kairosTest { network ->
        val statefuls = MutableEvents<Stateful<Events<Int>>>()
        val results = mutableListOf<Int>()

        var emitter1Active = false
        var emitter2Active = false

        var emitter1: Events<Int>? = null
        var emitter2: Events<Int>? = null

        activateSpec(network) {
            emitter1 = events {
                emitter1Active = true
                try {
                    awaitCancellation()
                } finally {
                    emitter1Active = false
                }
            }

            emitter2 = events {
                emitter2Active = true
                try {
                    awaitCancellation()
                } finally {
                    emitter2Active = false
                }
            }

            val applied = statefuls.applyLatestStateful().flatten()
            applied.observeSync { results.add(it) }
        }
        runCurrent()

        // Emit first stateful
        val s1: Stateful<Events<Int>> = { emitter1!! }
        statefuls.emit(s1)
        runCurrent()
        assertTrue(emitter1Active)
        assertFalse(emitter2Active)

        // Emit second stateful
        val s2: Stateful<Events<Int>> = { emitter2!! }
        statefuls.emit(s2)
        runCurrent()
        // emitter1 should be deactivated because applyLatestStateful cancels the previous scope
        assertFalse(emitter1Active)
        assertTrue(emitter2Active)
    }

    @Test
    fun testStateApplyLatestStateful() = kairosTest { network ->
        val emitter1 = MutableEvents<Int>()
        val emitter2 = MutableEvents<Int>()

        val stateful1: Stateful<State<Int>> = { emitter1.holdState(10) }
        val stateful2: Stateful<State<Int>> = { emitter2.holdState(20) }

        val trigger = MutableState<Stateful<State<Int>>>(stateful1)
        val results = mutableListOf<Int>()

        activateSpec(network) {
            val applied = trigger.applyLatestStateful().flatten()
            applied.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf(10), results)

        // Switch to stateful2
        trigger.setValue(stateful2)
        runCurrent()
        assertEquals(listOf(10, 20), results)

        emitter1.emit(11)
        runCurrent()
        assertEquals(listOf(10, 20), results) // 11 should NOT propagate

        emitter2.emit(21)
        runCurrent()
        assertEquals(listOf(10, 20, 21), results) // 21 SHOULD propagate
    }

    @Test
    fun testEventsMapLatestStateful() = kairosTest { network ->
        val trigger = MutableEvents<Int>()
        val results = mutableListOf<Int>()

        var emitter1Active = false
        var emitter2Active = false

        var emitter1: Events<Int>? = null
        var emitter2: Events<Int>? = null

        activateSpec(network) {
            emitter1 = events {
                emitter1Active = true
                try {
                    awaitCancellation()
                } finally {
                    emitter1Active = false
                }
            }

            emitter2 = events {
                emitter2Active = true
                try {
                    awaitCancellation()
                } finally {
                    emitter2Active = false
                }
            }

            val mapped =
                trigger.mapLatestStateful { value ->
                    if (value == 1) {
                        emitter1!!.holdState(10)
                    } else {
                        emitter2!!.holdState(20)
                    }
                }

            // mapped is Events<State<Int>>.
            // Use observeBuild to avoid capturing buildScope and resolve "dead now" issue.
            mapped.observeBuild { state -> state.observeSync { results.add(it) } }
        }
        runCurrent()

        // Emit 1 to trigger first map
        trigger.emit(1)
        runCurrent()

        assertTrue(emitter1Active)
        assertFalse(emitter2Active)
        assertEquals(listOf(10), results)

        // Emit 2 to trigger second map
        trigger.emit(2)
        runCurrent()

        assertFalse(emitter1Active)
        assertTrue(emitter2Active)
        assertEquals(listOf(10, 20), results)
    }

    @Test
    fun testEventsFlatMapLatestStateful() = kairosTest { network ->
        val trigger = MutableEvents<Int>()
        val results = mutableListOf<Int>()

        var emitter1Active = false
        var emitter2Active = false

        var emitter1: Events<Int>? = null
        var emitter2: Events<Int>? = null

        activateSpec(network) {
            emitter1 = events {
                emitter1Active = true
                try {
                    awaitCancellation()
                } finally {
                    emitter1Active = false
                }
            }

            emitter2 = events {
                emitter2Active = true
                try {
                    awaitCancellation()
                } finally {
                    emitter2Active = false
                }
            }

            val mapped =
                trigger.flatMapLatestStateful { value ->
                    if (value == 1) {
                        emitter1!!.holdState(10).changes
                    } else {
                        emitter2!!.holdState(20).changes
                    }
                }

            mapped.observeSync { results.add(it) }
        }
        runCurrent()

        // Emit 1
        trigger.emit(1)
        runCurrent()

        assertTrue(emitter1Active)
        assertFalse(emitter2Active)
        // No initial value because we use .changes
        assertEquals(emptyList<Int>(), results)

        // Emit 2 to trigger switch
        trigger.emit(2)
        runCurrent()

        assertFalse(emitter1Active)
        assertTrue(emitter2Active)
        assertEquals(emptyList<Int>(), results)
    }

    @Test
    fun testEventsHoldLatestStateful() = kairosTest { network ->
        val statefuls = MutableEvents<Stateful<Int>>()
        val results = mutableListOf<Int>()

        activateSpec(network) {
            val held = statefuls.holdLatestStateful(statefully { 10 })
            held.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf(10), results) // Initial value

        statefuls.emit(statefully { 20 })
        runCurrent()
        assertEquals(listOf(10, 20), results)
    }
}
