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
import com.android.systemui.kairos.util.Maybe
import com.android.systemui.kairos.util.maybeOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class IncrementalStateTests {

    @Test
    fun testApplyStateIncrementally_initialValuesAndUpdates() = kairosTest { network ->
        val stateA = MutableState(maybeOf(1))
        val stateB = MutableState(maybeOf(2))
        val patchEmitter = MutableEvents<MapPatch<String, State<Maybe<Int>>>>()
        val results = mutableListOf<Map<String, Int>>()

        activateSpec(network) {
            val incremental =
                patchEmitter.foldStateMapIncrementally(
                    initialValues = mapOf("a" to stateA, "b" to stateB)
                )
            val applied = incremental.applyStateIncrementally()
            applied.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1, "b" to 2)), results)

        // 1. Update inner state value of an existing key
        stateA.setValue(maybeOf(10))
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1, "b" to 2), mapOf("a" to 10, "b" to 2)), results)

        // 2. Set inner state value to absent (should remove key from output)
        stateA.setValue(maybeOf())
        runCurrent()
        assertEquals(
            listOf(mapOf("a" to 1, "b" to 2), mapOf("a" to 10, "b" to 2), mapOf("b" to 2)),
            results,
        )

        // 3. Add a new key via structural update (outer update)
        val stateC = MutableState(maybeOf(3))
        patchEmitter.emit(mapOf("c" to maybeOf(stateC)))
        runCurrent()
        assertEquals(
            listOf(
                mapOf("a" to 1, "b" to 2),
                mapOf("a" to 10, "b" to 2),
                mapOf("b" to 2),
                mapOf("b" to 2, "c" to 3),
            ),
            results,
        )

        // 4. Remove a key via structural update (outer update)
        patchEmitter.emit(mapOf("b" to maybeOf()))
        runCurrent()
        assertEquals(
            listOf(
                mapOf("a" to 1, "b" to 2),
                mapOf("a" to 10, "b" to 2),
                mapOf("b" to 2),
                mapOf("b" to 2, "c" to 3),
                mapOf("c" to 3),
            ),
            results,
        )
    }

    @Test
    fun testMapIncrementalState() = kairosTest { network ->
        val patchEmitter = MutableEvents<MapPatch<String, Int>>()
        val results = mutableListOf<Map<String, String>>()
        val mappingState = MutableState(maybeOf("mapped"))

        activateSpec(network) {
            val incremental =
                patchEmitter.foldStateMapIncrementally(initialValues = mapOf("a" to 1))
            val mapped = incremental.mapIncrementalState { _ -> mappingState }
            mapped.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf(mapOf("a" to "mapped")), results)

        // 1. Update mapping state (value update)
        mappingState.setValue(maybeOf("new-mapped"))
        runCurrent()
        assertEquals(listOf(mapOf("a" to "mapped"), mapOf("a" to "new-mapped")), results)

        // 2. Set mapping state to absent (should remove key)
        mappingState.setValue(maybeOf())
        runCurrent()
        assertEquals(
            listOf(mapOf("a" to "mapped"), mapOf("a" to "new-mapped"), emptyMap()),
            results,
        )

        // 3. Add a new key "b"
        patchEmitter.emit(mapOf("b" to maybeOf(2)))
        runCurrent()
        // Since mappingState is absent, "b" is also mapped to absent, so the output map remains
        // empty
        assertEquals(
            listOf(mapOf("a" to "mapped"), mapOf("a" to "new-mapped"), emptyMap()),
            results,
        )

        // 4. Set mapping state back to present
        mappingState.setValue(maybeOf("active"))
        runCurrent()
        assertEquals(
            listOf(
                mapOf("a" to "mapped"),
                mapOf("a" to "new-mapped"),
                emptyMap(),
                mapOf("a" to "active", "b" to "active"),
            ),
            results,
        )
    }

    @Test
    fun testFilterIncrementally() = kairosTest { network ->
        val patchEmitter = MutableEvents<MapPatch<String, Int>>()
        val results = mutableListOf<Map<String, Int>>()
        val filterState = MutableState(true)

        activateSpec(network) {
            val incremental =
                patchEmitter.foldStateMapIncrementally(initialValues = mapOf("a" to 1, "b" to 2))
            val filtered = incremental.filterIncrementally { _ -> filterState }
            filtered.observeSync { results.add(it) }
        }
        runCurrent()
        // filterState is true, so all elements pass
        assertEquals(listOf(mapOf("a" to 1, "b" to 2)), results)

        // Change filterState to false: nothing passes
        filterState.setValue(false)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1, "b" to 2), emptyMap()), results)

        // Add "c" = 3
        patchEmitter.emit(mapOf("c" to maybeOf(3)))
        runCurrent()
        // Still empty because filterState is false
        assertEquals(listOf(mapOf("a" to 1, "b" to 2), emptyMap()), results)

        // Set filterState to true: all pass (including "c")
        filterState.setValue(true)
        runCurrent()
        assertEquals(
            listOf(mapOf("a" to 1, "b" to 2), emptyMap(), mapOf("a" to 1, "b" to 2, "c" to 3)),
            results,
        )

        // Remove "a"
        patchEmitter.emit(mapOf("a" to maybeOf()))
        runCurrent()
        // "a" is absent, so it is removed from the output, even though filterState is true
        assertEquals(
            listOf(
                mapOf("a" to 1, "b" to 2),
                emptyMap(),
                mapOf("a" to 1, "b" to 2, "c" to 3),
                mapOf("b" to 2, "c" to 3),
            ),
            results,
        )
    }

    @Test
    fun testApplyStateIncrementally_conflictingOuterAndInnerUpdates() = kairosTest { network ->
        val innerState = MutableState(maybeOf(1))
        val patchEmitter = MutableEvents<MapPatch<String, State<Maybe<Int>>>>()
        val results = mutableListOf<Map<String, Int>>()

        activateSpec(network) {
            val incremental = patchEmitter.foldStateMapIncrementally()
            val applied = incremental.applyStateIncrementally()
            applied.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf(emptyMap<String, Int>()), results)

        // Emit outer update (adding key "c" with innerState) and inner update (updating innerState
        // to 10) in the same transaction.
        backgroundScope.launch { patchEmitter.emit(mapOf("c" to maybeOf(innerState))) }
        innerState.setValue(maybeOf(10))
        runCurrent()

        // The correct behavior is that the new value (10) of the new inner state should be
        // contained in the incremental.
        assertEquals(listOf(emptyMap(), mapOf("c" to 10)), results)
    }

    @Test
    fun testApplyStateIncrementally_coincidentOuterAndInnerUpdates() = kairosTest { network ->
        val innerState = MutableState(maybeOf(1))
        val patchEmitter = ConflatedMutableEvents<MapPatch<String, State<Maybe<Int>>>>()
        val results = mutableListOf<Map<String, Int>>()

        activateSpec(network) {
            val incremental = patchEmitter.foldStateMapIncrementally()
            val applied = incremental.applyStateIncrementally()
            applied.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf(emptyMap<String, Int>()), results)

        // Emit outer update (adding key "c" with innerState) and inner update (updating innerState
        // to 10) in the same transaction (coincident).
        patchEmitter.emit(mapOf("c" to maybeOf(innerState)))
        innerState.setValue(maybeOf(10))
        runCurrent()

        // The new value (10) of the new inner state should be contained in the incremental.
        assertEquals(listOf(emptyMap(), mapOf("c" to 10)), results)
    }

    @Test
    fun testFlattenStateIncrementally() = kairosTest { network ->
        val stateA = MutableState(1)
        val stateB = MutableState(2)
        val patchEmitter = MutableEvents<MapPatch<String, State<Int>>>()
        val results = mutableListOf<Map<String, Int>>()

        activateSpec(network) {
            val incremental =
                patchEmitter.foldStateMapIncrementally(
                    initialValues = mapOf("a" to stateA, "b" to stateB)
                )
            val flattened = incremental.flattenStateIncrementally()
            flattened.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1, "b" to 2)), results)

        // 1. Update inner state value of an existing key
        stateA.setValue(10)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1, "b" to 2), mapOf("a" to 10, "b" to 2)), results)

        // 2. Add a new key via structural update (outer update)
        val stateC = MutableState(3)
        patchEmitter.emit(mapOf("c" to maybeOf(stateC)))
        runCurrent()
        assertEquals(
            listOf(
                mapOf("a" to 1, "b" to 2),
                mapOf("a" to 10, "b" to 2),
                mapOf("a" to 10, "b" to 2, "c" to 3),
            ),
            results,
        )

        // 3. Remove a key via structural update
        patchEmitter.emit(mapOf("b" to maybeOf()))
        runCurrent()
        assertEquals(
            listOf(
                mapOf("a" to 1, "b" to 2),
                mapOf("a" to 10, "b" to 2),
                mapOf("a" to 10, "b" to 2, "c" to 3),
                mapOf("a" to 10, "c" to 3),
            ),
            results,
        )
    }
}
