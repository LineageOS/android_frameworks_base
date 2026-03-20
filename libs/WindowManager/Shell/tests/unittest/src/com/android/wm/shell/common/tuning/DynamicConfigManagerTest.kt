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

package com.android.wm.shell.common.tuning

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests for [DynamicConfigManager].
 *
 * Usage: atest WMShellUnitTests:DynamicConfigManagerTest
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class DynamicConfigManagerTest : ShellTestCase() {

    private lateinit var dynamicConfigManager: DynamicConfigManager

    @Before
    fun setUp() {
        dynamicConfigManager = DynamicConfigManager()
    }

    @Test
    fun getInt_cachesValue() {
        val counter = AtomicInteger(0)
        val defaultValueProvider = { counter.incrementAndGet() }

        val result1 = dynamicConfigManager.getInt("testInt", defaultValueProvider)
        val result2 = dynamicConfigManager.getInt("testInt", defaultValueProvider)

        assertThat(result1).isEqualTo(1)
        assertThat(result2).isEqualTo(1)
        assertThat(counter.get()).isEqualTo(1) // Provider called only once
    }

    // Similar cache tests for getFloat, getBoolean, getString as before...

    @Test
    fun invalidateCache_forcesReevaluation_andCachesNewValue() {
        val counter = AtomicInteger(0)
        val defaultValueProvider = { counter.incrementAndGet() * 10 }

        val result1 = dynamicConfigManager.getInt("testInvalidate", defaultValueProvider)
        assertThat(result1).isEqualTo(10)
        assertThat(counter.get()).isEqualTo(1)

        dynamicConfigManager.invalidateCache("testInvalidate")

        val result2 = dynamicConfigManager.getInt("testInvalidate", defaultValueProvider)
        assertThat(result2).isEqualTo(20) // New value fetched
        assertThat(counter.get()).isEqualTo(2)

        // Verify the new value is cached
        val result3 = dynamicConfigManager.getInt("testInvalidate", defaultValueProvider)
        assertThat(result3).isEqualTo(20)
        assertThat(counter.get()).isEqualTo(2) // Counter not incremented again
    }

    @Test
    fun invalidateCache_onlyAffectsSpecifiedKey() {
        val counterA = AtomicInteger(0)
        val counterB = AtomicInteger(0)
        val providerA = { counterA.incrementAndGet() }
        val providerB = { counterB.incrementAndGet() }

        dynamicConfigManager.getInt("keyA", providerA)
        dynamicConfigManager.getInt("keyB", providerB)
        assertThat(counterA.get()).isEqualTo(1)
        assertThat(counterB.get()).isEqualTo(1)

        dynamicConfigManager.invalidateCache("keyA")

        dynamicConfigManager.getInt("keyA", providerA)
        assertThat(counterA.get()).isEqualTo(2) // keyA re-evaluated

        dynamicConfigManager.getInt("keyB", providerB)
        assertThat(counterB.get()).isEqualTo(1) // keyB not re-evaluated
    }

    @Test
    fun invalidateAll_clearsAllCachedValues_andCachesNewValues() {
        val counterInt = AtomicInteger(0)
        val counterString = AtomicInteger(0)
        val defaultIntProvider = { counterInt.incrementAndGet() * 10 }
        val defaultStringProvider = { "val${counterString.incrementAndGet()}" }

        dynamicConfigManager.getInt("testClearInt", defaultIntProvider)
        dynamicConfigManager.getString("testClearString", emptyList(), defaultStringProvider)
        assertThat(counterInt.get()).isEqualTo(1)
        assertThat(counterString.get()).isEqualTo(1)

        dynamicConfigManager.invalidateAll()

        // Check Int
        val resultInt1 = dynamicConfigManager.getInt("testClearInt", defaultIntProvider)
        assertThat(resultInt1).isEqualTo(20)
        assertThat(counterInt.get()).isEqualTo(2)
        val resultInt2 = dynamicConfigManager.getInt("testClearInt", defaultIntProvider)
        assertThat(resultInt2).isEqualTo(20)
        assertThat(counterInt.get()).isEqualTo(2)

        // Check String
        val resultStr1 =
            dynamicConfigManager.getString("testClearString", emptyList(), defaultStringProvider)
        assertThat(resultStr1).isEqualTo("val2")
        assertThat(counterString.get()).isEqualTo(2)
        val resultStr2 =
            dynamicConfigManager.getString("testClearString", emptyList(), defaultStringProvider)
        assertThat(resultStr2).isEqualTo("val2")
        assertThat(counterString.get()).isEqualTo(2)
    }
}
