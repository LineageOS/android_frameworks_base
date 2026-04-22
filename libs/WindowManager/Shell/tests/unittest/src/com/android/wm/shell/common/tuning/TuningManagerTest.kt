/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.android.org/licenses/LICENSE-2.0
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
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellInit
import java.io.PrintWriter
import java.io.StringWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

/**
 * Tests for [TuningManager].
 *
 * Usage: atest WMShellUnitTests:TuningManagerTest
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class TuningManagerTest : ShellTestCase() {

    private lateinit var shellInit: ShellInit
    private lateinit var shellCommandHandler: ShellCommandHandler
    private lateinit var tuningManager: TuningManager

    @Before
    fun setUp() {
        val mainExecutor = TestShellExecutor()
        shellInit = ShellInit(mainExecutor)
        shellCommandHandler = mock<ShellCommandHandler>()
        // We assume the test environment is debuggable (Build.IS_DEBUGGABLE is true)
        tuningManager = TuningManager(shellInit, shellCommandHandler)
        // Initialize ShellInit to trigger TuningManager.onInit()
        shellInit.init()
    }

    @Test
    fun testNoRegistrationBeforeInit() {
        val mockHandler = mock<ShellCommandHandler>()
        val testInit = ShellInit(TestShellExecutor())
        val manager = TuningManager(testInit, mockHandler)

        // Verify that addCommandCallback has NOT been called yet
        verify(mockHandler, never()).addCommandCallback(any<String>(),
            any<ShellCommandHandler.ShellCommandActionHandler>(), any<Any>())

        // Trigger initialization
        testInit.init()

        // Now verify that the registration actually happened
        verify(mockHandler).addCommandCallback(eq("tuning"), eq(manager), eq(manager))
    }

    @Test
    fun testRegistration() {
        verify(shellCommandHandler).addCommandCallback(eq("tuning"), eq(tuningManager),
                eq(tuningManager))
    }

    @Test
    fun testGetDefaultValues() {
        assertEquals(10, tuningManager.getInt("key_int", 10))
        assertEquals(0.5f, tuningManager.getFloat("key_float", 0.5f), 0.01f)
        assertTrue(tuningManager.getBoolean("key_bool", true))
        assertEquals("default", tuningManager.getString("key_string", "default"))
    }

    @Test
    fun testSetInt() {
        val out = StringWriter()
        tuningManager.onShellCommand(arrayOf("set", "key", "123"), PrintWriter(out))

        assertEquals(123, tuningManager.getInt("key", 0))
        assertEquals(123f, tuningManager.getFloat("key", 0f), 0.01f)
    }

    @Test
    fun testSetFloat() {
        val out = StringWriter()
        tuningManager.onShellCommand(arrayOf("set", "key", "1.5"), PrintWriter(out))

        assertEquals(1.5f, tuningManager.getFloat("key", 0f), 0.01f)
        assertEquals(0, tuningManager.getInt("key", 0)) // Should return default for wrong type
    }

    @Test
    fun testSetBoolean() {
        val out = StringWriter()
        tuningManager.onShellCommand(arrayOf("set", "key", "true"), PrintWriter(out))
        assertTrue(tuningManager.getBoolean("key", false))

        tuningManager.onShellCommand(arrayOf("set", "key", "false"), PrintWriter(out))
        assertFalse(tuningManager.getBoolean("key", true))
    }

    @Test
    fun testSetString() {
        val out = StringWriter()
        tuningManager.onShellCommand(arrayOf("set", "key", "some_value"), PrintWriter(out))
        assertEquals("some_value", tuningManager.getString("key", "default"))
    }

    @Test
    fun testReset() {
        val out = StringWriter()
        tuningManager.onShellCommand(arrayOf("set", "key", "123"), PrintWriter(out))
        assertEquals(123, tuningManager.getInt("key", 0))

        tuningManager.onShellCommand(arrayOf("reset"), PrintWriter(out))
        assertEquals(0, tuningManager.getInt("key", 0))
    }

    @Test
    fun testList() {
        val out = StringWriter()
        tuningManager.onShellCommand(arrayOf("set", "key1", "123"), PrintWriter(out))
        tuningManager.onShellCommand(arrayOf("set", "key2", "true"), PrintWriter(out))

        val listOut = StringWriter()
        tuningManager.onShellCommand(arrayOf("list"), PrintWriter(listOut))

        val output = listOut.toString()
        assertTrue(output.contains("key1 = 123 (Integer)"))
        assertTrue(output.contains("key2 = true (Boolean)"))
    }

    @Test
    fun testKeysCommand() {
        // Access some keys to register them
        tuningManager.getInt("int_key", 1)
        tuningManager.getFloat("float_key", 1f)
        tuningManager.getBoolean("bool_key", true)
        tuningManager.getString("string_key", "s")

        val out = StringWriter()
        tuningManager.onShellCommand(arrayOf("keys"), PrintWriter(out))

        val output = out.toString()
        assertTrue(output.contains("int_key (Int)"))
        assertTrue(output.contains("float_key (Float)"))
        assertTrue(output.contains("bool_key (Boolean)"))
        assertTrue(output.contains("string_key (String)"))
    }

    @Test
    fun testInvalidCommand() {
        val out = StringWriter()
        val result = tuningManager.onShellCommand(arrayOf("unknown"), PrintWriter(out))
        assertFalse(result)
        assertTrue(out.toString().contains("Invalid command: unknown"))
    }
}
