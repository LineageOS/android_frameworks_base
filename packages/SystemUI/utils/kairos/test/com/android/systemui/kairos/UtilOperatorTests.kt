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
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class UtilOperatorTests {

    @Test
    fun testWithIndex() = kairosTest { network ->
        val emitter = MutableEvents<String>()
        val results = mutableListOf<IndexedValue<String>>()
        activateSpec(network) { emitter.withIndex().observeSync { results.add(it) } }
        runCurrent()

        emitter.emit("a")
        runCurrent()
        assertEquals(listOf(IndexedValue(0, "a")), results)

        emitter.emit("b")
        runCurrent()
        assertEquals(listOf(IndexedValue(0, "a"), IndexedValue(1, "b")), results)
    }

    @Test
    fun testMapIndexed() = kairosTest { network ->
        val emitter = MutableEvents<String>()
        val results = mutableListOf<String>()
        activateSpec(network) {
            emitter.mapIndexed { index, value -> "$index:$value" }.observeSync { results.add(it) }
        }
        runCurrent()

        emitter.emit("a")
        runCurrent()
        assertEquals(listOf("0:a"), results)

        emitter.emit("b")
        runCurrent()
        assertEquals(listOf("0:a", "1:b"), results)
    }

    @Test
    fun testDistinctUntilChanged() = kairosTest { network ->
        val emitter = MutableEvents<Int>()
        val results = mutableListOf<Int>()
        activateSpec(network) { emitter.distinctUntilChanged().observeSync { results.add(it) } }
        runCurrent()

        emitter.emit(1)
        runCurrent()
        assertEquals(listOf(1), results)

        emitter.emit(1) // duplicate
        runCurrent()
        assertEquals(listOf(1), results) // should not emit

        emitter.emit(2)
        runCurrent()
        assertEquals(listOf(1, 2), results)
    }
}
