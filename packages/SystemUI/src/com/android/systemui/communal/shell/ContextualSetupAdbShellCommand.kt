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

import android.util.Log
import com.android.systemui.communal.data.repository.ContextualSetupRepository
import com.android.systemui.communal.domain.definition.ContextualSetupDefinition
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.statusbar.commandline.Command
import com.android.systemui.statusbar.commandline.CommandRegistry
import java.io.PrintWriter
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@SysUISingleton
class ContextualSetupAdbShellCommand
@Inject
constructor(
    private val repository: ContextualSetupRepository,
    private val commandRegistry: CommandRegistry,
    private val definitions: Set<@JvmSuppressWildcards ContextualSetupDefinition>,
    @Background private val bgExecutor: Executor,
    @Background private val bgScope: CoroutineScope,
) {

    fun register() {
        commandRegistry.registerCommand(COMMAND_ROOT, { SetupCommand() }, bgExecutor)
    }

    private inner class SetupCommand : Command {
        override fun execute(pw: PrintWriter, args: List<String>) {
            if (args.size == 2 && args[0] == "reset") {
                val flowId = args[1]
                if (definitions.any { it.id == flowId }) {
                    bgScope.launch {
                        try {
                            repository.reset(flowId)
                        } catch (e: Exception) {
                            Log.e(TAG, "Error resetting flow: $flowId", e)
                        }
                    }
                    pw.println("Dispatched reset for flow: $flowId")
                } else {
                    pw.println("Error: Unknown flow_id '$flowId'.")
                    printAvailableFlowIds(pw)
                }
            } else {
                help(pw)
            }
        }

        override fun help(pw: PrintWriter) {
            pw.println("Usage: adb shell cmd statusbar $COMMAND_ROOT reset <flow_id>")
            printAvailableFlowIds(pw)
        }

        private fun printAvailableFlowIds(pw: PrintWriter) {
            pw.println("Available flow_ids:")
            if (definitions.isEmpty()) {
                pw.println("  (None currently registered)")
            } else {
                definitions.forEach { pw.println("  - ${it.id}") }
            }
        }
    }

    companion object {
        const val COMMAND_ROOT = "contextual-setup"
        private const val TAG = "ContextualSetupAdbShellCommand"
    }
}
