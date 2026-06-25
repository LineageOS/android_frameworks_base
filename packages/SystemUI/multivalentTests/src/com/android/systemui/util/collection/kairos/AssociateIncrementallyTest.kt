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

package com.android.systemui.util.collection.kairos

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kairos.Incremental
import com.android.systemui.kairos.MutableState
import com.android.systemui.kairos.State
import com.android.systemui.kairos.launchKairosNetwork
import com.android.systemui.kairos.map
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class AssociateIncrementallyTest : SysuiTestCase() {

    data class TestItem(val id: Int, val value: String)

    @Test
    fun testAssociateIncrementally() = runTest {
        val network = backgroundScope.launchKairosNetwork()
        runCurrent()

        val sourceList = MutableState(listOf<TestItem>())

        lateinit var incremental: Incremental<Int, State<String>>

        backgroundScope.launch {
            network.activateSpec {
                incremental =
                    sourceList
                        .associateIncrementally(
                            extractKey = { it.id },
                            initializeValue = { _, stateT -> stateT.map { it.value } },
                        )
                        .applyStateful()
            }
        }
        runCurrent()

        // Initial state: empty
        var currentMap = network.transact { incremental.sample() }
        assertTrue(currentMap.isEmpty())

        // Add item 1
        sourceList.setValue(listOf(TestItem(1, "a")))
        runCurrent()

        currentMap = network.transact { incremental.sample() }
        assertEquals(1, currentMap.size)
        val state1 = currentMap[1]!!
        assertEquals("a", network.transact { state1.sample() })

        // Update item 1
        sourceList.setValue(listOf(TestItem(1, "b")))
        runCurrent()

        currentMap = network.transact { incremental.sample() }
        assertEquals(1, currentMap.size)
        // Verify it is the SAME State instance
        assertTrue(state1 === currentMap[1])
        // Verify its value updated
        assertEquals("b", network.transact { state1.sample() })

        // Add item 2
        sourceList.setValue(listOf(TestItem(1, "b"), TestItem(2, "c")))
        runCurrent()

        currentMap = network.transact { incremental.sample() }
        assertEquals(2, currentMap.size)
        val state2 = currentMap[2]!!
        assertEquals("c", network.transact { state2.sample() })

        // Remove item 1
        sourceList.setValue(listOf(TestItem(2, "c")))
        runCurrent()

        currentMap = network.transact { incremental.sample() }
        assertEquals(1, currentMap.size)
        assertNull(currentMap[1])
        assertTrue(state2 === currentMap[2])

        // Verify that the "dead" state1 still returns its last known value instead of crashing
        assertEquals("b", network.transact { state1.sample() })
    }
}
