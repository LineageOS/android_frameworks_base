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
import java.io.PrintWriter
import java.io.StringWriter
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [TuningManager].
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

    @Before
    fun setUp() {
        tuningManager = TuningManager(shellInit, shellCommandHandler, baseConfig)
    }

    @Test
    fun onShellCommand_set_invalidatesBaseCache_effectvely() {
        val key = "testSetEffect"
        val originalValue = 10
        val newValue = 20

        // Mock baseConfig to return values, simulating cache
        var callCount = 0
        whenever(baseConfig.getInt(any(), any())).doAnswer { invocation ->
            callCount++
            if (callCount == 1) originalValue else newValue
        }

        // Initial get, should fetch from baseConfig
        assertThat(tuningManager.getInt(key) { originalValue }).isEqualTo(originalValue)
        verify(baseConfig, times(1)).getInt(any(), any())

        // ADB set override
        val out = StringWriter()
        tuningManager.onShellCommand(arrayOf("set", key, "999"), PrintWriter(out))
        verify(baseConfig, times(1)).invalidateCache(key) // Interaction check

        // Get again, should still be override value
        assertThat(tuningManager.getInt(key) { originalValue }).isEqualTo(999)

        // Reset ADB override
        tuningManager.onShellCommand(arrayOf("reset", key), PrintWriter(out))
        verify(baseConfig, times(2)).invalidateCache(key) // Called again on reset

        // Get again, should now fetch the *new* value from baseConfig
        assertThat(tuningManager.getInt(key) { originalValue }).isEqualTo(newValue)
        verify(baseConfig, times(2)).getInt(any(), any()) // Base config was called again
    }

    @Test
    fun onShellCommand_reset_invalidatesBaseCacheForSetKeys_effectrively() {
        val key1 = "key1"
        val key2 = "key2"

        // Set initial overrides
        val out = StringWriter()
        tuningManager.onShellCommand(arrayOf("set", key1, "1"), PrintWriter(out))
        tuningManager.onShellCommand(arrayOf("set", key2, "val"), PrintWriter(out))

        verify(baseConfig, times(1)).invalidateCache(key1)
        verify(baseConfig, times(1)).invalidateCache(key2)

        // Setup baseConfig mock to return defaults
        whenever(baseConfig.getInt(argThat { this == key1 }, any())) doReturn 10
        whenever(baseConfig.getString(argThat { this == key2 }, any(), any())) doReturn "default"

        // Reset
        tuningManager.onShellCommand(arrayOf("reset"), PrintWriter(out))
        verify(baseConfig, times(2)).invalidateCache(key1)
        verify(baseConfig, times(2)).invalidateCache(key2)

        // Check that values now come from baseConfig
        assertThat(tuningManager.getInt(key1) { 10 }).isEqualTo(10)
        assertThat(tuningManager.getString(key2, emptyList()) { "default" }).isEqualTo("default")
        verify(baseConfig, times(1)).getInt(argThat { this == key1 }, any())
        verify(baseConfig, times(1)).getString(argThat { this == key2 }, any(), any())
    }

    @Test
    fun onShellCommand_options_noArgs_printsUsage() {
        val out = StringWriter()
        val pw = PrintWriter(out)
        val result = tuningManager.onShellCommand(arrayOf("options"), pw)
        assertThat(result).isFalse()
        assertThat(out.toString()).contains("Usage: options <key>")
    }

    @Test
    fun onShellCommand_options_keyNotRegistered_printsNotFound() {
        val out = StringWriter()
        val pw = PrintWriter(out)
        tuningManager.onShellCommand(arrayOf("options", "unknownKey"), pw)
        assertThat(out.toString()).contains("No options registered for key: unknownKey")
    }

    @Test
    fun onShellCommand_options_keyRegisteredWithNoOptions_printsNotFound() {
        val key = "keyWithOptions"
        // Call getString to register the key but with no options
        tuningManager.getString(key, emptyList()) { "default" }

        val out = StringWriter()
        val pw = PrintWriter(out)
        tuningManager.onShellCommand(arrayOf("options", key), pw)
        assertThat(out.toString()).contains("No options registered for key: $key")
    }

    @Test
    fun onShellCommand_options_keyRegisteredWithOptions_printsOptions() {
        val key = "keyWithOptions"
        val options = listOf("option1", "option2", "default")
        // Call getString to register the key and options
        tuningManager.getString(key, options) { "default" }

        val out = StringWriter()
        val pw = PrintWriter(out)
        tuningManager.onShellCommand(arrayOf("options", key), pw)
        assertThat(out.toString()).contains("Options for $key: $options")
    }

    @Test
    fun onShellCommand_dump_noKeysRegistered() {
        val out = StringWriter()
        val pw = PrintWriter(out)
        tuningManager.onShellCommand(arrayOf("dump"), pw)
        assertThat(out.toString()).contains("No keys registered yet.")
    }

    @Test
    fun onShellCommand_dump_withRegisteredKeys_showsDefaults() {
        // Register keys by calling getters
        whenever(baseConfig.getInt(eq("intKey"), any())) doReturn 123
        whenever(baseConfig.getFloat(eq("floatKey"), any())) doReturn 4.56f
        whenever(baseConfig.getBoolean(eq("boolKey"), any())) doReturn true
        whenever(baseConfig.getString(eq("stringKey"), any(), any())) doReturn "defaultVal"

        tuningManager.getInt("intKey") { 123 }
        tuningManager.getFloat("floatKey") { 4.56f }
        tuningManager.getBoolean("boolKey") { true }
        tuningManager.getString("stringKey", emptyList()) { "defaultVal" }

        val out = StringWriter()
        val pw = PrintWriter(out)
        tuningManager.onShellCommand(arrayOf("dump"), pw)

        val output = out.toString()
        assertThat(output).contains("Current tuning values:")
        assertThat(output).contains("  boolKey = true (Boolean)")
        assertThat(output).contains("  floatKey = 4.56 (Float)")
        assertThat(output).contains("  intKey = 123 (Int)")
        assertThat(output).contains("  stringKey = defaultVal (String)")
    }

    @Test
    fun onShellCommand_dump_withOverrides_showsOverridesAndDefaults() {
        // Register keys
        whenever(baseConfig.getInt(eq("intKey"), any())) doReturn 123
        whenever(baseConfig.getFloat(eq("floatKey"), any())) doReturn 4.56f
        whenever(baseConfig.getBoolean(eq("boolKey"), any())) doReturn true
        whenever(baseConfig.getString(eq("stringKey"), any(), any())) doReturn "defaultVal"

        tuningManager.getInt("intKey") { 123 }
        tuningManager.getFloat("floatKey") { 4.56f }
        tuningManager.getBoolean("boolKey") { true }
        tuningManager.getString("stringKey", emptyList()) { "defaultVal" }

        // Override some values
        val overrideOut = StringWriter()
        tuningManager.onShellCommand(arrayOf("set", "intKey", "999"), PrintWriter(overrideOut))
        tuningManager.onShellCommand(
            arrayOf("set", "stringKey", "overridden"),
            PrintWriter(overrideOut),
        )

        val out = StringWriter()
        val pw = PrintWriter(out)
        tuningManager.onShellCommand(arrayOf("dump"), pw)

        val output = out.toString()
        assertThat(output).contains("Current tuning values:")
        assertThat(output).contains("  boolKey = true (Boolean) [Default]")
        assertThat(output).contains("  floatKey = 4.56 (Float) [Default]")
        assertThat(output).contains("  intKey = 999 (Int) [ADB Override]")
        assertThat(output).contains("  stringKey = overridden (String) [ADB Override]")
    }

    @Test
    fun getInt_afterSetAndReset_revertsToBaseConfigDefault() {
        val key = "testResetReverts"
        val initialDefault = 123
        val overrideValue = 999

        // Phase 1: Initial get, establishes default
        whenever(baseConfig.getInt(eq(key), any())).thenAnswer { invocation ->
            val provider = invocation.getArgument<() -> Int>(1)
            provider() // Should return initialDefault
        }
        assertThat(tuningManager.getInt(key) { initialDefault }).isEqualTo(initialDefault)
        verify(baseConfig, times(1)).getInt(eq(key), any())

        // Phase 2: Set override
        val out = StringWriter()
        tuningManager.onShellCommand(
            arrayOf("set", key, overrideValue.toString()),
            PrintWriter(out),
        )
        assertThat(tuningManager.getInt(key) { initialDefault }).isEqualTo(overrideValue)
        verify(baseConfig, times(1)).invalidateCache(key)

        // Phase 3: Reset
        tuningManager.onShellCommand(arrayOf("reset", key), PrintWriter(out))
        verify(baseConfig, times(2)).invalidateCache(key)

        // Phase 4: Get after reset
        assertThat(tuningManager.getInt(key) { initialDefault }).isEqualTo(initialDefault)
        verify(baseConfig, times(2)).getInt(eq(key), any())
    }

    @Test
    fun onShellCommand_resetAll_clearsAllOverrides() {
        val key1 = "int1"
        val key2 = "str2"
        whenever(baseConfig.getInt(eq(key1), any())) doReturn 1
        whenever(baseConfig.getString(eq(key2), any(), any())) doReturn "d"
        tuningManager.getInt(key1) { 1 }
        tuningManager.getString(key2, emptyList()) { "d" }

        val out = StringWriter()
        tuningManager.onShellCommand(arrayOf("set", key1, "10"), PrintWriter(out))
        tuningManager.onShellCommand(arrayOf("set", key2, "new"), PrintWriter(out))

        assertThat(tuningManager.getInt(key1) { 1 }).isEqualTo(10)
        assertThat(tuningManager.getString(key2, emptyList()) { "d" }).isEqualTo("new")

        tuningManager.onShellCommand(arrayOf("reset"), PrintWriter(out))
        assertThat(out.toString()).contains("All tuning values reset.")
        verify(baseConfig, times(2)).invalidateCache(key1)
        verify(baseConfig, times(2)).invalidateCache(key2)

        assertThat(tuningManager.getInt(key1) { 1 }).isEqualTo(1)
        assertThat(tuningManager.getString(key2, emptyList()) { "d" }).isEqualTo("d")
    }

    @Test
    fun onShellCommand_resetSingleKey_clearsOnlySpecifiedKey() {
        val key1 = "int1"
        val key2 = "str2"
        whenever(baseConfig.getInt(eq(key1), any())) doReturn 1
        whenever(baseConfig.getString(eq(key2), any(), any())) doReturn "d"
        tuningManager.getInt(key1) { 1 }
        tuningManager.getString(key2, emptyList()) { "d" }

        val out = StringWriter()
        tuningManager.onShellCommand(arrayOf("set", key1, "10"), PrintWriter(out))
        tuningManager.onShellCommand(arrayOf("set", key2, "new"), PrintWriter(out))

        tuningManager.onShellCommand(arrayOf("reset", key1), PrintWriter(out))
        assertThat(out.toString()).contains("Tuning value for 'int1' reset.")

        verify(baseConfig, times(2)).invalidateCache(key1)
        verify(baseConfig, times(1)).invalidateCache(key2)

        assertThat(tuningManager.getInt(key1) { 1 }).isEqualTo(1)
        assertThat(tuningManager.getString(key2, emptyList()) { "d" }).isEqualTo("new")
    }

    @Test
    fun onShellCommand_resetSingleKey_keyNotSet() {
        val out = StringWriter()
        val result = tuningManager.onShellCommand(arrayOf("reset", "notSetKey"), PrintWriter(out))
        assertThat(result).isFalse()
        assertThat(out.toString()).contains("No active override for key 'notSetKey' to reset.")
    }

    @Test
    fun onShellCommand_reset_invalidArgs() {
        val out = StringWriter()
        val result =
            tuningManager.onShellCommand(arrayOf("reset", "key1", "key2"), PrintWriter(out))
        assertThat(result).isFalse()
        assertThat(out.toString()).contains("Usage: reset [key]")
    }

    @Test
    fun onShellCommand_set_invalidArgs() {
        val out = StringWriter()
        val result = tuningManager.onShellCommand(arrayOf("set", "key1"), PrintWriter(out))
        assertThat(result).isFalse()
        assertThat(out.toString()).contains("Usage: set <key> <value>")
    }

    @Test
    fun onShellCommand_set_stringWithInvalidOption_printsError() {
        val key = "testStringOptions"
        val options = listOf("one", "two")
        whenever(baseConfig.getString(eq(key), eq(options), any<() -> String>())).thenAnswer { inv
            ->
            inv.getArgument<() -> String>(2).invoke()
        }
        tuningManager.getString(key, options) { "one" }

        val out = StringWriter()
        val pw = PrintWriter(out)
        tuningManager.onShellCommand(arrayOf("set", key, "three"), pw)

        val output = out.toString()
        assertThat(output).contains("Error: Invalid value 'three' for key '$key'")
        assertThat(output).contains("Allowed options are: $options")

        assertThat(tuningManager.getString(key, options) { "one" }).isEqualTo("one")
    }

    @Test
    fun onShellCommand_set_stringWithValidOption_appliesOverride() {
        val key = "testStringOptions"
        val options = listOf("one", "two")
        whenever(baseConfig.getString(eq(key), eq(options), any<() -> String>())).thenAnswer { inv
            ->
            inv.getArgument<() -> String>(2).invoke()
        }
        tuningManager.getString(key, options) { "one" }

        val out = StringWriter()
        val pw = PrintWriter(out)
        tuningManager.onShellCommand(arrayOf("set", key, "two"), pw)

        val output = out.toString()
        assertThat(output).contains("Set testStringOptions = two (String)")
        assertThat(tuningManager.getString(key, options) { "one" }).isEqualTo("two")
    }
}
