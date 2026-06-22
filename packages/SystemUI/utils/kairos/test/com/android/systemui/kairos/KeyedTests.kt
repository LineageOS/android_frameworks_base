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
import com.android.systemui.kairos.util.MapPatch
import com.android.systemui.kairos.util.maybeOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class KeyedTests {

    @Test
    fun testHoldLatestSpecForKey() = kairosTest { network ->
        val patches = MutableEvents<MapPatch<String, BuildSpec<Int>>>()
        val results = mutableListOf<Map<String, Int>>()
        val activeSpecs = mutableSetOf<String>()

        fun createSpec(id: String, value: Int) = buildSpec {
            events<Unit> {
                    activeSpecs.add(id)
                    try {
                        awaitCancellation()
                    } finally {
                        activeSpecs.remove(id)
                    }
                }
                .observeSync {}
            value
        }

        activateSpec(network) {
            val incremental =
                patches.holdLatestSpecForKey(
                    initialSpecs = mapOf("a" to createSpec("a1", 1), "b" to createSpec("b1", 2))
                )
            incremental.observeSync { results.add(it) }
        }
        runCurrent()

        assertEquals(mapOf("a" to 1, "b" to 2), results.last())
        assertEquals(setOf("a1", "b1"), activeSpecs)

        // Update "a" to new spec, and remove "b"
        patches.emit(mapOf("a" to maybeOf(createSpec("a2", 10)), "b" to maybeOf()))
        runCurrent()

        assertEquals(mapOf("a" to 10), results.last())
        assertEquals(setOf("a2"), activeSpecs)
    }

    @Test
    fun testHoldLatestStatefulForKey() = kairosTest { network ->
        val patches = MutableEvents<MapPatch<String, Stateful<State<Int>>>>()
        val results = mutableListOf<Map<String, Int>>()

        val emitterA = MutableEvents<Int>()
        val emitterB = MutableEvents<Int>()

        fun createStateful(emitter: Events<Int>, initValue: Int) = statefully {
            emitter.holdState(initValue)
        }

        activateSpec(network) {
            val deferred = deferredStateScope {
                patches.holdLatestStatefulForKey(
                    init =
                        mapOf(
                            "a" to createStateful(emitterA, 1),
                            "b" to createStateful(emitterB, 2),
                        )
                )
            }
            val deferredIncremental = deferred.defer()

            // Flatten State<Map<String, State<Int>>> to State<Map<String, Int>>
            // using flatMap and Map.combine() to ensure nested states are activated.
            val flattened = deferredIncremental.flatMap { map -> map.combine() }

            flattened.observeSync { results.add(it) }
        }
        runCurrent()

        // Initial values should be present
        assertEquals(mapOf("a" to 1, "b" to 2), results.last())

        // Update "a" value via its emitter
        emitterA.emit(10)
        runCurrent()
        assertEquals(mapOf("a" to 10, "b" to 2), results.last())

        // Emit patch: replace "a" with new stateful (using new emitter), and remove "b"
        val emitterA2 = MutableEvents<Int>()
        patches.emit(mapOf("a" to maybeOf(createStateful(emitterA2, 100)), "b" to maybeOf()))
        runCurrent()

        assertEquals(mapOf("a" to 100), results.last())

        // Now, emitting to old emitterA should NOT affect the results
        emitterA.emit(20)
        runCurrent()
        // Value should still be 100 (from emitterA2)
        assertEquals(mapOf("a" to 100), results.last())

        // Emitting to new emitterA2 should affect it
        emitterA2.emit(200)
        runCurrent()
        assertEquals(mapOf("a" to 200), results.last())
    }

    @Test
    fun testApplyLatestSpecForKey() = kairosTest { network ->
        val patches = MutableEvents<MapPatch<String, BuildSpec<Int>>>()
        val results = mutableListOf<Map<String, Int>>()
        val activeSpecs = mutableSetOf<String>()

        fun createSpec(id: String, value: Int) = buildSpec {
            events<Unit> {
                    activeSpecs.add(id)
                    try {
                        awaitCancellation()
                    } finally {
                        activeSpecs.remove(id)
                    }
                }
                .observeSync {}
            value
        }

        activateSpec(network) {
            val incrementalSpecs =
                patches.foldStateMapIncrementally(
                    initialValues = mapOf("a" to createSpec("a1", 1), "b" to createSpec("b1", 2))
                )
            val incremental = incrementalSpecs.applyLatestSpecForKey()
            incremental.observeSync { results.add(it) }
        }
        runCurrent()

        assertEquals(mapOf("a" to 1, "b" to 2), results.last())
        assertEquals(setOf("a1", "b1"), activeSpecs)

        // Update "a" to new spec, and remove "b"
        patches.emit(mapOf("a" to maybeOf(createSpec("a2", 10)), "b" to maybeOf()))
        runCurrent()

        assertEquals(mapOf("a" to 10), results.last())
        assertEquals(setOf("a2"), activeSpecs)
    }

    @Test
    fun testMapLatestStatefulForKey() = kairosTest { network ->
        // Input patch values are Pair(emitter, initValue)
        val patches = MutableEvents<MapPatch<String, Pair<MutableEvents<Int>, Int>>>()
        val results = mutableListOf<Map<String, Int>>()

        val emitterA = MutableEvents<Int>()
        val emitterB = MutableEvents<Int>()

        activateSpec(network) {
            val (patchesEvents, initValues) =
                patches.mapLatestStatefulForKey(
                    initialValues = mapOf("a" to (emitterA to 1), "b" to (emitterB to 2))
                ) { pair ->
                    val (emitter, value) = pair
                    // We are in StateScope here. We call emitter.holdState directly.
                    // The framework will wrap this in Stateful and apply it.
                    emitter.holdState(value)
                }

            val incremental: Incremental<String, State<Int>> =
                patchesEvents.foldStateMapIncrementally(initialValues = initValues)

            val flattened = incremental.flatMap { map -> map.combine() }

            flattened.observeSync { results.add(it) }
        }
        runCurrent()

        assertEquals(mapOf("a" to 1, "b" to 2), results.last())

        emitterA.emit(10)
        runCurrent()
        assertEquals(mapOf("a" to 10, "b" to 2), results.last())

        // Emit patch: update "a" with new value 100, reusing emitterA
        patches.emit(mapOf("a" to maybeOf(emitterA to 100), "b" to maybeOf()))
        runCurrent()

        assertEquals(mapOf("a" to 100), results.last())

        emitterA.emit(1000)
        runCurrent()
        assertEquals(mapOf("a" to 1000), results.last())
    }

    @Test
    fun testMapValuesTransactionally() = kairosTest { network ->
        val patchEmitter = MutableEvents<MapPatch<String, Int>>()
        val multiplier = MutableState(2)
        val results = mutableListOf<Map<String, Int>>()

        activateSpec(network) {
            val incremental: Incremental<String, Int> = patchEmitter.foldStateMapIncrementally()
            val mapped =
                incremental.mapValuesTransactionally { (key, value) -> value * multiplier.sample() }
            mapped.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf(emptyMap<String, Int>()), results)

        patchEmitter.emit(mapOf("A" to maybeOf(5)))
        runCurrent()
        assertEquals(listOf(emptyMap(), mapOf("A" to 10)), results)

        // Change multiplier. Mapped value doesn't change yet because sampleTransactionals
        // only updates on outer map changes.
        multiplier.setValue(3)
        runCurrent()
        assertEquals(listOf(emptyMap(), mapOf("A" to 10)), results)

        // Change A to 6 (triggers update, multiplier 3 is used)
        patchEmitter.emit(mapOf("A" to maybeOf(6)))
        runCurrent()
        assertEquals(listOf(emptyMap(), mapOf("A" to 10), mapOf("A" to 18)), results)
    }
}
