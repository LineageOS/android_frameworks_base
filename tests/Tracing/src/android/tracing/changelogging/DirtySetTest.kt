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

package android.tracing.changelogging

import com.google.common.truth.Truth.assertThat

import org.junit.After
import org.junit.Test

class DirtySetTest {
    @After
    fun tearDown() {
        DirtySet.disable()
    }

    @Test
    fun addElementWhenDisabled() {
        DirtySet.disable()

        DirtySet.add(10)
        assertThat(DirtySet.contains(10)).isFalse()

        DirtySet.enable()
        assertThat(DirtySet.contains(10)).isFalse()
    }

    @Test
    fun addElementWhenEnabled() {
        DirtySet.enable()

        DirtySet.add(10)
        assertThat(DirtySet.contains(10)).isTrue()
        assertThat(DirtySet.contains(9999)).isFalse()
    }

    @Test
    fun containsAnyElementWhenFull() {
        DirtySet.enable()

        // Considered full when load factor >= 0.5
        addElements(DirtySet.INITIAL_CAPACITY / 2)

        // 9999 was not added, but returns true because it is full
        assertThat(DirtySet.contains(9999)).isTrue()
    }

    @Test
    fun expandsCapacityWhenFull() {
        DirtySet.enable()

        val INITIAL_CAPACITY = DirtySet.INITIAL_CAPACITY
        val EXPANDED_CAPACITY = 2 * INITIAL_CAPACITY

        // Doesn't expand because not full
        addElements(INITIAL_CAPACITY / 2 - 1)
        DirtySet.clearAndExpandCapacityIfNeeded()
        assertThat(DirtySet.capacity()).isEqualTo(INITIAL_CAPACITY)

        // Expands because full
        addElements(INITIAL_CAPACITY / 2) // Considered full when load factor >= 0.5
        DirtySet.clearAndExpandCapacityIfNeeded()
        assertThat(DirtySet.capacity()).isEqualTo(EXPANDED_CAPACITY)

        // Can hold more elements now
        addElements(EXPANDED_CAPACITY / 2 - 1)
        DirtySet.clearAndExpandCapacityIfNeeded()
        assertThat(DirtySet.capacity()).isEqualTo(EXPANDED_CAPACITY)
    }

    private fun addElements(count: Int) {
        for (i in 1..count) {
            DirtySet.add(i)
        }
    }
}
