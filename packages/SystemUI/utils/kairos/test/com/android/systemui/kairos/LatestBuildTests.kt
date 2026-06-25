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
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class LatestBuildTests {

    @Test
    fun testStateMapLatestBuild() = kairosTest { network ->
        val trigger = MutableState(1)
        val results = mutableListOf<Int>()

        var active1 = false
        var active2 = false

        activateSpec(network) {
            val mapped =
                trigger.mapLatestBuild { value ->
                    if (value == 1) {
                        events<Unit> {
                                active1 = true
                                try {
                                    awaitCancellation()
                                } finally {
                                    active1 = false
                                }
                            }
                            .observeSync {}
                        10
                    } else {
                        events<Unit> {
                                active2 = true
                                try {
                                    awaitCancellation()
                                } finally {
                                    active2 = false
                                }
                            }
                            .observeSync {}
                        20
                    }
                }
            mapped.observeSync { results.add(it) }
        }
        runCurrent()

        assertTrue(active1)
        assertFalse(active2)
        assertEquals(listOf(10), results)

        // Change trigger to 2
        trigger.setValue(2)
        runCurrent()

        assertFalse(active1)
        assertTrue(active2)
        assertEquals(listOf(10, 20), results)
    }

    @Test
    fun testEventsMapLatestBuild() = kairosTest { network ->
        val trigger = MutableEvents<Int>()
        val results = mutableListOf<Int>()

        var active1 = false
        var active2 = false

        activateSpec(network) {
            val mapped =
                trigger.mapLatestBuild { value ->
                    if (value == 1) {
                        events<Unit> {
                                active1 = true
                                try {
                                    awaitCancellation()
                                } finally {
                                    active1 = false
                                }
                            }
                            .observeSync {}
                        10
                    } else {
                        events<Unit> {
                                active2 = true
                                try {
                                    awaitCancellation()
                                } finally {
                                    active2 = false
                                }
                            }
                            .observeSync {}
                        20
                    }
                }
            mapped.observeSync { results.add(it) }
        }
        runCurrent()

        assertFalse(active1)
        assertFalse(active2)
        assertEquals(emptyList<Int>(), results)

        // Emit 1
        trigger.emit(1)
        runCurrent()

        assertTrue(active1)
        assertFalse(active2)
        assertEquals(listOf(10), results)

        // Emit 2
        trigger.emit(2)
        runCurrent()

        assertFalse(active1)
        assertTrue(active2)
        assertEquals(listOf(10, 20), results)
    }

    @Test
    fun testEventsMapLatestBuildWithInit() = kairosTest { network ->
        val trigger = MutableEvents<Int>()
        val results = mutableListOf<Int>()

        var active1 = false
        var active2 = false

        activateSpec(network) {
            val (mapped, init) =
                trigger.mapLatestBuild(initialValue = 1) { value ->
                    if (value == 1) {
                        events<Unit> {
                                active1 = true
                                try {
                                    awaitCancellation()
                                } finally {
                                    active1 = false
                                }
                            }
                            .observeSync {}
                        10
                    } else {
                        events<Unit> {
                                active2 = true
                                try {
                                    awaitCancellation()
                                } finally {
                                    active2 = false
                                }
                            }
                            .observeSync {}
                        20
                    }
                }
            mapped.observeSync { results.add(it) }
            deferredBuildScopeAction { results.add(init.value) }
        }
        runCurrent()

        assertTrue(active1)
        assertFalse(active2)
        assertEquals(listOf(10), results)

        // Emit 2
        trigger.emit(2)
        runCurrent()

        assertFalse(active1)
        assertTrue(active2)
        assertEquals(listOf(10, 20), results)
    }

    @Test
    fun testEventsHoldLatestSpec() = kairosTest { network ->
        val specs = MutableEvents<BuildSpec<Int>>()
        val results = mutableListOf<Int>()

        var active1 = false
        var active2 = false

        val spec1 = buildSpec {
            events<Unit> {
                    active1 = true
                    try {
                        awaitCancellation()
                    } finally {
                        active1 = false
                    }
                }
                .observeSync {}
            10
        }

        val spec2 = buildSpec {
            events<Unit> {
                    active2 = true
                    try {
                        awaitCancellation()
                    } finally {
                        active2 = false
                    }
                }
                .observeSync {}
            20
        }

        activateSpec(network) {
            val held = specs.holdLatestSpec(spec1)
            held.observeSync { results.add(it) }
        }
        runCurrent()

        assertTrue(active1)
        assertFalse(active2)
        assertEquals(listOf(10), results)

        // Switch to spec2
        specs.emit(spec2)
        runCurrent()

        assertFalse(active1)
        assertTrue(active2)
        assertEquals(listOf(10, 20), results)
    }

    @Test
    fun testEventsMapLatestBuildDeferred() = kairosTest { network ->
        val trigger = MutableEvents<Int>()
        val results = mutableListOf<Int>()

        var active1 = false
        var active2 = false

        activateSpec(network) {
            val deferredInit = deferredBuildScope { 1 }
            val (mapped, init) =
                trigger.mapLatestBuildDeferred(deferredInit) { value ->
                    if (value == 1) {
                        events<Unit> {
                                active1 = true
                                try {
                                    awaitCancellation()
                                } finally {
                                    active1 = false
                                }
                            }
                            .observeSync {}
                        10
                    } else {
                        events<Unit> {
                                active2 = true
                                try {
                                    awaitCancellation()
                                } finally {
                                    active2 = false
                                }
                            }
                            .observeSync {}
                        20
                    }
                }
            mapped.observeSync { results.add(it) }
            deferredBuildScopeAction { results.add(init.value) }
        }
        runCurrent()

        assertTrue(active1)
        assertFalse(active2)
        assertEquals(listOf(10), results)

        // Emit 2
        trigger.emit(2)
        runCurrent()

        assertFalse(active1)
        assertTrue(active2)
        assertEquals(listOf(10, 20), results)
    }

    @Test
    fun testCoalescingEvents() = kairosTest { network ->
        val results = mutableListOf<Int>()

        activateSpec(network) {
            val coalesced =
                coalescingEvents(getInitialValue = { 0 }, coalesce = { old, new -> old + new }) {
                    emit(1)
                    emit(2)
                    emit(3)
                }
            coalesced.observeSync { results.add(it) }
        }
        runCurrent()

        assertEquals(listOf(6), results)
    }

    @Test
    fun testMapAsyncLatest() = kairosTest { network ->
        val trigger = MutableEvents<Int>()
        val results = mutableListOf<String>()
        val gate1 = Job()
        val gate2 = Job()

        activateSpec(network) {
            val mapped =
                trigger.mapAsyncLatest { value ->
                    if (value == 1) {
                        gate1.join()
                        "one"
                    } else {
                        gate2.join()
                        "two"
                    }
                }
            mapped.observeSync { results.add(it) }
        }
        runCurrent()

        // Emit 1
        trigger.emit(1)
        runCurrent()
        assertEquals(emptyList<String>(), results)

        // Emit 2
        trigger.emit(2)
        runCurrent()
        assertEquals(emptyList<String>(), results)

        // Open gate1 (cancelled, should not propagate)
        gate1.complete()
        runCurrent()
        assertEquals(emptyList<String>(), results)

        // Open gate2 (should propagate)
        gate2.complete()
        runCurrent()
        assertEquals(listOf("two"), results)
    }

    @Test
    fun testMapLatestBuildWithAsyncEvent() = kairosTest { network ->
        val trigger = MutableEvents<Int>()
        val results = mutableListOf<String>()

        activateSpec(network) {
            val mapped =
                trigger
                    .mapLatestBuild { value ->
                        asyncEvent {
                                delay(1.seconds)
                                "done-$value"
                            }
                            .holdState("init-$value")
                    }
                    .holdState(stateOf("init-default"))
                    .flatten()
            mapped.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf("init-default"), results)

        // Emit 1 -> starts Spec 1 with Delay 1 (expires at t=1000)
        trigger.emit(1)
        runCurrent()
        assertEquals(listOf("init-default", "init-1"), results)

        // Advance time by 500ms
        advanceTimeBy(500)
        assertEquals(listOf("init-default", "init-1"), results)

        // Emit 2 at t=500 -> cancels Spec 1, starts Spec 2 with Delay 2 (expires at t=1500)
        trigger.emit(2)
        runCurrent()
        assertEquals(listOf("init-default", "init-1", "init-2"), results)

        // Advance time by 600ms (t=1100).
        // Delay 1 would have expired at t=1000, but it should have been cancelled.
        // So we should NOT see "done-1".
        // Delay 2 expires at t=1500, so we should NOT see "done-2" yet.
        advanceTimeBy(600)
        assertEquals(listOf("init-default", "init-1", "init-2"), results)

        // Advance time by 401ms (t=1501).
        // Delay 2 should expire now.
        advanceTimeBy(401)
        assertEquals(listOf("init-default", "init-1", "init-2", "done-2"), results)
    }

    @Test
    fun testSimpleLaunchEffectDelay() = kairosTest { network ->
        var finished = false
        activateSpec(network) {
            launchEffect {
                delay(1.seconds)
                finished = true
            }
        }
        runCurrent()
        advanceTimeBy(1001)
        assertTrue(finished)
    }
}
