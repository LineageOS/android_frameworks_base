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
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class TransactionalTests {

    @Test
    fun testStateAsTransactional() = kairosTest { network ->
        val state = MutableState("init")
        val transactional = state.asTransactional()
        val trigger = MutableEvents<Unit>()
        val results = mutableListOf<String>()

        activateSpec(network) { trigger.observeSync { results.add(transactional.sample()) } }
        runCurrent()

        trigger.emit(Unit)
        runCurrent()
        assertEquals(listOf("init"), results)

        state.setValue("update")
        runCurrent()

        trigger.emit(Unit)
        runCurrent()
        assertEquals(listOf("init", "update"), results)
    }

    @Test
    fun testDeferredTransactional() = kairosTest { network ->
        val state = MutableState("init")
        val trigger = MutableEvents<Unit>()
        val results = mutableListOf<String>()

        activateSpec(network) {
            val deferred = deferredStateScope { state.asTransactional() }
            val deferredTransactional: Transactional<String> = deferred.defer()
            trigger.observeSync { results.add(deferredTransactional.sample()) }
        }
        runCurrent()

        trigger.emit(Unit)
        runCurrent()
        assertEquals(listOf("init"), results)

        state.setValue("update")
        runCurrent()

        trigger.emit(Unit)
        runCurrent()
        assertEquals(listOf("init", "update"), results)
    }

    @Test
    fun testLazyTransactional() = kairosTest { network ->
        val state = MutableState("init")
        val lazyTransactional: Lazy<Transactional<String>> = lazy { state.asTransactional() }
        val deferredTransactional: Transactional<String> = lazyTransactional.defer()
        val trigger = MutableEvents<Unit>()
        val results = mutableListOf<String>()

        activateSpec(network) {
            trigger.observeSync { results.add(deferredTransactional.sample()) }
        }
        runCurrent()

        trigger.emit(Unit)
        runCurrent()
        assertEquals(listOf("init"), results)

        state.setValue("update")
        runCurrent()

        trigger.emit(Unit)
        runCurrent()
        assertEquals(listOf("init", "update"), results)
    }

    @Test
    fun testEventsSampleTransactionals() = kairosTest { network ->
        val stateA = MutableState("A")
        val stateB = MutableState("B")
        val trigger = MutableEvents<Transactional<String>>()
        val sampled = trigger.sampleTransactionals()
        val results = mutableListOf<String>()

        activateSpec(network) { sampled.observeSync { results.add(it) } }
        runCurrent()

        trigger.emit(stateA.asTransactional())
        runCurrent()
        assertEquals(listOf("A"), results)

        stateA.setValue("A2")
        runCurrent()
        assertTrue(results.size == 1)

        trigger.emit(stateA.asTransactional())
        runCurrent()
        assertEquals(listOf("A", "A2"), results)

        trigger.emit(stateB.asTransactional())
        runCurrent()
        assertEquals(listOf("A", "A2", "B"), results)
    }

    @Test
    fun testStateSampleTransactionals() = kairosTest { network ->
        val stateA = MutableState("A")
        val stateB = MutableState("B")
        val activeState = MutableState<Transactional<String>>(stateA.asTransactional())
        val results = mutableListOf<String>()

        activateSpec(network) {
            val sampled = activeState.sampleTransactionals()
            sampled.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf("A"), results)

        stateA.setValue("A2")
        runCurrent()
        assertEquals(listOf("A"), results) // No update expected because activeState hasn't changed

        activeState.setValue(stateB.asTransactional())
        runCurrent()
        assertEquals(listOf("A", "B"), results)

        stateB.setValue("B2")
        runCurrent()
        assertEquals(listOf("A", "B"), results) // No update expected

        activeState.setValue(stateA.asTransactional()) // Switch back to stateA (now "A2")
        runCurrent()
        assertEquals(listOf("A", "B", "A2"), results)
    }

    @Test
    fun testIncrementalSampleTransactionals() = kairosTest { network ->
        val stateA = MutableState("A")
        val stateB = MutableState("B")

        val patches = MutableEvents<MapPatch<String, Stateful<Transactional<String>>>>()

        val results = mutableListOf<Map<String, String>>()

        activateSpec(network) {
            val incremental =
                patches.holdLatestStatefulForKey(
                    init = mapOf("a" to createStateful(stateA.asTransactional()))
                )
            val sampled = incremental.sampleTransactionals()
            sampled.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf(mapOf("a" to "A")), results)

        stateA.setValue("A2")
        runCurrent()
        assertEquals(listOf(mapOf("a" to "A")), results) // No update expected

        patches.emit(
            mapOf("a" to maybeOf(createStateful(stateA.asTransactional())))
        ) // Force update by emitting new transactional
        runCurrent()
        assertEquals(listOf(mapOf("a" to "A"), mapOf("a" to "A2")), results)

        patches.emit(mapOf("b" to maybeOf(createStateful(stateB.asTransactional()))))
        runCurrent()
        assertEquals(
            listOf(mapOf("a" to "A"), mapOf("a" to "A2"), mapOf("a" to "A2", "b" to "B")),
            results,
        )
    }

    private fun <T> createStateful(value: T): Stateful<T> = statefully { value }
}
