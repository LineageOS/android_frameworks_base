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
class ModeTests {

    @Test
    fun testBuildModeTransition() = kairosTest { network ->
        val triggerToB = MutableEvents<Unit>()
        val triggerToA = MutableEvents<Unit>()

        lateinit var modeA: BuildMode<String>
        lateinit var modeB: BuildMode<String>

        modeA = BuildMode { "A" to triggerToB.map { modeB } }

        modeB = BuildMode { "B" to triggerToA.map { modeA } }

        val results = mutableListOf<String>()

        activateSpec(network) {
            val state: State<String> = modeA.compiledBuildSpec.applySpec()
            state.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf("A"), results)

        triggerToB.emit(Unit)
        runCurrent()
        assertEquals(listOf("A", "B"), results)

        triggerToA.emit(Unit)
        runCurrent()
        assertEquals(listOf("A", "B", "A"), results)
    }

    @Test
    fun testStatefulModeTransition() = kairosTest { network ->
        val triggerToB = MutableEvents<Unit>()
        val triggerToA = MutableEvents<Unit>()

        lateinit var modeA: StatefulMode<String>
        lateinit var modeB: StatefulMode<String>

        modeA = StatefulMode { "A" to triggerToB.map { modeB } }

        modeB = StatefulMode { "B" to triggerToA.map { modeA } }

        val results = mutableListOf<String>()

        activateSpec(network) {
            val state = modeA.compiledStateful.applyStateful()
            state.observeSync { results.add(it) }
        }
        runCurrent()
        assertEquals(listOf("A"), results)

        triggerToB.emit(Unit)
        runCurrent()
        assertEquals(listOf("A", "B"), results)

        triggerToA.emit(Unit)
        runCurrent()
        assertEquals(listOf("A", "B", "A"), results)
    }
}
