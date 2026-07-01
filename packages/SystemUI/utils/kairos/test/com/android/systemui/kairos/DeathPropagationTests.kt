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
import com.android.systemui.kairos.util.nameTag
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class DeathPropagationTests {

    @Test
    fun testEventsDeathPropagation() = kairosTest { network ->
        val upstream = MutableEvents<Int>()
        var observed = false
        val job = activateSpec(network) { upstream.nextOnly().observeSync { observed = true } }
        runCurrent()
        assertEquals(false, job.isCompleted)

        upstream.emit(1)
        runCurrent()

        assertEquals(true, observed)
        assertEquals(true, job.isCompleted)
    }

    @Test
    fun testStateDeathPropagation() = kairosTest { network ->
        val upstream = MutableEvents<Int>()
        var observed = false
        val job =
            activateSpec(network) {
                val truncatedUpstream = upstream.nextOnly()
                val state = truncatedUpstream.holdState(0)
                state.observeSync { observed = true }
            }
        runCurrent()
        assertEquals(false, job.isCompleted)

        upstream.emit(1)
        runCurrent()

        assertEquals(true, observed)
        assertEquals(true, job.isCompleted)
    }

    @Test
    fun testIncrementalDeathPropagation() = kairosTest { network ->
        val upstream = MutableEvents<Map<String, Maybe<Int>>>()
        var observed = false
        val job =
            activateSpec(network) {
                val truncatedUpstream = upstream.nextOnly()
                val incremental = truncatedUpstream.foldStateMapIncrementally(emptyMap())
                incremental.observeSync { observed = true }
            }
        runCurrent()
        assertEquals(false, job.isCompleted)

        upstream.emit(mapOf("key" to Maybe.present(1)))
        runCurrent()

        assertEquals(true, observed)
        assertEquals(true, job.isCompleted)
    }

    @Test
    fun testEventsDeathPropagationWithTakeUntil() = kairosTest { network ->
        val upstream = MutableEvents<Int>()
        val stop = MutableEvents<Unit>()
        var observed = false
        val job = activateSpec(network) { upstream.takeUntil(stop).observeSync { observed = true } }
        runCurrent()
        assertEquals(false, job.isCompleted)

        upstream.emit(1)
        runCurrent()
        assertEquals(true, observed)
        assertEquals(false, job.isCompleted)

        stop.emit(Unit)
        runCurrent()
        assertEquals(true, job.isCompleted)
    }

    @Test
    fun testStateDeathPropagationWithTakeUntil() = kairosTest { network ->
        val upstream = MutableEvents<Int>()
        val stop = MutableEvents<Unit>()
        var observed = false
        val job =
            activateSpec(network) {
                val truncatedUpstream = upstream.takeUntil(stop)
                val state = truncatedUpstream.holdState(0)
                state.observeSync { observed = true }
            }
        runCurrent()
        assertEquals(false, job.isCompleted)

        upstream.emit(1)
        runCurrent()
        assertEquals(true, observed)
        assertEquals(false, job.isCompleted)

        stop.emit(Unit)
        runCurrent()
        assertEquals(true, job.isCompleted)
    }

    @Test
    fun testIncrementalDeathPropagationWithTakeUntil() = kairosTest { network ->
        val upstream = MutableEvents<Map<String, Maybe<Int>>>()
        val stop = MutableEvents<Unit>()
        var observed = false
        val job =
            activateSpec(network) {
                val truncatedUpstream = upstream.takeUntil(stop)
                val incremental = truncatedUpstream.foldStateMapIncrementally(emptyMap())
                incremental.observeSync { observed = true }
            }
        runCurrent()
        assertEquals(false, job.isCompleted)

        upstream.emit(mapOf("key" to Maybe.present(1)))
        runCurrent()
        assertEquals(true, observed)
        assertEquals(false, job.isCompleted)

        stop.emit(Unit)
        runCurrent()
        assertEquals(true, job.isCompleted)
    }

    @Test
    fun testRootScopeObservationDoesNotDieOnDeactivation() = kairosTest { network ->
        val switcher = MutableEvents<Events<Int>>()
        val stream1 = MutableEvents<Int>()
        val stream2 = MutableEvents<Int>()
        var lastValue: Int? = null

        val job =
            activateSpec(network) {
                val switched = switcher.holdState(emptyEvents).switchEvents()
                switched.observeSync { lastValue = it }
            }
        runCurrent()
        assertEquals(false, job.isCompleted)

        switcher.emit(stream1)
        runCurrent()

        stream1.emit(1)
        runCurrent()
        assertEquals(1, lastValue)

        // Deactivate the stream by switching to emptyEvents.
        switcher.emit(emptyEvents)
        runCurrent()

        // Switch to a new active stream.
        switcher.emit(stream2)
        runCurrent()

        stream2.emit(2)
        runCurrent()

        assertEquals(2, lastValue)
        assertEquals(false, job.isCompleted)
    }

    @Test
    fun testTakeUntilPatchesConnectionDoesNotLeak() = kairosTest { network ->
        val upstream = MutableEvents<Int>()
        val stopFlow = MutableSharedFlow<Unit>()
        var collecting = false
        val stop =
            activateSpec(network) {
                val stopEvents =
                    events(nameTag("stop")) {
                        try {
                            collecting = true
                            stopFlow.collect { emit(it) }
                        } finally {
                            collecting = false
                        }
                    }
                upstream.takeUntil(stopEvents).observeSync {}
            }
        runCurrent()
        assertEquals(true, collecting)

        // Trigger death of the observation by emitting stop.
        stopFlow.emit(Unit)
        runCurrent()

        assertEquals(false, collecting)
    }
}
