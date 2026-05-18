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

package com.android.systemui.statusbar.commandline

import android.content.applicationContext
import com.android.systemui.kosmos.Kosmos
import java.io.PrintWriter
import java.io.StringWriter

val Kosmos.commandRegistry: CommandRegistry by
    Kosmos.Fixture {
        CommandRegistryImpl(
            context = applicationContext,
            // Immediately run anything that comes in
            mainExecutor = { command -> command.run() },
        )
    }

/** Returns true if the given command is registered with [commandRegistry]. */
fun Kosmos.isCommandRegistered(name: String): Boolean {
    val sw = StringWriter()
    val pw = PrintWriter(sw)
    commandRegistry.onShellCommand(pw, emptyArray())
    return sw.toString().contains(name)
}

/** Sends a command with the given args to [commandRegistry]. */
fun Kosmos.executeShellCommand(args: Array<String>) {
    val sw = StringWriter()
    val pw = PrintWriter(sw)
    commandRegistry.onShellCommand(pw, args)
}
