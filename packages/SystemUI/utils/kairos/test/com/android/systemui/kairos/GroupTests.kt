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
import com.android.systemui.kairos.util.Either
import com.android.systemui.kairos.util.These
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
class GroupTests {

    @Test
    fun groupByKey_functionality() = kairosTest { network ->
        val upstream = MutableEvents<Map<String, Int>>()
        val keyed = upstream.groupByKey()
        val aEvents = keyed["A"]
        val bEvents = keyed["B"]

        val aResults = mutableListOf<Int>()
        val bResults = mutableListOf<Int>()

        activateSpec(network) {
            aEvents.observeSync { aResults.add(it) }
            bEvents.observeSync { bResults.add(it) }
        }
        runCurrent()

        upstream.emit(mapOf("A" to 1, "B" to 2))
        runCurrent()
        assertEquals(listOf(1), aResults)
        assertEquals(listOf(2), bResults)

        upstream.emit(mapOf("A" to 3))
        runCurrent()
        assertEquals(listOf(1, 3), aResults)
        assertEquals(listOf(2), bResults)

        upstream.emit(mapOf("B" to 4))
        runCurrent()
        assertEquals(listOf(1, 3), aResults)
        assertEquals(listOf(2, 4), bResults)
    }

    @Test
    fun groupByKey_deactivation() = kairosTest { network ->
        var upstreamActive = false
        var handleA: DisposableHandle? = null
        var handleB: DisposableHandle? = null

        activateSpec(network) {
            val upstream =
                events<Map<String, Int>> {
                    upstreamActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        upstreamActive = false
                    }
                }
            val keyed = upstream.groupByKey()
            handleA = keyed["A"].observeSync {}
            handleB = keyed["B"].observeSync {}
        }
        runCurrent()
        assertTrue(upstreamActive)

        handleA?.dispose()
        runCurrent()
        assertTrue(upstreamActive)

