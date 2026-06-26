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
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ToColdFlowTests {

    @Test
    fun testEventsToColdConflatedFlow() = kairosTest { network ->
        val emitter = MutableEvents<Int>()
        val flow = emitter.toColdConflatedFlow(network)

        val results = mutableListOf<Int>()
        val job = launch { flow.collect { results.add(it) } }
        runCurrent()
        assertTrue(results.isEmpty())

        emitter.emit(1)
        runCurrent()
        assertEquals(listOf(1), results)

        emitter.emit(2)
        runCurrent()
        assertEquals(listOf(1, 2), results)

        job.cancel()
    }

    @Test
    fun testStateToColdConflatedFlow() = kairosTest { network ->
        val state = MutableState("initial")
        val flow = state.toColdConflatedFlow(network)

        val results = mutableListOf<String>()
        val job = launch { flow.collect { results.add(it) } }
        runCurrent()
        assertEquals(listOf("initial"), results)

        state.setValue("updated")
        runCurrent()
        assertEquals(listOf("initial", "updated"), results)

        job.cancel()
    }

    @Test
    fun testBuildSpecEventsToColdConflatedFlow() = kairosTest { network ->
        val emitter = MutableEvents<Int>()
        val spec = buildSpec { emitter }
        val flow = spec.toColdConflatedFlow(network)

        val results = mutableListOf<Int>()
        val job = launch { flow.collect { results.add(it) } }
        runCurrent()

        emitter.emit(10)
        runCurrent()
        assertEquals(listOf(10), results)

        job.cancel()
    }

    @Test
    fun testBuildSpecStateToColdConflatedFlow() = kairosTest { network ->
        val state = MutableState("init")
        val spec = buildSpec { state }
        val flow = spec.toColdConflatedFlow(network)

        val results = mutableListOf<String>()
        val job = launch { flow.collect { results.add(it) } }
        runCurrent()
        assertEquals(listOf("init"), results)

        state.setValue("update")
        runCurrent()
        assertEquals(listOf("init", "update"), results)

        job.cancel()
    }

    @Test
    fun testTransactionalEventsToColdConflatedFlow() = kairosTest { network ->
        val emitter = MutableEvents<Int>()
        val transactional = transactionalOf(emitter)
        val flow = transactional.toColdConflatedFlow(network)

        val results = mutableListOf<Int>()
        val job = launch { flow.collect { results.add(it) } }
        runCurrent()

        emitter.emit(100)
        runCurrent()
        assertEquals(listOf(100), results)

        job.cancel()
    }

    @Test
    fun testTransactionalStateToColdConflatedFlow() = kairosTest { network ->
        val state = MutableState("initT")
        val transactional = transactionalOf(state)
        val flow = transactional.toColdConflatedFlow(network)

        val results = mutableListOf<String>()
        val job = launch { flow.collect { results.add(it) } }
        runCurrent()
        assertEquals(listOf("initT"), results)

        state.setValue("updateT")
        runCurrent()
        assertEquals(listOf("initT", "updateT"), results)

        job.cancel()
    }

    @Test
    fun testStatefulEventsToColdConflatedFlow() = kairosTest { network ->
        val emitter = MutableEvents<Int>()
        val stateful = statefully { emitter }
        val flow = stateful.toColdConflatedFlow(network)

        val results = mutableListOf<Int>()
        val job = launch { flow.collect { results.add(it) } }
        runCurrent()

        emitter.emit(1000)
        runCurrent()
        assertEquals(listOf(1000), results)

        job.cancel()
    }

    @Test
    fun testStatefulStateToColdConflatedFlow() = kairosTest { network ->
        val state = MutableState("initS")
        val stateful = statefully { state }
        val flow = stateful.toColdConflatedFlow(network)

        val results = mutableListOf<String>()
        val job = launch { flow.collect { results.add(it) } }
        runCurrent()
        assertEquals(listOf("initS"), results)

        state.setValue("updateS")
        runCurrent()
        assertEquals(listOf("initS", "updateS"), results)

        job.cancel()
    }
}
