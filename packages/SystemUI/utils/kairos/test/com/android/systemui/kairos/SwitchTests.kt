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
import kotlinx.coroutines.DisposableHandle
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
class SwitchTests {

    @Test
    fun switchEvents_functionality() = kairosTest { network ->
        val eventsA = MutableEvents<Int>()
        val eventsB = MutableEvents<Int>()
        val state = MutableState<Events<Int>>(eventsA)
        val switched = state.switchEvents()

        val results = mutableListOf<Int>()
        activateSpec(network) { switched.observeSync { results.add(it) } }
        runCurrent()

        eventsA.emit(1)
        runCurrent()
        assertEquals(listOf(1), results)

        state.setValue(eventsB)
        runCurrent()

        eventsA.emit(2)
        runCurrent()
        assertEquals(listOf(1), results)

        eventsB.emit(3)
        runCurrent()
        assertEquals(listOf(1, 3), results)
    }

    @Test
    fun switchEvents_prompt_vs_deferred() = kairosTest { network ->
        val trigger = MutableEvents<Unit>()
        val eventsA = trigger.map { 1 }
        val eventsB = trigger.map { 2 }

        val resultsPromptly = mutableListOf<Int>()
        val resultsDeferred = mutableListOf<Int>()

        activateSpec(network) {
            val state = trigger.map { eventsB }.holdState(eventsA)
            val switchedPromptly = state.switchEventsPromptly()
            val switchedDeferred = state.switchEvents()

            switchedPromptly.observeSync { resultsPromptly.add(it) }
            switchedDeferred.observeSync { resultsDeferred.add(it) }
        }
        runCurrent()

        trigger.emit(Unit)
        runCurrent()

        assertEquals(listOf(2), resultsPromptly)
        assertEquals(listOf(1), resultsDeferred)

        trigger.emit(Unit)
        runCurrent()
        assertEquals(listOf(2, 2), resultsPromptly)
        assertEquals(listOf(1, 2), resultsDeferred)
    }

    @Test
    fun switchEventsPromptly_lowerDepth_scenarios() = kairosTest { network ->
        val switchTrigger = MutableEvents<Unit>()
        val eventsA = MutableEvents<Int>()
        val eventsB = MutableEvents<Int>()

        val results = mutableListOf<Int>()
        activateSpec(network) {
            val state = switchTrigger.map { eventsB }.holdState(eventsA)
            val switchedPromptly = state.switchEventsPromptly()
            switchedPromptly.observeSync { results.add(it) }
        }
        runCurrent()

        // 1. Initial emission on eventsA
        eventsA.emit(10)
        runCurrent()
        assertEquals(listOf(10), results)

        // 2. Switch to eventsB, but neither eventsA nor eventsB emit
        switchTrigger.emit(Unit)
        runCurrent()
        assertEquals(listOf(10), results)

        // 3. eventsB emits in subsequent transaction
        eventsB.emit(20)
        runCurrent()
        assertEquals(listOf(10, 20), results)

        // 4. eventsA emits; should be ignored since we switched to eventsB
        eventsA.emit(30)
        runCurrent()
        assertEquals(listOf(10, 20), results)
    }

    @Test
    fun switchEventsPromptly_preSwitchEmits_postSwitchLowerDepthDoesNotEmit() =
        kairosTest { network ->
            val trigger = MutableEvents<Unit>()
            val eventsA = trigger.map { 100 }
            val eventsB = MutableEvents<Int>()

            val results = mutableListOf<Int>()
            activateSpec(network) {
                val state = trigger.map { eventsB }.holdState(eventsA)
                val switchedPromptly = state.switchEventsPromptly()
                switchedPromptly.observeSync { results.add(it) }
            }
            runCurrent()

            // Trigger emits: state switches to eventsB, eventsA emits 100, eventsB does not emit.
            // Prompt switch should fall back to emitting pre-switch event (eventsA = 100).
            trigger.emit(Unit)
            runCurrent()
            assertEquals(listOf(100), results)

            // Next transaction: eventsB emits 200.
            eventsB.emit(200)
            runCurrent()
            assertEquals(listOf(100, 200), results)
        }

