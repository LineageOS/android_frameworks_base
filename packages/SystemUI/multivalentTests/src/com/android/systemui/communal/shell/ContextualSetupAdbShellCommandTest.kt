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

package com.android.systemui.communal.shell

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.communal.contextualSetupRepository
import com.android.systemui.communal.data.repository.ContextualSetupRepository
import com.android.systemui.communal.data.repository.SetupState
import com.android.systemui.communal.domain.definition.fake.FakeContextualSetupDefinition
import com.android.systemui.communal.fake
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.statusbar.commandline.commandRegistry
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.Executor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class ContextualSetupAdbShellCommandTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val repository = kosmos.contextualSetupRepository.fake
    private val commandRegistry = kosmos.commandRegistry

    private val definition1 = FakeContextualSetupDefinition("flow_1")
    private val definition2 = FakeContextualSetupDefinition("flow_2")

    private lateinit var underTest: ContextualSetupAdbShellCommand

    @Before
    fun setUp() {
        underTest =
            ContextualSetupAdbShellCommand(
                repository = repository,
                commandRegistry = commandRegistry,
                definitions = setOf(definition1, definition2),
                bgExecutor = Executor { it.run() },
                bgScope = kosmos.applicationCoroutineScope,
            )

        underTest.register()
    }

    @Test
    fun execute_resetValidFlow_resetsRepositoryAndPrintsSuccess() =
        kosmos.runTest {
            repository.complete("flow_1")

            val stringWriter = StringWriter()
            commandRegistry.onShellCommand(
                PrintWriter(stringWriter),
                arrayOf(ContextualSetupAdbShellCommand.COMMAND_ROOT, "reset", "flow_1"),
            )

            kosmos.runCurrent()

            val state by collectLastValue(repository.setupState("flow_1"))
            assertThat(state).isEqualTo(SetupState.NotStarted)
            assertThat(stringWriter.toString()).contains("Dispatched reset for flow: flow_1")
        }

    @Test
    fun execute_resetValidFlow_withException_logsErrorSafelyAndPrintsDispatch() =
        kosmos.runTest {
            val throwingRepository =
                object : ContextualSetupRepository by repository {
                    override suspend fun reset(id: String) {
                        throw RuntimeException("Simulated error")
                    }
                }

            val testCommand =
                ContextualSetupAdbShellCommand(
                    repository = throwingRepository,
                    commandRegistry = commandRegistry,
                    definitions = setOf(definition1, definition2),
                    bgExecutor = Executor { it.run() },
                    bgScope = kosmos.applicationCoroutineScope,
                )
            commandRegistry.unregisterCommand(ContextualSetupAdbShellCommand.COMMAND_ROOT)
            testCommand.register()

            val stringWriter = StringWriter()
            commandRegistry.onShellCommand(
                PrintWriter(stringWriter),
                arrayOf(ContextualSetupAdbShellCommand.COMMAND_ROOT, "reset", "flow_1"),
            )

            // Run the background coroutine which will throw an exception.
            // It should be caught by the try-catch block and not crash the test.
            kosmos.runCurrent()

            // The terminal still shows that the reset operation was dispatched
            assertThat(stringWriter.toString()).contains("Dispatched reset for flow: flow_1")
        }

    @Test
    fun execute_resetInvalidFlow_printsErrorAndAvailableFlows() {
        val stringWriter = StringWriter()
        commandRegistry.onShellCommand(
            PrintWriter(stringWriter),
            arrayOf(ContextualSetupAdbShellCommand.COMMAND_ROOT, "reset", "unknown_flow"),
        )

        val output = stringWriter.toString()
        assertThat(output).contains("Error: Unknown flow_id 'unknown_flow'")
        assertThat(output).contains("Available flow_ids:")
        assertThat(output).contains("- flow_1")
        assertThat(output).contains("- flow_2")
    }

    @Test
    fun execute_invalidArgs_printsHelp() {
        val stringWriter = StringWriter()
        commandRegistry.onShellCommand(
            PrintWriter(stringWriter),
            arrayOf(ContextualSetupAdbShellCommand.COMMAND_ROOT, "invalid", "args"),
        )

        val output = stringWriter.toString()
        assertThat(output).contains("Usage: adb shell cmd statusbar")
        assertThat(output).contains("Available flow_ids:")
        assertThat(output).contains("- flow_1")
    }

    @Test
    fun help_printsUsageAndAvailableFlows() {
        val stringWriter = StringWriter()
        commandRegistry.onShellCommand(
            PrintWriter(stringWriter),
            arrayOf(ContextualSetupAdbShellCommand.COMMAND_ROOT, "help"),
        )

        val output = stringWriter.toString()
        assertThat(output).contains("Usage: adb shell cmd statusbar")
        assertThat(output).contains("Available flow_ids:")
        assertThat(output).contains("- flow_1")
        assertThat(output).contains("- flow_2")
    }
}
