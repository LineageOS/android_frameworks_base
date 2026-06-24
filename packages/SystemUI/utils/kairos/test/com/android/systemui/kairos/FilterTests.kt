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
import com.android.systemui.kairos.util.Maybe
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
class FilterTests {

    @Test
    fun filterState_functionality() = kairosTest { network ->
        val upstream = MutableEvents<Int>()
        val state = MutableState(false)
        val filtered = upstream.filter(state)

        val results = mutableListOf<Int>()
        activateSpec(network) { filtered.observeSync { results.add(it) } }
        runCurrent()

        upstream.emit(1)
        runCurrent()
        assertTrue(results.isEmpty())

        state.setValue(true)
        runCurrent()
        // state change alone doesn't trigger emission from filter (it only filters upstream
        // emissions)
        assertTrue(results.isEmpty())

        upstream.emit(2)
        runCurrent()
        assertEquals(listOf(2), results)

        state.setValue(false)
        upstream.emit(3)
        runCurrent()
        assertEquals(listOf(2), results)
    }

    @Test
    fun filterState_deactivation() = kairosTest { network ->
        var upstreamActive = false
        val state = MutableState(true)
        var handle: DisposableHandle? = null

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
            val filtered = upstream.filter(state)
            handle = filtered.observeSync {}
        }
        runCurrent()
        assertTrue(upstreamActive)

        handle?.dispose()
        runCurrent()
        assertFalse(upstreamActive)
    }

    @Test
    fun filterNotNull_functionality() = kairosTest { network ->
        val upstream = MutableEvents<Int?>()
        val filtered = upstream.filterNotNull()

        val results = mutableListOf<Int>()
        activateSpec(network) { filtered.observeSync { results.add(it) } }
        runCurrent()

        upstream.emit(1)
        upstream.emit(null)
        upstream.emit(2)
        runCurrent()
        assertEquals(listOf(1, 2), results)
    }

    @Test
    fun filterNotNull_deactivation() = kairosTest { network ->
        var upstreamActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val upstream =
                events<Int?> {
                    upstreamActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        upstreamActive = false
                    }
                }
            val filtered = upstream.filterNotNull()
            handle = filtered.observeSync {}
        }
        runCurrent()
        assertTrue(upstreamActive)

        handle?.dispose()
        runCurrent()
        assertFalse(upstreamActive)
    }

    @Test
    fun filterIsInstance_functionality() = kairosTest { network ->
        val upstream = MutableEvents<Any>()
        val filtered = upstream.filterIsInstance<String>()

        val results = mutableListOf<String>()
        activateSpec(network) { filtered.observeSync { results.add(it) } }
        runCurrent()

        upstream.emit("hello")
        upstream.emit(123)
        upstream.emit("world")
        runCurrent()
        assertEquals(listOf("hello", "world"), results)
    }

    @Test
    fun filterIsInstance_deactivation() = kairosTest { network ->
        var upstreamActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val upstream =
                events<Any> {
                    upstreamActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        upstreamActive = false
                    }
                }
            val filtered = upstream.filterIsInstance<String>()
            handle = filtered.observeSync {}
        }
        runCurrent()
        assertTrue(upstreamActive)

        handle?.dispose()
        runCurrent()
        assertFalse(upstreamActive)
    }

    @Test
    fun filterPresent_functionality() = kairosTest { network ->
        val upstream = MutableEvents<Maybe<Int>>()
        val filtered = upstream.filterPresent()

        val results = mutableListOf<Int>()
        activateSpec(network) { filtered.observeSync { results.add(it) } }
        runCurrent()

        upstream.emit(Maybe.present(1))
        upstream.emit(Maybe.absent)
        upstream.emit(Maybe.present(2))
        runCurrent()
        assertEquals(listOf(1, 2), results)
    }

    @Test
    fun filterPresent_deactivation() = kairosTest { network ->
        var upstreamActive = false
        var handle: DisposableHandle? = null

        activateSpec(network) {
            val upstream =
                events<Maybe<Int>> {
                    upstreamActive = true
                    try {
                        awaitCancellation()
                    } finally {
                        upstreamActive = false
                    }
                }
            val filtered = upstream.filterPresent()
            handle = filtered.observeSync {}
        }
        runCurrent()
        assertTrue(upstreamActive)

        handle?.dispose()
        runCurrent()
        assertFalse(upstreamActive)
    }

    @Test
    fun filterPredicate_functionality() = kairosTest { network ->
        val upstream = MutableEvents<Int>()
        val filtered = upstream.filter { it % 2 == 0 }

        val results = mutableListOf<Int>()
        activateSpec(network) { filtered.observeSync { results.add(it) } }
        runCurrent()

        upstream.emit(1)
        upstream.emit(2)
        upstream.emit(3)
        upstream.emit(4)
        runCurrent()
        assertEquals(listOf(2, 4), results)
    }

    @Test
    fun filterPredicate_deactivation() = kairosTest { network ->
        var upstreamActive = false
        var handle: DisposableHandle? = null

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
            val filtered = upstream.filter { it % 2 == 0 }
            handle = filtered.observeSync {}
        }
        runCurrent()
        assertTrue(upstreamActive)

        handle?.dispose()
        runCurrent()
        assertFalse(upstreamActive)
    }
}