        handleB?.dispose()
        runCurrent()
        assertFalse(upstreamActive)
    }

    @Test
    fun groupByKey_deactivation_single() = kairosTest { network ->
        var upstreamActive = false
        var handleA: DisposableHandle? = null

        activateSpec(network) {
            val upstream =
                events<Map<String, Int>> {
                    upstreamActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        upstreamActive = false
                    }
                }
            val keyed = upstream.groupByKey()
            handleA = keyed["A"].observeSync {}
        }
        runCurrent()
        assertTrue(upstreamActive)

        handleA?.dispose()
        runCurrent()
        assertFalse(upstreamActive)
    }

    @Test
    fun groupBy_functionality() = kairosTest { network ->
        val upstream = MutableEvents<Int>()
        val keyed = upstream.groupBy { if (it % 2 == 0) "even" else "odd" }
        val evenEvents = keyed["even"]
        val oddEvents = keyed["odd"]

        val evenResults = mutableListOf<Int>()
        val oddResults = mutableListOf<Int>()

        activateSpec(network) {
            evenEvents.observeSync { evenResults.add(it) }
            oddEvents.observeSync { oddResults.add(it) }
        }
        runCurrent()

        upstream.emit(1)
        upstream.emit(2)
        upstream.emit(3)
        runCurrent()
        assertEquals(listOf(2), evenResults)
        assertEquals(listOf(1, 3), oddResults)
    }

    @Test
    fun groupBy_deactivation() = kairosTest { network ->
        var upstreamActive = false
        var handleA: DisposableHandle? = null
        var handleB: DisposableHandle? = null

        activateSpec(network) {
            val upstream =
                events<Int> {
                    upstreamActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        upstreamActive = false
                    }
                }
            val keyed = upstream.groupBy { it }
            handleA = keyed[1].observeSync {}
            handleB = keyed[2].observeSync {}
        }
        runCurrent()
        assertTrue(upstreamActive)

        handleA?.dispose()
        runCurrent()
        assertTrue(upstreamActive)

        handleB?.dispose()
        runCurrent()
        assertFalse(upstreamActive)
    }

    @Test
    fun partition_functionality() = kairosTest { network ->
        val upstream = MutableEvents<Int>()
        val (evenEvents, oddEvents) = upstream.partition { it % 2 == 0 }

        val evenResults = mutableListOf<Int>()
        val oddResults = mutableListOf<Int>()

        activateSpec(network) {
            evenEvents.observeSync { evenResults.add(it) }
            oddEvents.observeSync { oddResults.add(it) }
        }
        runCurrent()

        upstream.emit(1)
        upstream.emit(2)
        upstream.emit(3)
        runCurrent()
        assertEquals(listOf(2), evenResults)
        assertEquals(listOf(1, 3), oddResults)
    }

    @Test
    fun partition_deactivation() = kairosTest { network ->
        var upstreamActive = false
        var handleEven: DisposableHandle? = null
        var handleOdd: DisposableHandle? = null

        activateSpec(network) {
            val upstream =
                events<Int> {
                    upstreamActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        upstreamActive = false
                    }
                }
            val (evenEvents, oddEvents) = upstream.partition { it % 2 == 0 }
            handleEven = evenEvents.observeSync {}
            handleOdd = oddEvents.observeSync {}
        }
        runCurrent()
        assertTrue(upstreamActive)

        handleEven?.dispose()
        runCurrent()
        assertTrue(upstreamActive)

        handleOdd?.dispose()
        runCurrent()
        assertFalse(upstreamActive)
    }

    @Test
    fun partitionEither_functionality() = kairosTest { network ->
        val upstream = MutableEvents<Either<String, Int>>()
        val (stringEvents, intEvents) = upstream.partitionEither()

        val stringResults = mutableListOf<String>()
        val intResults = mutableListOf<Int>()

        activateSpec(network) {
            stringEvents.observeSync { stringResults.add(it) }
            intEvents.observeSync { intResults.add(it) }
        }
        runCurrent()

        upstream.emit(Either.First("hello"))
        upstream.emit(Either.Second(123))
        upstream.emit(Either.First("world"))
        runCurrent()
        assertEquals(listOf("hello", "world"), stringResults)
        assertEquals(listOf(123), intResults)
    }

    @Test
    fun partitionEither_deactivation() = kairosTest { network ->
        var upstreamActive = false
        var handleString: DisposableHandle? = null
        var handleInt: DisposableHandle? = null

        activateSpec(network) {
            val upstream =
                events<Either<String, Int>> {
                    upstreamActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        upstreamActive = false
                    }
                }
            val (stringEvents, intEvents) = upstream.partitionEither()
            handleString = stringEvents.observeSync {}
            handleInt = intEvents.observeSync {}
        }
        runCurrent()
        assertTrue(upstreamActive)

        handleString?.dispose()
        runCurrent()
        assertTrue(upstreamActive)

        handleInt?.dispose()
        runCurrent()
        assertFalse(upstreamActive)
    }

    @Test
    fun partitionThese_functionality() = kairosTest { network ->
        val upstream = MutableEvents<These<String, Int>>()
        val (stringEvents, intEvents) = upstream.partitionThese()

        val stringResults = mutableListOf<String>()
        val intResults = mutableListOf<Int>()

        activateSpec(network) {
            stringEvents.observeSync { stringResults.add(it) }
            intEvents.observeSync { intResults.add(it) }
        }
        runCurrent()

        upstream.emit(These.first("hello"))
        upstream.emit(These.second(123))
        upstream.emit(These.both("world", 456))
        runCurrent()
        assertEquals(listOf("hello", "world"), stringResults)
        assertEquals(listOf(123, 456), intResults)
    }

    @Test
    fun partitionThese_deactivation() = kairosTest { network ->
        var upstreamActive = false
        var handleString: DisposableHandle? = null
        var handleInt: DisposableHandle? = null

        activateSpec(network) {
            val upstream =
                events<These<String, Int>> {
                    upstreamActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        upstreamActive = false
                    }
                }
            val (stringEvents, intEvents) = upstream.partitionThese()
            handleString = stringEvents.observeSync {}
            handleInt = intEvents.observeSync {}
        }
        runCurrent()
        assertTrue(upstreamActive)

        handleString?.dispose()
        runCurrent()
        assertTrue(upstreamActive)

        handleInt?.dispose()
        runCurrent()
        assertFalse(upstreamActive)
    }
}
