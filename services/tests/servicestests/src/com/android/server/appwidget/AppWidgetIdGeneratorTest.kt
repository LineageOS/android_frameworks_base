/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.appwidget

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AppWidgetIdGeneratorTest {

    @Test
    fun setMinAppWidgetId() {
        val generator = AppWidgetIdGenerator()

        generator.setMinAppWidgetId(0, 10)
        assertThat(generator.peekNextAppWidgetId(0)).isEqualTo(10)

        // Lower min should not overwrite higher
        generator.setMinAppWidgetId(0, 5)
        assertThat(generator.peekNextAppWidgetId(0)).isEqualTo(10)

        // Higher min should overwrite
        generator.setMinAppWidgetId(0, 25)
        assertThat(generator.peekNextAppWidgetId(0)).isEqualTo(25)

        // When key absent and minWidgetId <= INVALID_APPWIDGET_ID + 1 (1)
        generator.setMinAppWidgetId(1, 1)
        assertThat(generator.getNextAppWidgetIds().indexOfKey(1)).isLessThan(0)
    }

    @Test
    fun incrementAndGetAppWidgetId() {
        val generator = AppWidgetIdGenerator()

        // First ID for user 0 pre-increments from (INVALID_APPWIDGET_ID + 1 = 1) to 2
        val id1 = generator.incrementAndGet(0)
        assertThat(id1).isEqualTo(2)
        assertThat(generator.peekNextAppWidgetId(0)).isEqualTo(2)

        // Second ID increments from 2 to 3
        val id2 = generator.incrementAndGet(0)
        assertThat(id2).isEqualTo(3)
        assertThat(generator.peekNextAppWidgetId(0)).isEqualTo(3)
    }

    @Test
    fun clearForUser() {
        val generator = AppWidgetIdGenerator()
        generator.setMinAppWidgetId(0, 10)
        assertThat(generator.peekNextAppWidgetId(0)).isEqualTo(10)

        generator.clearForUser(0)
        assertThat(generator.getNextAppWidgetIds().indexOfKey(0)).isLessThan(0)
    }

    @Test
    fun clear() {
        val generator = AppWidgetIdGenerator()
        generator.setMinAppWidgetId(0, 10)
        generator.setMinAppWidgetId(1, 20)
        assertThat(generator.peekNextAppWidgetId(0)).isEqualTo(10)
        assertThat(generator.peekNextAppWidgetId(1)).isEqualTo(20)

        generator.clear()
        assertThat(generator.getNextAppWidgetIds().size()).isEqualTo(0)
    }

    @Test
    fun concurrentAllocationsAreUniqueAndThreadSafe() {
        val generator = AppWidgetIdGenerator()
        val threadCount = 8
        val allocationsPerThread = 50
        val totalAllocations = threadCount * allocationsPerThread

        val executor = Executors.newFixedThreadPool(threadCount)
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(threadCount)
        val allocatedIds = ConcurrentHashMap.newKeySet<Int>()

        for (i in 0 until threadCount) {
            executor.execute {
                try {
                    startLatch.await()
                    for (j in 0 until allocationsPerThread) {
                        val id = generator.incrementAndGet(0)
                        allocatedIds.add(id)
                    }
                } finally {
                    doneLatch.countDown()
                }
            }
        }

        startLatch.countDown()
        assertThat(doneLatch.await(10, TimeUnit.SECONDS)).isTrue()
        executor.shutdown()

        assertThat(allocatedIds.size).isEqualTo(totalAllocations)
        assertThat(generator.peekNextAppWidgetId(0)).isEqualTo(totalAllocations + 1)
    }
}

