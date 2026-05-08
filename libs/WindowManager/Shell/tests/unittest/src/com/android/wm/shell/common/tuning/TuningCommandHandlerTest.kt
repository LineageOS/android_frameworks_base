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
import java.io.PrintWriter
import java.io.StringWriter
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Unit tests for [TuningCommandHandler].
 *
 * Usage: atest WMShellUnitTests:TuningCommandHandlerTest
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class TuningCommandHandlerTest : ShellTestCase() {

    private val shellInit: ShellInit = mock<ShellInit>()
    private val shellCommandHandler: ShellCommandHandler = mock<ShellCommandHandler>()
    private val baseConfig: DynamicConfigManager = mock<DynamicConfigManager>()

    private lateinit var tuningManager: TuningManager
    private lateinit var commandHandler: TuningCommandHandler

    @Before
    fun setUp() {
        whenever(baseConfig.getInt(any(), any())).thenAnswer { invocation ->
            invocation.getArgument<() -> Int>(1).invoke()
        }
        whenever(baseConfig.getString(any(), any(), any())).thenAnswer { invocation ->
            invocation.getArgument<() -> String>(2).invoke()
        }

        val commandHandlerLazy = mock<Lazy<TuningCommandHandler>>()
        tuningManager =
            TuningManager(shellInit, shellCommandHandler, baseConfig, commandHandlerLazy)
        commandHandler = TuningCommandHandler(tuningManager)
        whenever(commandHandlerLazy.get()) doReturn commandHandler
    }

    @Test
    fun onShellCommand_set_invalidArgs() {
        val out = StringWriter()
        val result = commandHandler.onShellCommand(arrayOf("set", "key1"), PrintWriter(out))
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
        val result = commandHandler.onShellCommand(arrayOf("set", key, "three"), PrintWriter(out))

        assertThat(result).isTrue()
        val output = out.toString()
        assertThat(output).contains("Error: Invalid value 'three' for key '$key'")
        assertThat(output).contains("Allowed options are: $options")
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
        val result = commandHandler.onShellCommand(arrayOf("set", key, "two"), PrintWriter(out))

        assertThat(result).isTrue()
        assertThat(out.toString()).contains("Set testStringOptions = two (String)")
        assertThat(tuningManager.getString(key, options) { "one" }).isEqualTo("two")
    }

    @Test
    fun onShellCommand_options_noArgs_printsUsage() {
        val out = StringWriter()
        val result = commandHandler.onShellCommand(arrayOf("options"), PrintWriter(out))
        assertThat(result).isFalse()
        assertThat(out.toString()).contains("Usage: options <key>")
    }

    @Test
    fun onShellCommand_options_keyNotRegistered_printsNotFound() {
        val out = StringWriter()
        val result =
            commandHandler.onShellCommand(arrayOf("options", "unknownKey"), PrintWriter(out))
        assertThat(result).isTrue()
        assertThat(out.toString()).contains("No options registered for key: unknownKey")
    }

    @Test
    fun onShellCommand_options_keyRegisteredWithOptions_printsOptions() {
        val key = "keyWithOptions"
        val options = listOf("option1", "option2", "default")
        tuningManager.getString(key, options) { "default" }

        val out = StringWriter()
        val result = commandHandler.onShellCommand(arrayOf("options", key), PrintWriter(out))
        assertThat(result).isTrue()
        assertThat(out.toString()).contains("Options for $key: $options")
    }

    @Test
    fun onShellCommand_dump_noKeysRegistered() {
        val out = StringWriter()
        val result = commandHandler.onShellCommand(arrayOf("dump"), PrintWriter(out))
        assertThat(result).isTrue()
        assertThat(out.toString()).contains("No keys registered yet.")
    }

    @Test
    fun onShellCommand_dump_showsOverridesAndDefaults() {
        val intKey = "intKey"
        val strKey = "stringKey"

        whenever(baseConfig.getInt(eq(intKey), any())) doReturn 123
        whenever(baseConfig.getString(eq(strKey), any(), any())) doReturn "defaultVal"

        tuningManager.getInt(intKey) { 123 }
        tuningManager.getString(strKey, emptyList()) { "defaultVal" }

        tuningManager.setOverride(intKey, "999")

        val out = StringWriter()
        val result = commandHandler.onShellCommand(arrayOf("dump"), PrintWriter(out))

        assertThat(result).isTrue()
        val output = out.toString()
        assertThat(output).contains("Current tuning values:")
        assertThat(output).contains("  intKey = 999 (Int) [ADB Override]")
        assertThat(output).contains("  stringKey = defaultVal (String) [Default]")
    }

    @Test
    fun onShellCommand_resetAll_clearsAllOverrides() {
        val key1 = "int1"
        tuningManager.getInt(key1) { 1 }
        tuningManager.setOverride(key1, "10")

        val out = StringWriter()
        val result = commandHandler.onShellCommand(arrayOf("reset"), PrintWriter(out))
        assertThat(result).isTrue()
        assertThat(out.toString()).contains("All tuning values reset.")
        assertThat(tuningManager.getInt(key1) { 1 }).isEqualTo(1)
    }

    @Test
    fun onShellCommand_resetSingleKey_clearsOnlySpecifiedKey() {
        val key = "int1"
        tuningManager.getInt(key) { 1 }
        tuningManager.setOverride(key, "10")

        val out = StringWriter()
        val result = commandHandler.onShellCommand(arrayOf("reset", key), PrintWriter(out))
        assertThat(result).isTrue()
        assertThat(out.toString()).contains("Tuning value for 'int1' reset.")
        assertThat(tuningManager.getInt(key) { 1 }).isEqualTo(1)
    }

    @Test
    fun onShellCommand_resetSingleKey_keyNotSet() {
        val key = "notSetKey"
        val out = StringWriter()
        val result = commandHandler.onShellCommand(arrayOf("reset", key), PrintWriter(out))
        assertThat(result).isFalse()
        assertThat(out.toString()).contains("No active override for key 'notSetKey' to reset.")
    }

    @Test
    fun onShellCommand_reset_invalidArgs() {
        val out = StringWriter()
        val result =
            commandHandler.onShellCommand(arrayOf("reset", "key1", "key2"), PrintWriter(out))
        assertThat(result).isFalse()
        assertThat(out.toString()).contains("Usage: reset [key]")
    }

    @Test
    fun onShellCommand_list_noOverrides() {
        val out = StringWriter()
        val result = commandHandler.onShellCommand(arrayOf("list"), PrintWriter(out))
        assertThat(result).isTrue()
        assertThat(out.toString()).contains("No active ADB overrides.")
    }

    @Test
    fun onShellCommand_list_withOverrides() {
        val key = "strKey"
        tuningManager.getString(key, emptyList()) { "default" }
        tuningManager.setOverride(key, "custom")

        val out = StringWriter()
        val result = commandHandler.onShellCommand(arrayOf("list"), PrintWriter(out))

        assertThat(result).isTrue()
        assertThat(out.toString()).contains("strKey = custom (String)")
    }

    @Test
    fun onShellCommand_keys_noKeys() {
        val out = StringWriter()
        val result = commandHandler.onShellCommand(arrayOf("keys"), PrintWriter(out))
        assertThat(result).isTrue()
        assertThat(out.toString()).contains("No keys registered yet.")
    }

    @Test
    fun onShellCommand_keys_withKeys() {
        tuningManager.getInt("intKey") { 1 }

        val out = StringWriter()
        val result = commandHandler.onShellCommand(arrayOf("keys"), PrintWriter(out))

        assertThat(result).isTrue()
        assertThat(out.toString()).contains("Available tuning keys (discovered):")
        assertThat(out.toString()).contains("intKey (Int)")
    }

    @Test
    fun onShellCommand_invalidCommand() {
        val out = StringWriter()
        val result = commandHandler.onShellCommand(arrayOf("unknownCommand"), PrintWriter(out))
        assertThat(result).isFalse()
        assertThat(out.toString()).contains("Invalid command: unknownCommand")
    }

    @Test
    fun onShellCommand_emptyArgs() {
        val out = StringWriter()
        val result = commandHandler.onShellCommand(emptyArray(), PrintWriter(out))
        assertThat(result).isFalse()
    }

    @Test
    fun printShellCommandHelp() {
        val out = StringWriter()
        commandHandler.printShellCommandHelp(PrintWriter(out), "prefix:")
        assertThat(out.toString()).contains("prefix:tuning set <key> <value>")
    }
}