    @Test
    fun switchEventsPromptly_postSwitchHigherDepthEmitsLater() = kairosTest { network ->
        val trigger = MutableEvents<Unit>()
        val eventsA = trigger.map { 1 }
        // eventsB is at a higher depth and also reacts to trigger
        val eventsB = trigger.map { 2 }.map { it * 10 }.map { it + 5 }

        val results = mutableListOf<Int>()
        activateSpec(network) {
            val state = trigger.map { eventsB }.holdState(eventsA)
            val switchedPromptly = state.switchEventsPromptly()
            switchedPromptly.observeSync { results.add(it) }
        }
        runCurrent()

        // Trigger emits: state switches to eventsB.
        // eventsB evaluates at a higher depth and produces 25.
        // Prompt switch should emit eventsB's value (25).
        trigger.emit(Unit)
        runCurrent()
        assertEquals(listOf(25), results)
    }

    @Test
    fun switchEventsPromptly_postSwitchHigherDepthDoesNotEmit_preSwitchEmits() =
        kairosTest { network ->
            val trigger = MutableEvents<Unit>()
            val eventsA = trigger.map { 50 }
            val otherEmitter = MutableEvents<Int>()
            // eventsB is at higher depth from otherEmitter, which does NOT emit when trigger emits
            val eventsB = otherEmitter.map { it * 2 }.map { it + 1 }

            val results = mutableListOf<Int>()
            activateSpec(network) {
                val state = trigger.map { eventsB }.holdState(eventsA)
                val switchedPromptly = state.switchEventsPromptly()
                switchedPromptly.observeSync { results.add(it) }
            }
            runCurrent()

            // Trigger emits: state switches to eventsB (depth higher), eventsA emits 50, eventsB
            // doesn't emit.
            // Prompt switch should emit pre-switch event 50.
            trigger.emit(Unit)
            runCurrent()
            assertEquals(listOf(50), results)

            // Next transaction: otherEmitter emits 10, eventsB produces 21.
            otherEmitter.emit(10)
            runCurrent()
            assertEquals(listOf(50, 21), results)
        }

