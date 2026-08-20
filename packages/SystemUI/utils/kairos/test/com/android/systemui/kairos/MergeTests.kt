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
class MergeTests {

    @Test
    fun mergeWith_functionality() = kairosTest { network ->
        val a = MutableEvents<Int>()
        val b = MutableEvents<Int>()
        val merged = a.mergeWith(b) { left, right -> left + right }

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        a.emit(1)
        runCurrent()
        assertEquals(listOf(1), results)

        b.emit(2)
        runCurrent()
        assertEquals(listOf(1, 2), results)
    }

    @Test
    fun mergeWith_coincidence() = kairosTest { network ->
        val source = MutableEvents<Int>()
        val a = source.map { it * 2 }
        val b = source.map { it * 3 }
        val merged = a.mergeWith(b) { left, right -> left + right }

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        source.emit(1)
        runCurrent()
        assertEquals(listOf(5), results)
    }

    @Test
    fun mergeWith_deactivation() = kairosTest { network ->
        var aActive = false
        var bActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val a =
                events<Int> {
                    aActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        aActive = false
                    }
                }
            val b =
                events<Int> {
                    bActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        bActive = false
                    }
                }
            val merged = a.mergeWith(b)
            handle = merged.observeSync {}
        }
        runCurrent()
        assertTrue(aActive)
        assertTrue(bActive)

        handle?.dispose()
        runCurrent()
        assertFalse(aActive)
        assertFalse(bActive)
    }

    @Test
    fun merge_vararg_functionality() = kairosTest { network ->
        val a = MutableEvents<Int>()
        val b = MutableEvents<Int>()
        val c = MutableEvents<Int>()
        val merged = merge(a, b, c)

        val results = mutableListOf<List<Int>>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        a.emit(1)
        runCurrent()
        assertEquals(listOf(listOf(1)), results)

        b.emit(2)
        runCurrent()
        assertEquals(listOf(listOf(1), listOf(2)), results)
    }

    @Test
    fun merge_vararg_coincidence() = kairosTest { network ->
        val source = MutableEvents<Int>()
        val a = source.map { it * 2 }
        val b = source.map { it * 3 }
        val c = source.map { it * 4 }
        val merged = merge(a, b, c)

        val results = mutableListOf<List<Int>>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        source.emit(1)
        runCurrent()
        assertEquals(listOf(listOf(2, 3, 4)), results)
    }

    @Test
    fun merge_vararg_deactivation() = kairosTest { network ->
        var aActive = false
        var bActive = false
        var cActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val a =
                events<Int> {
                    aActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        aActive = false
                    }
                }
            val b =
                events<Int> {
                    bActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        bActive = false
                    }
                }
            val c =
                events<Int> {
                    cActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        cActive = false
                    }
                }
            val merged = merge(a, b, c)
            handle = merged.observeSync {}
        }
        runCurrent()
        assertTrue(aActive)
        assertTrue(bActive)
        assertTrue(cActive)

        handle?.dispose()
        runCurrent()
        assertFalse(aActive)
        assertFalse(bActive)
        assertFalse(cActive)
    }

    @Test
    fun mergeLeft_vararg_functionality() = kairosTest { network ->
        val a = MutableEvents<Int>()
        val b = MutableEvents<Int>()
        val merged = mergeLeft(a, b)

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        a.emit(1)
        runCurrent()
        assertEquals(listOf(1), results)

        b.emit(2)
        runCurrent()
        assertEquals(listOf(1, 2), results)
    }

    @Test
    fun mergeLeft_vararg_coincidence() = kairosTest { network ->
        val source = MutableEvents<Int>()
        val a = source.map { it * 2 }
        val b = source.map { it * 3 }
        val merged = mergeLeft(a, b)

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        source.emit(1)
        runCurrent()
        assertEquals(listOf(2), results)
    }

    @Test
    fun mergeReduce_functionality() = kairosTest { network ->
        val a = MutableEvents<Int>()
        val b = MutableEvents<Int>()
        val merged = mergeReduce(a, b) { left, right -> left + right }

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        a.emit(1)
        runCurrent()
        assertEquals(listOf(1), results)

        b.emit(2)
        runCurrent()
        assertEquals(listOf(1, 2), results)
    }

    @Test
    fun mergeReduce_coincidence() = kairosTest { network ->
        val source = MutableEvents<Int>()
        val a = source.map { it * 2 }
        val b = source.map { it * 3 }
        val merged = mergeReduce(a, b) { left, right -> left + right }

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        source.emit(1)
        runCurrent()
        assertEquals(listOf(5), results)
    }

    @Test
    fun mergeFold_functionality() = kairosTest { network ->
        val a = MutableEvents<Int>()
        val b = MutableEvents<Int>()
        val merged = mergeFold(10, a, b) { value, acc -> acc + value }

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        a.emit(1)
        runCurrent()
        assertEquals(listOf(11), results)

        b.emit(2)
        runCurrent()
        assertEquals(listOf(11, 12), results)
    }

    @Test
    fun mergeFold_coincidence() = kairosTest { network ->
        val source = MutableEvents<Int>()
        val a = source.map { it * 2 }
        val b = source.map { it * 3 }
        val merged = mergeFold(10, a, b) { value, acc -> acc + value }

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        source.emit(1)
        runCurrent()
        assertEquals(listOf(15), results)
    }

    @Test
    fun testMapMerge() = kairosTest { network ->
        val a = MutableEvents<Int>()
        val b = MutableEvents<Int>()
        val map = mapOf("a" to a, "b" to b)
        val merged = map.merge()
        val results = mutableListOf<Map<String, Int>>()

        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()
        assertTrue(results.isEmpty())

        a.emit(1)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1)), results)

        b.emit(2)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1), mapOf("b" to 2)), results)

        // Coincidence
        val source = MutableEvents<Int>()
        val aMapped = source.map { 10 }
        val bMapped = source.map { 20 }
        val map2 = mapOf("a" to aMapped, "b" to bMapped)
        val merged2 = map2.merge()
        val results2 = mutableListOf<Map<String, Int>>()
        activateSpec(network) { merged2.observeSync { results2.add(it) } }
        runCurrent()

        source.emit(1)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 10, "b" to 20)), results2)
    }

    @Test
    fun testMergeEventsIncrementally() = kairosTest { network ->
        val emitterA = MutableEvents<Int>()
        val emitterB = MutableEvents<Int>()
        val patches = MutableEvents<MapPatch<String, Stateful<Events<Int>>>>()
        val results = mutableListOf<Map<String, Int>>()

        activateSpec(network) {
            val incremental =
                patches.holdLatestStatefulForKey(init = mapOf("a" to createStateful(emitterA)))
            val merged = incremental.mergeEventsIncrementally()
            merged.observeSync { results.add(it) }
        }
        runCurrent()
        assertTrue(results.isEmpty())

        emitterA.emit(1)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1)), results)

        patches.emit(mapOf("b" to maybeOf(createStateful(emitterB))))
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1)), results)

        emitterB.emit(2)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1), mapOf("b" to 2)), results)

        emitterA.emit(3)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1), mapOf("b" to 2), mapOf("a" to 3)), results)
    }

    @Test
    fun mergeWith_defaultCoincidence() = kairosTest { network ->
        val source = MutableEvents<Int>()
        val a = source.map { it * 2 }
        val b = source.map { it * 3 }
        val merged = a.mergeWith(b)

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        source.emit(1)
        runCurrent()
        assertEquals(listOf(2), results)
    }

    @Test
    fun mergeLeft_vararg_deactivation() = kairosTest { network ->
        var aActive = false
        var bActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val a =
                events<Int> {
                    aActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        aActive = false
                    }
                }
            val b =
                events<Int> {
                    bActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        bActive = false
                    }
                }
            val merged = mergeLeft(a, b)
            handle = merged.observeSync {}
        }
        runCurrent()
        assertTrue(aActive)
        assertTrue(bActive)

        handle?.dispose()
        runCurrent()
        assertFalse(aActive)
        assertFalse(bActive)
    }

    @Test
    fun mergeReduce_vararg_deactivation() = kairosTest { network ->
        var aActive = false
        var bActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val a =
                events<Int> {
                    aActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        aActive = false
                    }
                }
            val b =
                events<Int> {
                    bActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        bActive = false
                    }
                }
            val merged = mergeReduce(a, b) { left, right -> left + right }
            handle = merged.observeSync {}
        }
        runCurrent()
        assertTrue(aActive)
        assertTrue(bActive)

        handle?.dispose()
        runCurrent()
        assertFalse(aActive)
        assertFalse(bActive)
    }

    @Test
    fun mergeFold_vararg_deactivation() = kairosTest { network ->
        var aActive = false
        var bActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val a =
                events<Int> {
                    aActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        aActive = false
                    }
                }
            val b =
                events<Int> {
                    bActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        bActive = false
                    }
                }
            val merged = mergeFold(0, a, b) { v, acc -> acc + v }
            handle = merged.observeSync {}
        }
        runCurrent()
        assertTrue(aActive)
        assertTrue(bActive)

        handle?.dispose()
        runCurrent()
        assertFalse(aActive)
        assertFalse(bActive)
    }

    @Test
    fun merge_iterable_functionality() = kairosTest { network ->
        val a = MutableEvents<Int>()
        val b = MutableEvents<Int>()
        val c = MutableEvents<Int>()
        val merged = listOf(a, b, c).merge()

        val results = mutableListOf<List<Int>>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        a.emit(1)
        runCurrent()
        assertEquals(listOf(listOf(1)), results)

        b.emit(2)
        runCurrent()
        assertEquals(listOf(listOf(1), listOf(2)), results)

        c.emit(3)
        runCurrent()
        assertEquals(listOf(listOf(1), listOf(2), listOf(3)), results)
    }

    @Test
    fun merge_iterable_coincidence() = kairosTest { network ->
        val source = MutableEvents<Int>()
        val a = source.map { it * 2 }
        val b = source.map { it * 3 }
        val c = source.map { it * 4 }
        val merged = listOf(a, b, c).merge()

        val results = mutableListOf<List<Int>>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        source.emit(1)
        runCurrent()
        assertEquals(listOf(listOf(2, 3, 4)), results)
    }

    @Test
    fun merge_iterable_deactivation() = kairosTest { network ->
        var aActive = false
        var bActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val a =
                events<Int> {
                    aActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        aActive = false
                    }
                }
            val b =
                events<Int> {
                    bActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        bActive = false
                    }
                }
            val merged = listOf(a, b).merge()
            handle = merged.observeSync {}
        }
        runCurrent()
        assertTrue(aActive)
        assertTrue(bActive)

        handle?.dispose()
        runCurrent()
        assertFalse(aActive)
        assertFalse(bActive)
    }

    @Test
    fun mergeLeft_iterable_functionality() = kairosTest { network ->
        val a = MutableEvents<Int>()
        val b = MutableEvents<Int>()
        val merged = listOf(a, b).mergeLeft()

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        a.emit(1)
        runCurrent()
        assertEquals(listOf(1), results)

        b.emit(2)
        runCurrent()
        assertEquals(listOf(1, 2), results)
    }

    @Test
    fun mergeLeft_iterable_coincidence() = kairosTest { network ->
        val source = MutableEvents<Int>()
        val a = source.map { it * 2 }
        val b = source.map { it * 3 }
        val merged = listOf(a, b).mergeLeft()

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        source.emit(1)
        runCurrent()
        assertEquals(listOf(2), results)
    }

    @Test
    fun mergeLeft_iterable_deactivation() = kairosTest { network ->
        var aActive = false
        var bActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val a =
                events<Int> {
                    aActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        aActive = false
                    }
                }
            val b =
                events<Int> {
                    bActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        bActive = false
                    }
                }
            val merged = listOf(a, b).mergeLeft()
            handle = merged.observeSync {}
        }
        runCurrent()
        assertTrue(aActive)
        assertTrue(bActive)

        handle?.dispose()
        runCurrent()
        assertFalse(aActive)
        assertFalse(bActive)
    }

    @Test
    fun mergeReduce_iterable_functionality() = kairosTest { network ->
        val a = MutableEvents<Int>()
        val b = MutableEvents<Int>()
        val merged = listOf(a, b).mergeReduce { left, right -> left + right }

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        a.emit(1)
        runCurrent()
        assertEquals(listOf(1), results)

        b.emit(2)
        runCurrent()
        assertEquals(listOf(1, 2), results)
    }

    @Test
    fun mergeReduce_iterable_coincidence() = kairosTest { network ->
        val source = MutableEvents<Int>()
        val a = source.map { it * 2 }
        val b = source.map { it * 3 }
        val c = source.map { it * 4 }
        val merged = listOf(a, b, c).mergeReduce { left, right -> left + right }

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        source.emit(1)
        runCurrent()
        assertEquals(listOf(9), results)
    }

    @Test
    fun mergeReduce_iterable_deactivation() = kairosTest { network ->
        var aActive = false
        var bActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val a =
                events<Int> {
                    aActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        aActive = false
                    }
                }
            val b =
                events<Int> {
                    bActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        bActive = false
                    }
                }
            val merged = listOf(a, b).mergeReduce { left, right -> left + right }
            handle = merged.observeSync {}
        }
        runCurrent()
        assertTrue(aActive)
        assertTrue(bActive)

        handle?.dispose()
        runCurrent()
        assertFalse(aActive)
        assertFalse(bActive)
    }

    @Test
    fun mergeFold_iterable_functionality() = kairosTest { network ->
        val a = MutableEvents<Int>()
        val b = MutableEvents<Int>()
        val merged = listOf(a, b).mergeFold(10) { value, acc -> acc + value }

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        a.emit(1)
        runCurrent()
        assertEquals(listOf(11), results)

        b.emit(2)
        runCurrent()
        assertEquals(listOf(11, 12), results)
    }

    @Test
    fun mergeFold_iterable_coincidence() = kairosTest { network ->
        val source = MutableEvents<Int>()
        val a = source.map { it * 2 }
        val b = source.map { it * 3 }
        val c = source.map { it * 4 }
        val merged = listOf(a, b, c).mergeFold(10) { value, acc -> acc + value }

        val results = mutableListOf<Int>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        source.emit(1)
        runCurrent()
        assertEquals(listOf(19), results)
    }

    @Test
    fun mergeFold_iterable_deactivation() = kairosTest { network ->
        var aActive = false
        var bActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val a =
                events<Int> {
                    aActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        aActive = false
                    }
                }
            val b =
                events<Int> {
                    bActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        bActive = false
                    }
                }
            val merged = listOf(a, b).mergeFold(10) { value, acc -> acc + value }
            handle = merged.observeSync {}
        }
        runCurrent()
        assertTrue(aActive)
        assertTrue(bActive)

        handle?.dispose()
        runCurrent()
        assertFalse(aActive)
        assertFalse(bActive)
    }

    @Test
    fun merge_sequence_functionality() = kairosTest { network ->
        val a = MutableEvents<Int>()
        val b = MutableEvents<Int>()
        val merged = sequenceOf(a, b).merge()

        val results = mutableListOf<List<Int>>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        a.emit(1)
        runCurrent()
        assertEquals(listOf(listOf(1)), results)

        b.emit(2)
        runCurrent()
        assertEquals(listOf(listOf(1), listOf(2)), results)
    }

    @Test
    fun merge_sequence_coincidence() = kairosTest { network ->
        val source = MutableEvents<Int>()
        val a = source.map { it * 2 }
        val b = source.map { it * 3 }
        val merged = sequenceOf(a, b).merge()

        val results = mutableListOf<List<Int>>()
        activateSpec(network) { merged.observeSync { results.add(it) } }
        runCurrent()

        source.emit(1)
        runCurrent()
        assertEquals(listOf(listOf(2, 3)), results)
    }

    @Test
    fun merge_sequence_deactivation() = kairosTest { network ->
        var aActive = false
        var bActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val a =
                events<Int> {
                    aActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        aActive = false
                    }
                }
            val b =
                events<Int> {
                    bActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        bActive = false
                    }
                }
            val merged = sequenceOf(a, b).merge()
            handle = merged.observeSync {}
        }
        runCurrent()
        assertTrue(aActive)
        assertTrue(bActive)

        handle?.dispose()
        runCurrent()
        assertFalse(aActive)
        assertFalse(bActive)
    }

    @Test
    fun map_merge_deactivation() = kairosTest { network ->
        var aActive = false
        var bActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val a =
                events<Int> {
                    aActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        aActive = false
                    }
                }
            val b =
                events<Int> {
                    bActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        bActive = false
                    }
                }
            val merged = mapOf("a" to a, "b" to b).merge()
            handle = merged.observeSync {}
        }
        runCurrent()
        assertTrue(aActive)
        assertTrue(bActive)

        handle?.dispose()
        runCurrent()
        assertFalse(aActive)
        assertFalse(bActive)
    }

    @Test
    fun testMergeEventsIncrementally_removalAndCoincidence() = kairosTest { network ->
        val patches = MutableEvents<MapPatch<String, Stateful<Events<Int>>>>()
        val results = mutableListOf<Map<String, Int>>()

        val source = MutableEvents<Int>()
        val derivedA = source.map { it * 10 }
        val derivedB = source.map { it * 20 }

        activateSpec(network) {
            val incremental =
                patches.holdLatestStatefulForKey(
                    init = mapOf("a" to createStateful(derivedA), "b" to createStateful(derivedB))
                )
            val merged = incremental.mergeEventsIncrementally()
            merged.observeSync { results.add(it) }
        }
        runCurrent()
        assertTrue(results.isEmpty())

        source.emit(1)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 10, "b" to 20)), results)

        // Remove key "a"
        patches.emit(mapOf("a" to maybeOf()))
        runCurrent()

        source.emit(2)
        runCurrent()
        // Only "b" emits now
        assertEquals(listOf(mapOf("a" to 10, "b" to 20), mapOf("b" to 40)), results)
    }

    @Test
    fun testMergeEventsIncrementally_deactivation() = kairosTest { network ->
        var aActive = false
        val patches = MutableEvents<MapPatch<String, Stateful<Events<Int>>>>()
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val dynamicA =
                events<Int> {
                    aActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        aActive = false
                    }
                }
            val incremental =
                patches.holdLatestStatefulForKey(init = mapOf("a" to createStateful(dynamicA)))
            val merged = incremental.mergeEventsIncrementally()
            handle = merged.observeSync {}
        }
        runCurrent()
        assertTrue(aActive)

        handle?.dispose()
        runCurrent()
        assertFalse(aActive)
    }

    @Test
    fun testMergeEventsIncrementallyPromptly_functionality() = kairosTest { network ->
        val emitterA = MutableEvents<Int>()
        val emitterB = MutableEvents<Int>()
        val patches = MutableEvents<MapPatch<String, Stateful<Events<Int>>>>()
        val results = mutableListOf<Map<String, Int>>()

        activateSpec(network) {
            val incremental =
                patches.holdLatestStatefulForKey(init = mapOf("a" to createStateful(emitterA)))
            val merged = incremental.mergeEventsIncrementallyPromptly()
            merged.observeSync { results.add(it) }
        }
        runCurrent()
        assertTrue(results.isEmpty())

        emitterA.emit(1)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1)), results)

        patches.emit(mapOf("b" to maybeOf(createStateful(emitterB))))
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1)), results)

        emitterB.emit(2)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1), mapOf("b" to 2)), results)

        emitterA.emit(3)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 1), mapOf("b" to 2), mapOf("a" to 3)), results)

        // Remove entry
        patches.emit(mapOf("a" to maybeOf()))
        runCurrent()

        emitterA.emit(4)
        runCurrent()
        // emitterA should no longer produce events
        assertEquals(listOf(mapOf("a" to 1), mapOf("b" to 2), mapOf("a" to 3)), results)

        emitterB.emit(5)
        runCurrent()
        assertEquals(
            listOf(mapOf("a" to 1), mapOf("b" to 2), mapOf("a" to 3), mapOf("b" to 5)),
            results,
        )
    }

    @Test
    fun testMergeEventsIncrementallyPromptly_promptSwitch() = kairosTest { network ->
        val patches = MutableEvents<MapPatch<String, Stateful<Events<Int>>>>()
        val resultsDeferred = mutableListOf<Map<String, Int>>()
        val resultsPrompt = mutableListOf<Map<String, Int>>()

        activateSpec(network) {
            val incremental =
                patches.holdLatestStatefulForKey<String, Events<Int>>(init = emptyMap())
            val deferredMerge = incremental.mergeEventsIncrementally()
            val promptMerge = incremental.mergeEventsIncrementallyPromptly()

            deferredMerge.observeSync { resultsDeferred.add(it) }
            promptMerge.observeSync { resultsPrompt.add(it) }
        }
        runCurrent()

        val emitterA = MutableEvents<Int>()
        patches.emit(mapOf("a" to maybeOf(createStateful(emitterA))))
        runCurrent()

        emitterA.emit(100)
        runCurrent()
        assertEquals(listOf(mapOf("a" to 100)), resultsDeferred)
        assertEquals(listOf(mapOf("a" to 100)), resultsPrompt)

        // Add emitterB which emits concurrently with patch emission
        val emitterB = patches.map { 5 }
        patches.emit(mapOf("b" to maybeOf(createStateful(emitterB))))
        runCurrent()

        // Prompt merge picks up the emission in the same transaction, deferred merge doesn't
        assertEquals(listOf(mapOf("a" to 100)), resultsDeferred)
        assertEquals(listOf(mapOf("a" to 100), mapOf("b" to 5)), resultsPrompt)
    }

    @Test
    fun testMergeEventsIncrementallyPromptly_deactivation() = kairosTest { network ->
        var aActive = false
        val patches = MutableEvents<MapPatch<String, Stateful<Events<Int>>>>()
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val dynamicA =
                events<Int> {
                    aActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        aActive = false
                    }
                }
            val incremental =
                patches.holdLatestStatefulForKey(init = mapOf("a" to createStateful(dynamicA)))
            val merged = incremental.mergeEventsIncrementallyPromptly()
            handle = merged.observeSync {}
        }
        runCurrent()
        assertTrue(aActive)

        handle?.dispose()
        runCurrent()
        assertFalse(aActive)
    }

    private fun <T> createStateful(value: T): Stateful<T> = statefully { value }
}
