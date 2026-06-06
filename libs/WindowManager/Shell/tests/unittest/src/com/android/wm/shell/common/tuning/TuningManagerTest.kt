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
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellInit
import com.google.common.truth.Truth.assertThat
import dagger.Lazy
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Unit tests for the core [TuningManager] (ConfigProvider & state).
 *
 * Usage: atest WMShellUnitTests:TuningManagerTest
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class TuningManagerTest : ShellTestCase() {

    private val shellInit: ShellInit = mock<ShellInit>()
    private val shellCommandHandler: ShellCommandHandler = mock<ShellCommandHandler>()
    private val baseConfig: DynamicConfigManager = mock<DynamicConfigManager>()

    private lateinit var tuningManager: TuningManager
    private lateinit var initCallback: Runnable

    @Before
    fun setUp() {
        whenever(shellInit.addInitCallback(any<Runnable>(), any<Any>())).thenAnswer { invocation ->
            initCallback = invocation.getArgument<Runnable>(0)
            null
        }

        // Mock the Lazy command handler since we are not testing CLI here
        val commandHandlerLazy = mock<Lazy<TuningCommandHandler>>()
        tuningManager =
            TuningManager(shellInit, shellCommandHandler, baseConfig, commandHandlerLazy)

        if (::initCallback.isInitialized) {
            initCallback.run()
        }
    }

    @Test
    fun getInt_noOverride_returnsBaseConfigValue() {
        val key = "myKey"
        whenever(baseConfig.getInt(eq(key), any())) doReturn 42

        val result = tuningManager.getInt(key) { 0 }

        assertThat(result).isEqualTo(42)
        verify(baseConfig).getInt(eq(key), any())
    }

    @Test
    fun getInt_withOverride_returnsOverrideValue() {
        val key = "myKey"
        tuningManager.setOverride(key, "999")
        val result = tuningManager.getInt(key) { 0 }

        assertThat(result).isEqualTo(999)
        // Should NOT call baseConfig since it's overridden
        verify(baseConfig, times(0)).getInt(eq(key), any())
    }

    @Test
    fun getFloat_withOverride_returnsOverrideValue() {
        val key = "myKey"
        tuningManager.setOverride(key, "4.56")
        val result = tuningManager.getFloat(key) { 0f }

        assertThat(result).isEqualTo(4.56f)
    }

    @Test
    fun getBoolean_withOverride_returnsOverrideValue() {
        val key = "myKey"
        tuningManager.setOverride(key, "true")
        val result = tuningManager.getBoolean(key) { false }

        assertThat(result).isTrue()
    }

    @Test
    fun getString_withOverride_returnsOverrideValue() {
        val key = "myKey"
        tuningManager.setOverride(key, "hello")
        val result = tuningManager.getString(key, emptyList()) { "default" }

        assertThat(result).isEqualTo("hello")
    }

    @Test
    fun setOverride_invalidatesBaseCache() {
        val key = "testSetEffect"
        tuningManager.getInt(key) { 10 }

        tuningManager.setOverride(key, "999")

        verify(baseConfig).invalidateCache(key)
    }

    @Test
    fun clearOverride_invalidatesBaseCacheAndReverts() {
        val key = "testResetReverts"
        val initialDefault = 123
        val overrideValue = 999

        whenever(baseConfig.getInt(eq(key), any())).thenAnswer { invocation ->
            invocation.getArgument<() -> Int>(1).invoke()
        }

        // 1. Initial get (default)
        assertThat(tuningManager.getInt(key) { initialDefault }).isEqualTo(initialDefault)

        // 2. Set override
        tuningManager.setOverride(key, overrideValue.toString())
        verify(baseConfig).invalidateCache(key)
        assertThat(tuningManager.getInt(key) { initialDefault }).isEqualTo(overrideValue)

        // 3. Clear override
        val cleared = tuningManager.clearOverride(key)
        assertThat(cleared).isTrue()
        verify(baseConfig, times(2)).invalidateCache(key)

        // 4. Get after clear (should fetch default again)
        assertThat(tuningManager.getInt(key) { initialDefault }).isEqualTo(initialDefault)
    }

    @Test
    fun clearAllOverrides_clearsAllAndInvalidates() {
        val key1 = "int1"
        val key2 = "str2"
        tuningManager.getInt(key1) { 1 }
        tuningManager.getString(key2, emptyList()) { "d" }

        tuningManager.setOverride(key1, "10")
        tuningManager.setOverride(key2, "new")

        verify(baseConfig).invalidateCache(key1)
        verify(baseConfig).invalidateCache(key2)

        tuningManager.clearAllOverrides()

        verify(baseConfig, times(2)).invalidateCache(key1)
        verify(baseConfig, times(2)).invalidateCache(key2)

        // Ensure they reverted
        whenever(baseConfig.getInt(eq(key1), any())) doReturn 1
        whenever(baseConfig.getString(eq(key2), any(), any())) doReturn "d"

        assertThat(tuningManager.getInt(key1) { 1 }).isEqualTo(1)
        assertThat(tuningManager.getString(key2, emptyList()) { "d" }).isEqualTo("d")
    }

    @Test
    fun clearOverride_keyNotSet_returnsFalse() {
        val cleared = tuningManager.clearOverride("notSetKey")
        assertThat(cleared).isFalse()
    }
}