    @Test
    fun switchEvents_switching_deactivation() = kairosTest { network ->
        var eventsAActive = false
        var eventsBActive = false
        var eventsA: Events<Int>? = null
        var eventsB: Events<Int>? = null
        val stateTrigger = MutableEvents<Events<Int>>()
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val state = stateTrigger.holdState(emptyEvents)
            val switched = state.switchEvents()

            eventsA =
                events<Int> {
                    eventsAActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        eventsAActive = false
                    }
                }
            eventsB =
                events<Int> {
                    eventsBActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        eventsBActive = false
                    }
                }
            handle = switched.observeSync {}
        }
        runCurrent()
        assertFalse(eventsAActive)
        assertFalse(eventsBActive)

        stateTrigger.emit(eventsA!!)
        runCurrent()
        assertTrue(eventsAActive)
        assertFalse(eventsBActive)

        stateTrigger.emit(eventsB!!)
        runCurrent()
        assertFalse(eventsAActive)
        assertTrue(eventsBActive)

        handle?.dispose()
        runCurrent()
        assertFalse(eventsAActive)
        assertFalse(eventsBActive)
    }

    @Test
    fun stateFlatMap_functionality() = kairosTest { network ->
        val innerA = MutableState(1)
        val innerB = MutableState(2)
        val outer = MutableState(innerA)
        val flatMapped = outer.flatMap { it }

        val results = mutableListOf<Int>()
        activateSpec(network) { flatMapped.observeSync { results.add(it) } }
        runCurrent()
        assertEquals(listOf(1), results)

        innerA.setValue(10)
        runCurrent()
        assertEquals(listOf(1, 10), results)

        outer.setValue(innerB)
        runCurrent()
        assertEquals(listOf(1, 10, 2), results)

        innerA.setValue(20)
        runCurrent()
        assertEquals(listOf(1, 10, 2), results)

        innerB.setValue(30)
        runCurrent()
        assertEquals(listOf(1, 10, 2, 30), results)
    }

    @Test
    fun stateFlatMap_deactivation() = kairosTest { network ->
        var eventsAActive = false
        var eventsBActive = false
        var stateA: State<Int>? = null
        var stateB: State<Int>? = null

        val outer = MutableState<State<Int>>(stateOf(0))
        val flatMapped = outer.flatMap { it }
        var handle: DisposableHandle? = null

        val specJob =
            activateSpec(network) {
                val eventsA =
                    events<Int> {
                        eventsAActive = true
                        try {
                            awaitCancellation()
                        } finally {
                            eventsAActive = false
                        }
                    }
                val eventsB =
                    events<Int> {
                        eventsBActive = true
                        try {
                            awaitCancellation()
                        } finally {
                            eventsBActive = false
                        }
                    }
                stateA = eventsA.holdState(0)
                stateB = eventsB.holdState(0)
                handle = flatMapped.observeSync {}
            }
        runCurrent()
        // Both are active immediately because of holdState in active specScope
        assertTrue(eventsAActive)
        assertTrue(eventsBActive)

        outer.setValue(stateA!!)
        runCurrent()
        assertTrue(eventsAActive)
        assertTrue(eventsBActive)

        outer.setValue(stateB!!)
        runCurrent()
        assertTrue(eventsAActive)
        assertTrue(eventsBActive)

        // Only cancelling the spec scope deactivates them
        specJob.cancel()
        runCurrent()
        assertFalse(eventsAActive)
        assertFalse(eventsBActive)
    }

    @Test
    fun stateFlatMapLatestBuild_switching_deactivation() = kairosTest { network ->
        var eventsAActive = false
        var eventsBActive = false
        var eventsA: Events<Int>? = null
        var eventsB: Events<Int>? = null

        val outer = MutableState<Events<Int>>(emptyEvents)
        var handle: DisposableHandle? = null

        val specJob =
            activateSpec(network) {
                val flatMapped = outer.flatMapLatestBuild { events -> events.holdState(0) }
                eventsA =
                    events<Int> {
                        eventsAActive = true
                        try {
                            awaitCancellation()
                        } finally {
                            eventsAActive = false
                        }
                    }
                eventsB =
                    events<Int> {
                        eventsBActive = true
                        try {
                            awaitCancellation()
                        } finally {
                            eventsBActive = false
                        }
                    }
                handle = flatMapped.observeSync {}
            }
        runCurrent()
        assertFalse(eventsAActive)
        assertFalse(eventsBActive)

        outer.setValue(eventsA!!)
        runCurrent()
        assertTrue(eventsAActive)
        assertFalse(eventsBActive)

        outer.setValue(eventsB!!)
        runCurrent()
        assertFalse(
            eventsAActive
        ) // A should be deactivated because flatMapLatestBuild cancelled its scope
        assertTrue(eventsBActive)

        handle?.dispose()
        runCurrent()
        assertFalse(eventsAActive)
        // B stays active because flatMapLatestBuild is eager (keeps active for spec scope duration)
        assertTrue(eventsBActive)

        specJob.cancel()
        runCurrent()
        assertFalse(eventsAActive)
        assertFalse(eventsBActive) // B should be deactivated now after spec scope is cancelled
    }

    @Test
    fun testSwitchIncremental() = kairosTest { network ->
        val stateMapA = MutableState(mapOf("a" to 1))
        val stateMapB = MutableState(mapOf("b" to 2))

        val incrementalA = stateMapA.asIncremental()
        val incrementalB = stateMapB.asIncremental()

        val outerState = MutableState<Incremental<String, Int>>(incrementalA)
        val switched = outerState.switchIncremental()

        val results = mutableListOf<Map<String, Int>>()

        activateSpec(network) { switched.observeSync { results.add(it) } }
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1)), results)

        stateMapA.setValue(mapOf("a" to 10))
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1), mapOf("a" to 10)), results)

        outerState.setValue(incrementalB)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1), mapOf("a" to 10), mapOf("b" to 2)), results)

        stateMapA.setValue(mapOf("a" to 20))
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1), mapOf("a" to 10), mapOf("b" to 2)), results)

        stateMapB.setValue(mapOf("b" to 20))
        runCurrent()
        assertEquals(
            listOf(mapOf("a" to 1), mapOf("a" to 10), mapOf("b" to 2), mapOf("b" to 20)),
            results,
        )
    }

    @Test
    fun switchEvents_reactivation() = kairosTest { network ->
        var eventsActiveCount = 0
        val active = MutableState(false)

        activateSpec(network) {
            val events =
                events<Unit> {
                    eventsActiveCount++
                    try {
                        awaitCancellation()
                    } finally {
                        // no-op
                    }
                }
            val switched = active.map { if (it) events else emptyEvents }.switchEvents()
            switched.observeSync {}
        }
        runCurrent()
        assertEquals(0, eventsActiveCount)

        active.setValue(true)
        runCurrent()
        assertEquals(1, eventsActiveCount)

        active.setValue(false)
        runCurrent()
        assertEquals(1, eventsActiveCount)

        active.setValue(true)
        runCurrent()
        assertEquals(2, eventsActiveCount)
    }
}
