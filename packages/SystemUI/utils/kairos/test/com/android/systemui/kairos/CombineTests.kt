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
class CombineTests {

    @Test
    fun testIterableCombine() = kairosTest { network ->
        val stateA = MutableState("A")
        val stateB = MutableState("B")
        val list = listOf(stateA, stateB)

        val combined: State<List<String>> = list.combine()
        val results = mutableListOf<List<String>>()

        activateSpec(network) { combined.observeSync { results.add(it) } }
        runCurrent()
        assertEquals(listOf(listOf("A", "B")), results)

        stateA.setValue("A2")
        runCurrent()
        assertEquals(listOf(listOf("A", "B"), listOf("A2", "B")), results)
    }

    @Test
    fun testIterableCombineWithTransform() = kairosTest { network ->
        val stateA = MutableState(1)
        val stateB = MutableState(2)
        val list = listOf(stateA, stateB)

        val combined: State<Int> = list.combine { it.sum() }
        val results = mutableListOf<Int>()

        activateSpec(network) { combined.observeSync { results.add(it) } }
        runCurrent()
        assertEquals(listOf(3), results)

        stateA.setValue(10)
        runCurrent()
        assertEquals(listOf(3, 12), results)
    }
}
