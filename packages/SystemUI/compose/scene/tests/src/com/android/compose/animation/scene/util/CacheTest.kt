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

package com.android.compose.animation.scene.util

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CacheTest {

    @Test
    fun referenceCache_cachesByReferenceEquality() {
        var computations = 0
        val expectedString = "value"
        val cache =
            Cache<Any, String> {
                computations++
                expectedString
            }

        val key1 = Any()
        val key2 = Any()

        // First lookup: computes
        val res1 = cache.get(key1)
        assertThat(res1).isEqualTo(expectedString)
        assertThat(computations).isEqualTo(1)

        // Second lookup with same reference key: cached
        val res2 = cache.get(key1)
        assertThat(res2).isEqualTo(expectedString)
        assertThat(computations).isEqualTo(1)

        // Third lookup with different reference key: computes
        val res3 = cache.get(key2)
        assertThat(res3).isEqualTo(expectedString)
        assertThat(computations).isEqualTo(2)
    }

    @Test
    fun referenceCache_distinguishesValueEqualButReferenceUnequalKeys() {
        var computations = 0
        val cache =
            Cache<String, String> {
                computations++
                "value"
            }

        // Two separate String instances that are value-equal (==) but reference-unequal (!==)
        val key1 = "test_string"
        val key2 = String("test_string".toCharArray())

        assertThat(key1).isEqualTo(key2)
        assertThat(key1).isNotSameInstanceAs(key2)

        // First lookup: computes
        cache.get(key1)
        assertThat(computations).isEqualTo(1)

        // Second lookup with reference-unequal key (even if value-equal): computes again
        cache.get(key2)
        assertThat(computations).isEqualTo(2)
    }

    @Test
    fun twoKeyReferenceCache_cachesByReferenceEqualityOfBothKeys() {
        var computations = 0
        val cache =
            Cache<Any, Any, String> { _, _ ->
                computations++
                "value"
            }

        val a1 = Any()
        val a2 = Any()
        val b1 = Any()
        val b2 = Any()

        // First lookup: computes
        cache.get(a1, b1)
        assertThat(computations).isEqualTo(1)

        // Second lookup with identical references: cached
        cache.get(a1, b1)
        assertThat(computations).isEqualTo(1)

        // Key 1 changes: computes
        cache.get(a2, b1)
        assertThat(computations).isEqualTo(2)

        // Key 2 changes: computes
        cache.get(a2, b2)
        assertThat(computations).isEqualTo(3)
    }

    @Test
    fun twoKeyReferenceCache_distinguishesValueEqualButReferenceUnequalKeys() {
        var computations = 0
        val cache =
            Cache<String, String, String> { _, _ ->
                computations++
                "value"
            }

        val keyA1 = "keyA"
        val keyA2 = String("keyA".toCharArray())
        val keyB1 = "keyB"
        val keyB2 = String("keyB".toCharArray())

        // First lookup: computes
        cache.get(keyA1, keyB1)
        assertThat(computations).isEqualTo(1)

        // Second lookup with reference-unequal key1: computes again
        cache.get(keyA2, keyB1)
        assertThat(computations).isEqualTo(2)

        // Third lookup with reference-unequal key2: computes again
        cache.get(keyA2, keyB2)
        assertThat(computations).isEqualTo(3)
    }

    @Test
    fun referenceCache_evictsOldKeyOnAlternatingQueries() {
        var computations = 0
        val cache =
            Cache<Any, String> {
                computations++
                "value"
            }

        val key1 = Any()
        val key2 = Any()

        cache.get(key1)
        assertThat(computations).isEqualTo(1)

        cache.get(key2)
        assertThat(computations).isEqualTo(2)

        // Key 1 was evicted, so it must compute again
        cache.get(key1)
        assertThat(computations).isEqualTo(3)
    }

    @Test
    fun twoKeyReferenceCache_evictsOldKeysOnAlternatingQueries() {
        var computations = 0
        val cache =
            Cache<Any, Any, String> { _, _ ->
                computations++
                "value"
            }

        val a1 = Any()
        val b1 = Any()
        val a2 = Any()
        val b2 = Any()

        cache.get(a1, b1)
        assertThat(computations).isEqualTo(1)

        cache.get(a2, b2)
        assertThat(computations).isEqualTo(2)

        // (a1, b1) was evicted, so it must compute again
        cache.get(a1, b1)
        assertThat(computations).isEqualTo(3)
    }
}
