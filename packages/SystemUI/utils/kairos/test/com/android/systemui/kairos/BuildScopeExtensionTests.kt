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
import com.android.systemui.kairos.util.maybeOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class BuildScopeExtensionTests {

    @Test
    fun testBuildScopeInvoke() = kairosTest { network ->
        var run = false
        activateSpec(network) {
            this { // calls BuildScope.invoke operator
                run = true
            }
        }
        runCurrent()
        assertEquals(true, run)
    }

    @Test
    fun testAsyncEvent() = kairosTest { network ->
        val gate = Job()
        val results = mutableListOf<String>()

        activateSpec(network) {
            val events = asyncEvent {
                gate.join()
                "done"
            }
            events.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(emptyList<String>(), results)

        gate.complete()
        runCurrent()
        assertEquals(listOf("done"), results)
    }

    @Test
    fun testAsyncStateMaybe() = kairosTest { network ->
        val gate = Job()
        val results = mutableListOf<Maybe<String>>()

        activateSpec(network) {
            // Specify generic type explicitly to avoid overload resolution ambiguity with
            // initialValue overload
            val state =
                asyncState<String> {
                    gate.join()
                    "done"
                }
            state.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf(maybeOf()), results)

        gate.complete()
        runCurrent()
        assertEquals(listOf(maybeOf(), maybeOf("done")), results)
    }

    @Test
    fun testAsyncStateWithInitial() = kairosTest { network ->
        val gate = Job()
        val results = mutableListOf<String>()

        activateSpec(network) {
            val state =
                asyncState(initialValue = "initial") {
                    gate.join()
                    "done"
                }
            state.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf("initial"), results)

        gate.complete()
        runCurrent()
        assertEquals(listOf("initial", "done"), results)
    }

    @Test
    fun testEffect() = kairosTest { network ->
        val order = mutableListOf<String>()
        activateSpec(network) {
            effect { order.add("effect") }
            order.add("build")
        }
        runCurrent()
        assertEquals(listOf("build", "effect"), order)
    }

    @Test
    fun testAsyncEffect() = kairosTest { network ->
        val gate = Job()
        var result: String? = null

        activateSpec(network) {
            val deferred = asyncEffect {
                gate.join()
                "done"
            }
            launchEffect { result = deferred.await() }
        }
        runCurrent()
        assertEquals(null, result)

        gate.complete()
        runCurrent()
        assertEquals("done", result)
    }

    @Test
    fun testLaunchScopeCancellation() = kairosTest { network ->
        var active = false
        val spec = buildSpec {
            launchScope {
                launchEffect {
                    active = true
                    try {
                        awaitCancellation()
                    } finally {
                        active = false
                    }
                }
            }
        }
        val handle = activateSpec(network, spec)
        runCurrent()
        assertEquals(true, active)

        handle.cancel()
        runCurrent()
        assertEquals(false, active)
    }

    @Test
    fun testConflatedEvents() = kairosTest { network ->
        val results = mutableListOf<Int>()
        var scope: CoalescingEventProducerScope<Int>? = null

        activateSpec(network) {
            val events = conflatedEvents {
                scope = this
                awaitCancellation()
            }
            events.observeSync { results.add(it) }
        }
        runCurrent()

        scope!!.emit(1)
        scope!!.emit(2)
        runCurrent()

        assertEquals(listOf(2), results)
    }

    @Test
    fun testRebuildOn() = kairosTest { network ->
        val trigger = MutableEvents<Unit>()
        var buildCount = 0

        val nestedSpec = buildSpec {
            buildCount++
            "result"
        }

        activateSpec(network) {
            // Correct rebuildOn usage: pass nestedSpec and observe the returned State to activate
            // it
            val state = rebuildOn(trigger, spec = nestedSpec)
            state.observeSync {}
        }
        runCurrent()
        assertEquals(1, buildCount)

        trigger.emit(Unit)
        runCurrent()
        assertEquals(2, buildCount)

        trigger.emit(Unit)
        runCurrent()
        assertEquals(3, buildCount)
    }
}
