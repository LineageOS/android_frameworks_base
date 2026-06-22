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
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class AnyOfTests {

    @Test
    fun functionality_mutableStates() = kairosTest { network ->
        val state1 = MutableState(false)
        val state2 = MutableState(false)
        var observed: Boolean? = null
        activateSpec(network) {
            val combined = anyOf(state1, state2)
            combined.observeSync { observed = it }
        }
        runCurrent()
        assertEquals(false, observed)

        state1.setValue(true)
        runCurrent()
        assertEquals(true, observed)

        state2.setValue(true)
        runCurrent()
        assertEquals(true, observed)

        state1.setValue(false)
        runCurrent()
        assertEquals(true, observed)

        state2.setValue(false)
        runCurrent()
        assertEquals(false, observed)
    }

    @Test
    fun functionality_stateOf() = kairosTest { network ->
        var observed: Boolean? = null
        activateSpec(network) {
            val combined = anyOf(stateOf(false), stateOf(true))
            combined.observeSync { observed = it }
        }
        runCurrent()
        assertEquals(true, observed)
    }

    @Test
    fun functionality_mixed() = kairosTest { network ->
        val state1 = MutableState(false)
        val events = MutableEvents<Boolean>()
        var observed: Boolean? = null
        activateSpec(network) {
            val combined = anyOf(state1, events.holdState(false))
            combined.observeSync { observed = it }
        }
        runCurrent()
        assertEquals(false, observed)

        events.emit(true)
        runCurrent()
        assertEquals(true, observed)
    }

    @Test
    fun deactivation_explicit() = kairosTest { network ->
        var upstreamActive = false

        val job =
            activateSpec(network) {
                val upstreamEvents =
                    events<Boolean> {
                        upstreamActive = true
                        try {
                            awaitCancellation()
                        } finally {
                            upstreamActive = false
                        }
                    }
                val upstreamState = upstreamEvents.holdState(false)
                val combined = anyOf(upstreamState)

                combined.observeSync {}
            }
        runCurrent()
        assertTrue("Upstream should be active when spec is active", upstreamActive)

        job.cancel()
        runCurrent()
        assertFalse("Upstream should be inactive when spec is cancelled", upstreamActive)
    }

    @Test
    fun deactivation_switching_flatMapLatestBuild() = kairosTest { network ->
        var upstreamActive1 = false
        var upstreamActive2 = false

        val trigger = MutableState(1)

        activateSpec(network) {
            val combined =
                trigger.flatMapLatestBuild { valState ->
                    if (valState == 1) {
                        val upstreamEvents1 =
                            events<Boolean> {
                                upstreamActive1 = true
                                try {
                                    awaitCancellation()
                                } finally {
                                    upstreamActive1 = false
                                }
                            }
                        anyOf(upstreamEvents1.holdState(false))
                    } else {
                        val upstreamEvents2 =
                            events<Boolean> {
                                upstreamActive2 = true
                                try {
                                    awaitCancellation()
                                } finally {
                                    upstreamActive2 = false
                                }
                            }
                        anyOf(upstreamEvents2.holdState(false))
                    }
                }
            combined.observeSync {}
        }
        runCurrent()
        assertTrue(upstreamActive1)
        assertFalse(upstreamActive2)

        // Switch to 2
        trigger.setValue(2)
        runCurrent()
        assertFalse(upstreamActive1)
        assertTrue(upstreamActive2)
    }
}
