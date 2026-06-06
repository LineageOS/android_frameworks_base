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

package com.android.systemui.statusbar.commandline

import java.io.PrintWriter
import java.util.concurrent.Executor

/**
 * Registry / dispatcher for incoming shell commands. See [StatusBarManagerService] and
 * [StatusBarShellCommand] for how things are set up. Commands come in here by way of the service
 * like so:
 *
 * `adb shell cmd statusbar <command>`
 *
 * Where `cmd statusbar` send the shell command through to StatusBarManagerService, and <command> is
 * either processed in system server, or sent through to IStatusBar (CommandQueue)
 */
interface CommandRegistry {
    /**
     * Register a [Command] for a given name. The name here is the top-level namespace for the
     * registered command. A command could look like this for instance:
     *
     * `adb shell cmd statusbar notifications list`
     *
     * Where `notifications` is the command that signifies which receiver to send the remaining args
     * to.
     *
     * @param name String name of the command to register. Currently does not support aliases
     * @param commandFactory Creates an instance of the receiver on every command
     * @param executor Pass an executor to offload your `receive` to another thread
     */
    fun registerCommand(name: String, commandFactory: () -> Command, executor: Executor)

    /** Register a [Command] for a given name, to be executed on the main thread. */
    fun registerCommand(name: String, commandFactory: () -> Command)

    /** Unregister a receiver */
    fun unregisterCommand(command: String)

    /** Receive a shell command and dispatch to the appropriate [Command]. Blocks until finished. */
    fun onShellCommand(pw: PrintWriter, args: Array<String>)
}

/** Interface for registering commands that can be run from the shell. */
interface Command {
    /** Execute the command with the given arguments. */
    fun execute(pw: PrintWriter, args: List<String>)

    /** Print a help message for the command. */
    fun help(pw: PrintWriter)
}
