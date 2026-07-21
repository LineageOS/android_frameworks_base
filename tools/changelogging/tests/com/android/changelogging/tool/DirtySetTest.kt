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

package com.android.changelogging.tool

import android.graphics.ChangeLog_DirtySet
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test

class DirtySetTest {
    @After
    fun tearDown() {
        ChangeLog_DirtySet.disable()
    }

    @Test
    fun addElementWhenDisabled() {
        ChangeLog_DirtySet.disable()

        ChangeLog_DirtySet.add(10)
        assertThat(ChangeLog_DirtySet.contains(10)).isFalse()

        ChangeLog_DirtySet.enable()
        assertThat(ChangeLog_DirtySet.contains(10)).isFalse()
    }

    @Test
    fun addElementWhenEnabled() {
        ChangeLog_DirtySet.enable()

        ChangeLog_DirtySet.add(10)
        assertThat(ChangeLog_DirtySet.contains(10)).isTrue()
        assertThat(ChangeLog_DirtySet.contains(9999)).isFalse()
    }

    @Test
    fun containsAnyElementWhenFull() {
        ChangeLog_DirtySet.enable()

        // Considered full when load factor >= 0.5
        addElements(ChangeLog_DirtySet.INITIAL_CAPACITY / 2)

        // 9999 was not added, but returns true because it is full
        assertThat(ChangeLog_DirtySet.contains(9999)).isTrue()
    }

    @Test
    fun expandsCapacityWhenFull() {
        ChangeLog_DirtySet.enable()

        val INITIAL_CAPACITY = ChangeLog_DirtySet.INITIAL_CAPACITY
        val EXPANDED_CAPACITY = 2 * INITIAL_CAPACITY

        // Doesn't expand because not full
        addElements(INITIAL_CAPACITY / 2 - 1)
        ChangeLog_DirtySet.clearAndExpandCapacityIfNeeded()
        assertThat(ChangeLog_DirtySet.capacity()).isEqualTo(INITIAL_CAPACITY)

        // Expands because full
        addElements(INITIAL_CAPACITY / 2) // Considered full when load factor >= 0.5
        ChangeLog_DirtySet.clearAndExpandCapacityIfNeeded()
        assertThat(ChangeLog_DirtySet.capacity()).isEqualTo(EXPANDED_CAPACITY)

        // Can hold more elements now
        addElements(EXPANDED_CAPACITY / 2 - 1)
        ChangeLog_DirtySet.clearAndExpandCapacityIfNeeded()
        assertThat(ChangeLog_DirtySet.capacity()).isEqualTo(EXPANDED_CAPACITY)
    }

    private fun addElements(count: Int) {
        for (i in 1..count) {
            ChangeLog_DirtySet.add(i)
        }
    }
}
