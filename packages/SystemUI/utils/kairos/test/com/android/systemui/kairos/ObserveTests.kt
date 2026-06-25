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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ObserveTests {

    @Test
    fun testObserveVsObserveSync() = kairosTest { network ->
        val emitter = MutableEvents<Int>()
        val order = mutableListOf<String>()
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val gate = Job()

        activateSpec(network) {
            emitter.observeSync { order.add("sync:$it") }
            emitter.observe(testDispatcher) { value ->
                launch {
                    gate.join()
                    order.add("async:$value")
                }
            }
        }
        runCurrent()

        emitter.emit(1)
        // Sync should have run.
        // Async block has run and launched coroutine, which is suspended at gate.join().
        // So async side-effect has NOT run.
        assertEquals(listOf("sync:1"), order)

        // Open the gate
        gate.complete()
        // Run the testDispatcher to let the resumed coroutine run
        runCurrent()

        // Now async side-effect should have run
        assertEquals(listOf("sync:1", "async:1"), order)
    }

    @Test
    fun testObserveWithBackgroundDispatcher() = kairosTest { network ->
        val emitter = MutableEvents<Int>()
        val finished = Job()
        var threadName: String? = null
        val testThreadName = Thread.currentThread().name

        activateSpec(network) {
            emitter.observe(Dispatchers.Default) {
                threadName = Thread.currentThread().name
                finished.complete()
            }
        }
        runCurrent()

        emitter.emit(1)
        // Wait for background thread to execute
        finished.join()
        assertNotNull(threadName)
        assertNotEquals(testThreadName, threadName)
    }
}
