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

    private fun <T> createStateful(value: T): Stateful<T> = statefully { value }
}
